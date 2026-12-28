package local.platform;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.server.ResponseStatusException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import static local.platform.PlatformData.*;
import static local.platform.PlatformStore.Table.*;
import static org.junit.jupiter.api.Assertions.*;

class LifecycleTest {
    @TempDir Path root;
    PlatformStore store;
    PlatformService service;
    Account a, b, staff, provider;

    @BeforeEach void start() throws Exception {
        store = new PlatformStore(new ObjectMapper(), root.resolve("isolated.db").toString());
        service = new PlatformService(store);
        a = service.account("customer-a");
        b = service.account("customer-b");
        staff = service.account("customer-staff");
        provider = service.account("provider");
    }

    @Test void closedSpaceCannotBeReusedOrReadThroughOldPaths() {
        Space space = service.createSpace(a, "repair", "甲", null, true, 1, Map.of());
        Space second = service.createSpace(b, "repair", "乙", null, true, 1, Map.of());
        String id = space.id();
        service.member(a, id, staff.id(), true);
        assertThrows(ResponseStatusException.class, () -> service.changeState(staff, id, State.PAUSED));
        service.changeState(a, id, State.PAUSED);
        assertThrows(ResponseStatusException.class, () -> service.createSpace(a, "repair", "甲", null, true, 1, Map.of()));
        assertThrows(ResponseStatusException.class, () -> service.space(staff, id));
        service.changeState(a, id, State.ACTIVE);
        assertTrue(service.space(staff, id).canWrite());
        service.changeState(a, id, State.DELETED);
        assertThrows(ResponseStatusException.class, () -> service.changeState(a, id, State.ACTIVE));
        assertThrows(ResponseStatusException.class, () -> service.space(a, id));
        assertEquals(second, service.space(b, second.id()).space());
        assertNotEquals(id, service.createSpace(a, "repair", "甲", null, true, 1, Map.of()).id());
        assertTrue(service.spaces(staff).isEmpty());
        assertEquals(State.DELETED, store.read(db -> db.find(SPACE, id, Space.class).orElseThrow()).state());
        assertFalse(store.read(db -> db.byOwner(RESOURCE, id, Resource.class)).isEmpty());
    }

    @Test void auditTracksActualChangesAndSuccessfulEntriesOnly() {
        String id = service.createSpace(a, "archive", "档案", "north-main", true, 1, Map.of()).id();
        service.member(a, id, staff.id(), true);
        service.member(a, id, staff.id(), false);
        service.space(staff, id, true);
        service.member(a, id, staff.id(), null);
        assertThrows(ResponseStatusException.class, () -> service.space(staff, id, true));
        SpaceView view = service.space(a, id);
        assertEquals(1, view.visits().size());
        assertEquals(List.of("READER:NONE", "EDITOR:READER", "NONE:EDITOR"), view.changes().stream()
                .filter(e -> staff.id().equals(e.target())).map(e -> e.before() + ":" + e.after()).toList());
        assertEquals(1, service.workbench(provider).stream().filter(v -> v.service().id().equals("archive"))
                .findFirst().orElseThrow().visits());
    }

    @Test void invalidSecondFileRollsBackFirstFile() {
        Template t = service.catalogDetail("delivery").template();
        var files = List.of(new Attachment(Purpose.PROTOCOL, null, "协议.txt", new byte[]{42}),
                new Attachment(Purpose.INSTRUCTIONS, null, "../说明.txt", new byte[]{10}));
        Template draft = new Template(t.name(), t.description(), t.category(), t.mode(), t.facilityId(), t.protocol(),
                t.instructions(), true, true, t.resources(), List.of(provider.id()), files);
        assertThrows(ResponseStatusException.class, () -> service.saveService(provider, null, draft));
        assertTrue(store.read(db -> db.all(ATTACHMENT, Attachment.class)).isEmpty());
    }

    @Test void legacyDocumentsRetainOwnershipAndPermissions() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        Space space = service.createSpace(a, "delivery", "旧库", "north-main", true, 1, Map.of());
        var json = mapper.valueToTree(space);
        ((com.fasterxml.jackson.databind.node.ObjectNode) json).remove(List.of("version", "band", "state"));
        ((com.fasterxml.jackson.databind.node.ObjectNode) json.get("template")).remove(List.of("files", "collaborators"));
        assertEquals(space, mapper.treeToValue(json, Space.class));
    }

    @Test void failureDuringProvisioningLeavesNoPartialSpace() {
        var mapper = new ObjectMapper();
        assertThrows(IllegalStateException.class, () -> store.write(db -> {
            db.put(SPACE, "incomplete", a.org(), mapper.createObjectNode());
            throw new IllegalStateException("资源创建失败");
        }));
        assertTrue(store.read(db -> db.all(SPACE, Space.class)).isEmpty());
    }
}
