package local.platform;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ContentDisposition;
import org.springframework.http.MediaType;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;


import static local.platform.PlatformData.*;

@RestController
@RequestMapping(path = "/api", headers = "X-Local-Platform=1")
class PlatformApi {
    record R<T>(int code, String message, T data) {
        static <T> R<T> ok(T value) { return new R<>(0, "", value); }
        static R<Void> fail(int code, String message) { return new R<>(code, message, null); }
    }
    private final PlatformDirectory directory;

    private final PlatformService platform;

    PlatformApi(PlatformService platform, PlatformDirectory directory) {
        this.directory = directory;
        this.platform = platform;
    }

    record SessionData(Account current, List<Account> accounts) {}
    record Login(String accountId) {}
    record StatusChange(String action, String note) {}
    record SpaceRequest(String name, String facilityId, boolean accepted, Integer version,
                        Map<String, Permission> permissions) {}
    record Application(String name, String purpose) {}
    record PermissionRequest(Permission permission) {}
    record MemberRequest(Boolean editor) {}
    record ResourceChange(String operation, String value, String entryId, Integer version, TaskDetails task) {}

    @GetMapping("/session")
    R<SessionData> session(HttpServletRequest request) {
        return R.ok(new SessionData(directory.current(request), directory.accounts()));
    }

    @PostMapping("/session")
    R<Account> login(@RequestBody Login login, HttpServletRequest request) {
        return R.ok(directory.login(login.accountId(), request));
    }

    @PostMapping("/spaces/{id}/visits")
    R<SpaceView> enter(@PathVariable String id, HttpServletRequest request) {
        return R.ok(platform.space(actor(request), id, true));
    }

    record StateChange(State state) {}

    @PutMapping("/spaces/{id}/state")
    R<State> state(@PathVariable String id, @RequestBody StateChange body, HttpServletRequest request) {
        if (body.state() == State.DELETED) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请使用删除接口");
        return R.ok(platform.changeState(actor(request), id, body.state()));
    }

    @DeleteMapping("/spaces/{id}")
    R<State> delete(@PathVariable String id, HttpServletRequest request) {
        return R.ok(platform.changeState(actor(request), id, State.DELETED));
    }

    @GetMapping("/{scope:workbench|spaces}/{id}/files/{purpose}")
    ResponseEntity<byte[]> file(@PathVariable String scope, @PathVariable String id, @PathVariable Purpose purpose,
                                HttpServletRequest request) {
        Attachment file = platform.download(actor(request), id, purpose, scope.equals("spaces"));
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header("Content-Disposition", ContentDisposition.attachment()
                        .filename(file.name(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff").body(file.bytes());
    }

    @GetMapping("/facilities")
    R<List<Facility>> facilities(HttpServletRequest request) {
        return R.ok(platform.facilities(actor(request)));
    }

    @GetMapping("/facility-records")
    R<List<FacilityView>> facilityRecords(HttpServletRequest request) {
        return R.ok(platform.facilityRecords(actor(request)));
    }

    @PostMapping("/facility-records")
    @ResponseStatus(HttpStatus.CREATED)
    R<FacilityRecord> apply(@RequestBody Application body, HttpServletRequest request) {
        return R.ok(platform.applyFacility(actor(request), body.name(), body.purpose()));
    }

    @PostMapping("/facility-records/{id}/status")
    R<FacilityRecord> reviewFacility(@PathVariable String id, @RequestBody StatusChange body, HttpServletRequest request) {
        return R.ok(platform.reviewFacility(actor(request), id, body.action(), body.note()));
    }

    @GetMapping("/openings")
    R<List<Opening>> openings(HttpServletRequest request) {
        return R.ok(platform.openings(actor(request)));
    }

    @PutMapping("/spaces/{id}/providers/{accountId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void providerPermission(@PathVariable String id, @PathVariable String accountId,
                            @RequestBody PermissionRequest body, HttpServletRequest request) {
        platform.providerPermission(actor(request), id, accountId, body.permission());
    }

    @GetMapping("/catalog")
    R<List<Service>> catalog(@RequestParam(required = false) String search,
                          @RequestParam(required = false) Mode mode) {
        return R.ok(platform.catalog(search, mode));
    }

    @GetMapping("/catalog/{id}")
    R<Service> catalogDetail(@PathVariable String id) {
        return R.ok(platform.catalogDetail(id));
    }

    @GetMapping("/workbench")
    R<List<ServiceView>> workbench(HttpServletRequest request) {
        return R.ok(platform.workbench(actor(request)));
    }

    @PostMapping("/workbench")
    @ResponseStatus(HttpStatus.CREATED)
    R<Service> create(@RequestBody Template template, HttpServletRequest request) {
        return R.ok(platform.saveService(actor(request), null, template));
    }

    @PutMapping("/workbench/{id}")
    R<Service> edit(@PathVariable String id, @RequestBody Template template, HttpServletRequest request) {
        return R.ok(platform.saveService(actor(request), id, template));
    }

    @PostMapping("/workbench/{id}/status")
    R<Service> status(@PathVariable String id, @RequestBody StatusChange change, HttpServletRequest request) {
        return R.ok(platform.transition(actor(request), id, change.action(), change.note()));
    }

    @GetMapping("/spaces")
    R<List<SpaceSummary>> spaces(HttpServletRequest request) {
        return R.ok(platform.spaces(actor(request)));
    }

    @PostMapping("/catalog/{id}/spaces")
    R<Space> createSpace(@PathVariable String id, @RequestBody SpaceRequest body, HttpServletRequest request) {
        return R.ok(platform.createSpace(actor(request), id, body.name(), body.facilityId(), body.accepted(),
                body.version(), body.permissions()));
    }

    @GetMapping("/spaces/{id}")
    R<SpaceView> space(@PathVariable String id, HttpServletRequest request) {
        return R.ok(platform.space(actor(request), id));
    }

    @PutMapping("/spaces/{id}/members/{accountId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void member(@PathVariable String id, @PathVariable String accountId, @RequestBody MemberRequest member,
                HttpServletRequest request) {
        Account account = actor(request);
        if (member.editor() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请明确指定成员的编辑权限");
        }
        platform.member(account, id, accountId, member.editor());
    }

    @DeleteMapping("/spaces/{id}/members/{accountId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(@PathVariable String id, @PathVariable String accountId, HttpServletRequest request) {
        platform.member(actor(request), id, accountId, null);
    }

    @PatchMapping("/spaces/{id}/resources/{resourceId}")
    R<Resource> resource(@PathVariable String id, @PathVariable String resourceId,
                      @RequestBody ResourceChange change, HttpServletRequest request) {
        return R.ok(platform.resource(actor(request), id, resourceId, change.operation(), change.value(), change.entryId(),
                change.version(), change.task()));
    }

    @ModelAttribute
    void noCache(jakarta.servlet.http.HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<R<Void>> problem(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).body(R.fail(error.getStatusCode().value(), error.getReason()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<R<Void>> invalidBody() {
        return ResponseEntity.badRequest().body(R.fail(400, "请求正文缺失或格式不正确"));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<R<Void>> invalidParameter(MethodArgumentTypeMismatchException error) {
        return ResponseEntity.badRequest().body(R.fail(400, "参数格式不正确：" + error.getName()));
    }

    private Account actor(HttpServletRequest request) {
        Account account = directory.current(request);
        if (account == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先选择本地演示账号");
        }
        return account;
    }
}
