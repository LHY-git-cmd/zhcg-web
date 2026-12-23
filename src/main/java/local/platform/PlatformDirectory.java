package local.platform;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;
import static local.platform.PlatformData.*;

interface PlatformDirectory {
    List<Account> accounts();
    List<Facility> facilities();
    Band createBand(String id, Account customer);
    Account current(HttpServletRequest request);
    Account login(String id, HttpServletRequest request);

    default Account account(String id) {
        return accounts().stream().filter(item -> item.id().equals(id)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "没有这个账号"));
    }
}

@Component
@ConditionalOnProperty(name = "platform.identity", havingValue = "local", matchIfMissing = true)
class LocalDirectory implements PlatformDirectory {
    private static final String SESSION_ACCOUNT = "local-account";
    private static final List<Account> ACCOUNTS = List.of(
            new Account("customer-a", "林晓", Role.CUSTOMER, "north", "北辰客户机构", "north-main-band"),
            new Account("customer-b", "周宁", Role.CUSTOMER, "south", "向南客户机构", "south-main-band"),
            new Account("customer-staff", "陈禾", Role.CUSTOMER, "north", "北辰客户机构", "north-main-band"),
            new Account("provider", "许诺", Role.PROVIDER, "vendor", "同舟服务团队", "vendor-band"),
            new Account("provider-team", "沈宁", Role.PROVIDER, "vendor", "同舟服务团队", "vendor-band"),
            new Account("provider-other", "叶帆", Role.PROVIDER, "other", "远帆服务团队", "other-band"),
            new Account("admin", "平台管理员", Role.ADMIN, "platform", "本地运营平台", "platform-band"));
    private static final List<Facility> FACILITIES = List.of(
            new Facility("vendor-main", "vendor", "服务商共享设施区", "共享应用运行节点", "本地逻辑存储"),
            new Facility("other-main", "other", "远帆共享设施区", "共享应用运行节点", "本地逻辑存储"),
            new Facility("north-main", "north", "北辰私有设施区", "北辰应用运行节点", "北辰本地逻辑存储"),
            new Facility("south-main", "south", "向南私有设施区", "向南应用运行节点", "向南本地逻辑存储"));

    public List<Account> accounts() { return ACCOUNTS; }
    public List<Facility> facilities() { return FACILITIES; }
    public Band createBand(String id, Account customer) { return new Band("band-" + id, customer.org()); }

    public Account current(HttpServletRequest request) {
        var session = request.getSession(false);
        String id = session == null ? null : (String) session.getAttribute(SESSION_ACCOUNT);
        return id == null ? null : account(id);
    }

    public Account login(String id, HttpServletRequest request) {
        Account selected = account(id);
        var session = request.getSession();
        request.changeSessionId();
        session.setAttribute(SESSION_ACCOUNT, selected.id());
        return selected;
    }
}
