package local.platform;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static local.platform.PlatformData.*;
import static org.junit.jupiter.api.Assertions.*;

class PlatformServiceTest {
    @TempDir
    Path folder;
    private PlatformService platform;
    private Account provider;
    private Account admin;
    private Account north;
    private Account south;
    private Account staff;

    @BeforeEach
    void initialize() throws Exception {
        platform = new PlatformService(new PlatformStore(new ObjectMapper(), folder.resolve("test.db").toString()));
        provider = platform.account("provider");
        admin = platform.account("admin");
        north = platform.account("customer-a");
        south = platform.account("customer-b");
        staff = platform.account("customer-staff");
    }

    @Test
    void savesAndReloadsDraftWithRoleAndResourceRules() {
        Template input = template("  项目协作  ", Mode.SEMI_PRIVATE, false, true, resources());
        Service draft = platform.saveService(provider, null, input);
        Service saved = workbench(draft.id()).service();

        assertEquals(Status.DRAFT, saved.status());
        assertEquals("项目协作", saved.template().name());
        assertEquals(input.protocol(), saved.template().protocol());
        assertEquals(input.instructions(), saved.template().instructions());
        assertEquals(input.resources(), saved.template().resources());
        assertFalse(saved.template().editorMayWrite());
        assertTrue(saved.template().providerMayWrite());
        assertEquals("", saved.template().facilityId());
    }

    @Test
    void enforcesTemplateLimitsAndRejectsInvalidDrafts() {
        ResourceTemplate document = resources().get(0);
        List<ResourceTemplate> maximum = Collections.nCopies(30, document);
        assertEquals(30, platform.saveService(provider, null,
                template("名".repeat(70), Mode.SHARED, true, false, maximum)).template().resources().size());
        assertStatus(HttpStatus.BAD_REQUEST, () -> platform.saveService(provider, null,
                template("名".repeat(71), Mode.SHARED, true, false, maximum)));
        assertStatus(HttpStatus.BAD_REQUEST, () -> platform.saveService(provider, null,
                template("  ", Mode.SHARED, true, false, List.of(document))));
        assertStatus(HttpStatus.BAD_REQUEST, () -> platform.saveService(provider, null,
                template("空资源", Mode.SHARED, true, false, List.of())));
        assertStatus(HttpStatus.BAD_REQUEST, () -> platform.saveService(provider, null,
                template("资源超限", Mode.SHARED, true, false, Collections.nCopies(31, document))));
        assertStatus(HttpStatus.FORBIDDEN, () -> platform.saveService(north, null,
                template("客户提交", Mode.SHARED, true, false, List.of(document))));
    }

    @Test
    void recordsRejectionWithdrawalAndApproval() {
        String id = platform.saveService(provider, null, template(Mode.SHARED)).id();
        assertEquals(Status.PENDING, platform.transition(provider, id, "SUBMIT", null).status());
        assertStatus(HttpStatus.FORBIDDEN, () -> platform.transition(provider, id, "APPROVE", null));
        assertStatus(HttpStatus.BAD_REQUEST, () -> platform.transition(admin, id, "REJECT", " "));
        assertEquals(Status.REJECTED, platform.transition(admin, id, "REJECT", " 补充说明 ").status());
        platform.transition(provider, id, "SUBMIT", null);
        assertEquals(Status.DRAFT, platform.transition(provider, id, "WITHDRAW", null).status());
        platform.transition(provider, id, "SUBMIT", null);
        assertEquals(Status.PUBLISHED, platform.transition(admin, id, "APPROVE", null).status());
        assertEquals(id, platform.catalogDetail(id).id());
        assertEquals(List.of("APPROVE", "SUBMIT", "WITHDRAW", "SUBMIT", "REJECT", "SUBMIT", "CREATED"),
                workbench(id).events().stream().map(Event::action).toList());
        assertEquals("补充说明", workbench(id).events().get(4).note());
        assertStatus(HttpStatus.CONFLICT, () -> platform.transition(admin, id, "APPROVE", null));
    }

    @Test
    void pausedServiceKeepsExistingSpaceButRejectsNewSpace() {
        String id = publish(template(Mode.SHARED));
        Space opened = platform.createSpace(north, id, "北辰协作", null, true, 1, Map.of());
        platform.transition(provider, id, "PAUSE", null);

        assertStatus(HttpStatus.NOT_FOUND, () -> platform.catalogDetail(id));
        assertStatus(HttpStatus.CONFLICT, () -> platform.createSpace(south, id, "向南协作", null, true, 1, Map.of()));
        assertEquals(opened.id(), platform.space(north, opened.id()).space().id());
        assertEquals(opened.id(), platform.createSpace(north, id, "再次开通", null, true, 1, Map.of()).id());
        platform.transition(provider, id, "RESUME", null);
        assertNotEquals(opened.id(), platform.createSpace(south, id, "向南协作", null, true, 1, Map.of()).id());
        assertEquals(2, workbench(id).spaceCount());
    }

    @ParameterizedTest
    @EnumSource(Mode.class)
    void opensIndependentSpacesWithCorrectFacilities(Mode mode) {
        String id = publish(template(mode));
        assertStatus(HttpStatus.BAD_REQUEST, () -> platform.createSpace(north, id, "未确认协议", "north-main", false, 1, Map.of()));
        if (mode != Mode.SHARED) {
            assertStatus(HttpStatus.BAD_REQUEST, () -> platform.createSpace(north, id, "错误设施", "south-main", true, 1, Map.of()));
        }
        assertEquals(0, workbench(id).spaceCount());

        Space first = platform.createSpace(north, id, "北辰空间", "north-main", true, 1,
                mode == Mode.SEMI_PRIVATE ? Map.of("provider", Permission.READER) : Map.of());
        Space other = platform.createSpace(south, id, "向南空间", "south-main", true, 1, Map.of());
        assertNotEquals(first.id(), other.id());
        assertEquals(mode == Mode.SHARED ? "vendor-main" : "north-main", first.facility().id());
        assertEquals(mode == Mode.SHARED ? "vendor-main" : "south-main", other.facility().id());
        assertEquals(first.id(), platform.createSpace(north, id, "重复申请", "north-main", true, 1, Map.of()).id());
        assertEquals(2, workbench(id).spaceCount());
        assertEquals(2, workbench(id).events().stream().filter(event -> event.action().equals("SPACE_CREATED")).count());
        assertStatus(HttpStatus.FORBIDDEN, () -> platform.space(south, first.id()));
        if (mode == Mode.SEMI_PRIVATE) {
            assertStatus(HttpStatus.FORBIDDEN, () -> platform.providerPermission(north, first.id(),
                    provider.id(), Permission.EDITOR));
            assertFalse(platform.space(provider, first.id()).canWrite());
        } else {
            assertStatus(HttpStatus.FORBIDDEN, () -> platform.providerPermission(north, first.id(),
                    provider.id(), Permission.READER));
            assertStatus(HttpStatus.FORBIDDEN, () -> platform.space(provider, first.id()));
        }
    }

    @Test
    void memberChangesRespectOrgOwnershipAndTemplatePermissions() {
        String id = publish(template("限制写入", Mode.SEMI_PRIVATE, false, true, resources()));
        String space = platform.createSpace(north, id, "北辰空间", "north-main", true, 1, Map.of("provider", Permission.EDITOR)).id();
        assertStatus(HttpStatus.FORBIDDEN, () -> platform.member(north, space, south.id(), true));
        assertStatus(HttpStatus.FORBIDDEN, () -> platform.member(provider, space, staff.id(), true));
        platform.member(north, space, staff.id(), true);
        assertFalse(platform.space(staff, space).canWrite());
        assertTrue(platform.space(provider, space).canWrite());
        platform.member(north, space, staff.id(), null);
        assertStatus(HttpStatus.FORBIDDEN, () -> platform.space(staff, space));
    }

    @Test
    void editsOnlyAuthorizedResourcesAndChecksOperations() {
        String id = publish(template(Mode.PRIVATE));
        String space = platform.createSpace(north, id, "北辰空间", "north-main", true, 1, Map.of()).id();
        SpaceView view = platform.space(north, space);
        String shared = view.resources().get(0).id();
        String document = view.resources().get(1).id();
        String board = view.resources().get(2).id();
        String tool = view.resources().get(3).id();
        String otherSpace = platform.createSpace(south, id, "向南空间", "south-main", true, 1, Map.of()).id();
        assertStatus(HttpStatus.FORBIDDEN, () -> platform.resource(north, space, shared, "EDIT", "误写", null));
        assertStatus(HttpStatus.FORBIDDEN, () -> platform.resource(south, space, document, "EDIT", "误写", null));
        assertStatus(HttpStatus.NOT_FOUND, () -> platform.resource(south, otherSpace, document, "EDIT", "误写", null));
        assertStatus(HttpStatus.BAD_REQUEST, () -> platform.resource(north, space, board, "EDIT", "误写", null));
        assertStatus(HttpStatus.BAD_REQUEST, () -> platform.resource(north, space, board, "ADD", "文".repeat(1501), null));
        assertEquals("新正文", platform.resource(north, space, document, "EDIT", "新正文", null, 1, null).content());
        assertEquals(1500, platform.resource(north, space, board, "ADD", "文".repeat(1500), null)
                .entries().get(0).text().length());
        Entry task = platform.resource(north, space, tool, "ADD", "提交证据", null).entries().get(0);
        assertFalse(task.done());
        assertStatus(HttpStatus.NOT_FOUND, () -> platform.resource(north, space, tool, "TOGGLE", null, "missing"));
        assertTrue(platform.resource(north, space, tool, "TOGGLE", null, task.id()).entries().get(0).done());
        assertFalse(platform.resource(north, space, tool, "TOGGLE", null, task.id()).entries().get(0).done());
    }

    private String publish(Template template) {
        String id = platform.saveService(provider, null, template).id();
        platform.transition(provider, id, "SUBMIT", null);
        return platform.transition(admin, id, "APPROVE", null).id();
    }

    private ServiceView workbench(String id) {
        return platform.workbench(provider).stream().filter(view -> view.service().id().equals(id)).findFirst().orElseThrow();
    }

    private static Template template(Mode mode) {
        return template("示例服务", mode, true, false, resources());
    }

    private static Template template(String name, Mode mode, boolean editor, boolean vendor, List<ResourceTemplate> resources) {
        return new Template(name, "项目简介", "项目协作", mode, "vendor-main", "服务协议", "使用说明", editor, vendor, resources);
    }

    private static List<ResourceTemplate> resources() {
        return List.of(new ResourceTemplate(Kind.DOCUMENT, "共享指南", "只读示例", true),
                new ResourceTemplate(Kind.DOCUMENT, "协作文档", "初始正文", false),
                new ResourceTemplate(Kind.BOARD, "消息板", "", false),
                new ResourceTemplate(Kind.TOOL, "事项清单", "", false));
    }

    private static void assertStatus(HttpStatus status, Runnable operation) {
        assertEquals(status, assertThrows(ResponseStatusException.class, operation::run).getStatusCode());
    }
}
