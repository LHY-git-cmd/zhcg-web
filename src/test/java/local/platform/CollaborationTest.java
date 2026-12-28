package local.platform;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.server.ResponseStatusException;

import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import static local.platform.PlatformData.*;
import static local.platform.PlatformStore.Table.*;
import static org.junit.jupiter.api.Assertions.*;

class CollaborationTest {
    @TempDir Path root;
    PlatformStore store;
    PlatformService service;
    Account owner, staff, other, provider, admin;

    @BeforeEach void setUp() throws Exception {
        store = new PlatformStore(new ObjectMapper(), root.resolve("test.db").toString());
        service = new PlatformService(store);
        owner = service.account("customer-a");
        staff = service.account("customer-staff");
        other = service.account("customer-b");
        provider = service.account("provider");
        admin = service.account("admin");
    }

    private static void fails(int status, Runnable call) {
        assertEquals(status, assertThrows(ResponseStatusException.class, call::run).getStatusCode().value());
    }

    private Space open(String facility, Map<String, Permission> permissions) {
        return service.createSpace(owner, "delivery", "交付", facility, true, 1, permissions);
    }

    @Test void facilitiesRespectTenantAndLifecycle() {
        var request = service.applyFacility(owner, "项目设施", "验收");
        String id = request.facility().id();
        fails(403, () -> service.reviewFacility(owner, id, "APPROVE", ""));
        fails(400, () -> open(id, Map.of()));
        fails(400, () -> service.reviewFacility(admin, id, "REJECT", " "));
        service.reviewFacility(admin, id, "APPROVE", "");
        fails(409, () -> service.reviewFacility(admin, id, "APPROVE", ""));
        assertTrue(service.facilities(staff).stream().anyMatch(f -> id.equals(f.id())));
        assertFalse(service.facilityRecords(other).stream().anyMatch(r -> id.equals(r.record().facility().id())));
        fails(400, () -> service.createSpace(other, "archive", "归档", id, true, 1, Map.of()));
        var existing = open(id, Map.of());
        service.reviewFacility(admin, id, "DISABLE", "");
        assertEquals(existing, service.space(owner, existing.id()).space());
        fails(400, () -> service.createSpace(owner, "archive", "归档", id, true, 1, Map.of()));
        assertTrue(service.facilityRecords(staff).stream().allMatch(r -> r.spaces().isEmpty()));
        assertTrue(service.facilityRecords(owner).stream().anyMatch(r -> r.spaces().contains("交付")));
        service.reviewFacility(admin, id, "ENABLE", "");
        service.createSpace(owner, "archive", "归档", id, true, 1, Map.of());
        var rejected = service.applyFacility(owner, "备用区", "备用");
        assertEquals("请补充用途", service.reviewFacility(admin, rejected.facility().id(), "REJECT", "请补充用途").note());
        service.reviewFacility(admin, "vendor-main", "DISABLE", "");
        fails(400, () -> service.createSpace(owner, "repair", "报修", null, true, 1, Map.of()));
    }

    @Test void explicitPermissionsOverrideLegacyDefaults() {
        fails(409, () -> service.createSpace(owner, "delivery", "交付", "north-main", true, 2, Map.of()));
        fails(400, () -> open("north-main", null));
        fails(403, () -> open("north-main", Map.of("provider-team", Permission.EDITOR)));
        String id = open("north-main", Map.of()).id();
        fails(403, () -> service.space(provider, id));
        fails(403, () -> service.providerPermission(staff, id, provider.id(), Permission.READER));
        service.providerPermission(owner, id, provider.id(), Permission.READER);
        assertFalse(service.space(provider, id).canWrite());
        service.providerPermission(owner, id, provider.id(), Permission.EDITOR);
        assertTrue(service.space(provider, id).canWrite());
        service.providerPermission(owner, id, provider.id(), Permission.NONE);
        fails(403, () -> new PlatformService(store).space(provider, id));
        fails(403, () -> service.download(provider, id, Purpose.PROTOCOL, true));
        fails(403, () -> service.resource(provider, id, "invalid", "ADD", "内容", null));
        // Old databases have no grant row. Revoking the last legacy grant must persist an empty row.
        store.write(db -> { db.delete(PROVIDER_GRANTS, id); return null; });
        assertTrue(service.space(provider, id).canWrite());
        service.providerPermission(owner, id, provider.id(), Permission.NONE);
        fails(403, () -> service.space(provider, id));
        assertNull(service.openings(staff).get(0).spaceId());
        service.member(owner, id, staff.id(), true);
        assertEquals(id, service.openings(staff).get(0).spaceId());
        service.changeState(owner, id, State.PAUSED);
        assertEquals("PAUSED", service.openings(owner).get(0).status());
    }

    @Test void taskAndDocumentUpdatesRequireCurrentMembershipAndVersion() throws Exception {
        String id = open("north-main", Map.of()).id();
        var items = service.space(owner, id).resources();
        String doc = items.get(1).id(), tool = items.get(3).id();
        service.member(owner, id, staff.id(), true);
        var saved = service.resource(owner, id, doc, "EDIT", "内容一", null, 1, null);
        assertEquals(2, saved.version());
        fails(409, () -> service.resource(staff, id, doc, "EDIT", "内容二", null, 1, null));
        fails(400, () -> service.resource(staff, id, doc, "EDIT", "内容三", null));
        assertEquals("内容一", service.space(owner, id).resources().get(1).content());
        var task = new TaskDetails(staff.id(), "2027-01-03", Priority.HIGH);
        var entry = service.resource(owner, id, tool, "ADD", "整理", null, null, task).entries().get(0);
        assertEquals(task, service.resource(staff, id, tool, "TOGGLE", null, entry.id()).entries().get(0).task());
        fails(400, () -> service.resource(owner, id, tool, "ADD", "日期", null, null, new TaskDetails(null,"2027-02-30",null)));
        service.member(owner, id, staff.id(), false);
        fails(403, () -> service.resource(staff, id, tool, "ADD", "只读", null, null, task));
        service.member(owner, id, staff.id(), null);
        fails(403, () -> service.resource(owner, id, tool, "ADD", "失效", null, null, task));
        var legacy = new ObjectMapper().readValue("{\"entries\":[{\"text\":\"旧事项\"}]}", Resource.class);
        assertEquals(1, legacy.version());
        assertNull(legacy.entries().get(0).task());
    }

    @Test void parallelOpenCreatesOneSpaceOneResourceSetAndOneEvent() throws Exception {
        var pool = Executors.newFixedThreadPool(6);
        var gate = new CyclicBarrier(6);
        try {
            List<Future<String>> results = new ArrayList<>();
            for (int i = 0; i < 6; i++) results.add(pool.submit(() -> {
                gate.await(10, TimeUnit.SECONDS);
                return open("north-main", Map.of()).id();
            }));
            Set<String> ids = new HashSet<>();
            for (var result : results) ids.add(result.get(15, TimeUnit.SECONDS));
            assertEquals(1, ids.size());
            assertEquals(1, service.spaces(owner).size());
            assertEquals(4, store.read(db -> db.all(RESOURCE, Resource.class)).size());
            assertEquals(1, service.space(owner, ids.iterator().next()).changes().stream()
                    .filter(e -> e.action().equals("SPACE_CREATED")).count());
        } finally { pool.shutdownNow(); }
    }
}
