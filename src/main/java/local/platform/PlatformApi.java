package local.platform;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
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
    private static final String SESSION_ACCOUNT = "local-account";

    private final PlatformService platform;

    PlatformApi(PlatformService platform) {
        this.platform = platform;
    }

    record SessionData(Account current, List<Account> accounts) {}
    record Login(String accountId) {}
    record StatusChange(String action, String note) {}
    record SpaceRequest(String name, String facilityId, boolean accepted) {}
    record MemberRequest(Boolean editor) {}
    record ResourceChange(String operation, String value, String entryId) {}

    @GetMapping("/session")
    SessionData session(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        Account account = session == null ? null : (Account) session.getAttribute(SESSION_ACCOUNT);
        return new SessionData(account, PlatformService.ACCOUNTS);
    }

    @PostMapping("/session")
    Account login(@RequestBody Login login, HttpServletRequest request) {
        Account account = platform.account(login.accountId());
        HttpSession session = request.getSession();
        request.changeSessionId();
        session.setAttribute(SESSION_ACCOUNT, account);
        return account;
    }

    @GetMapping("/facilities")
    List<Facility> facilities(HttpServletRequest request) {
        return platform.facilities(actor(request));
    }

    @GetMapping("/catalog")
    List<Service> catalog(@RequestParam(required = false) String search,
                          @RequestParam(required = false) Mode mode) {
        return platform.catalog(search, mode);
    }

    @GetMapping("/catalog/{id}")
    Service catalogDetail(@PathVariable String id) {
        return platform.catalogDetail(id);
    }

    @GetMapping("/workbench")
    List<ServiceView> workbench(HttpServletRequest request) {
        return platform.workbench(actor(request));
    }

    @PostMapping("/workbench")
    @ResponseStatus(HttpStatus.CREATED)
    Service create(@RequestBody Template template, HttpServletRequest request) {
        return platform.saveService(actor(request), null, template);
    }

    @PutMapping("/workbench/{id}")
    Service edit(@PathVariable String id, @RequestBody Template template, HttpServletRequest request) {
        return platform.saveService(actor(request), id, template);
    }

    @PostMapping("/workbench/{id}/status")
    Service status(@PathVariable String id, @RequestBody StatusChange change, HttpServletRequest request) {
        return platform.transition(actor(request), id, change.action(), change.note());
    }

    @GetMapping("/spaces")
    List<SpaceSummary> spaces(HttpServletRequest request) {
        return platform.spaces(actor(request));
    }

    @PostMapping("/catalog/{id}/spaces")
    Space createSpace(@PathVariable String id, @RequestBody SpaceRequest body, HttpServletRequest request) {
        return platform.createSpace(actor(request), id, body.name(), body.facilityId(), body.accepted());
    }

    @GetMapping("/spaces/{id}")
    SpaceView space(@PathVariable String id, HttpServletRequest request) {
        return platform.space(actor(request), id);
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
    Resource resource(@PathVariable String id, @PathVariable String resourceId,
                      @RequestBody ResourceChange change, HttpServletRequest request) {
        return platform.resource(actor(request), id, resourceId, change.operation(), change.value(), change.entryId());
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, String>> problem(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).body(Map.of("message", error.getReason()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<Map<String, String>> invalidBody() {
        return ResponseEntity.badRequest().body(Map.of("message", "请求正文缺失或格式不正确"));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<Map<String, String>> invalidParameter(MethodArgumentTypeMismatchException error) {
        return ResponseEntity.badRequest().body(Map.of("message", "参数格式不正确：" + error.getName()));
    }

    private Account actor(HttpServletRequest request) {
        SessionData session = session(request);
        if (session.current() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先选择本地演示账号");
        }
        return session.current();
    }
}
