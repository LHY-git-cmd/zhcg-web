package local.platform;

import com.fy.wetoband.tool.SpringBootTool;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;
import static local.platform.PlatformData.*;

/** Optional SDK entry point. Bind a verified platform directory before enabling this adapter. */
public final class WetobandTool extends SpringBootTool implements PlatformDirectory {
    public interface Gateway {
        Account resolve(long userId, long organizationId, long bandId);
        List<Account> accounts();
        List<Facility> facilities();
        Band createBand(String requestId, Account customer);
    }
    private final Gateway gateway;
    public WetobandTool(Gateway gateway) { this.gateway = gateway; }

    public Account current(HttpServletRequest request) {
        Long user = getUserID(), org = getOrganizationID(), band = getBandID();
        if (user != null && org != null && band != null && user > 0 && org > 0 && band > 0) {
            Account actor = gateway.resolve(user, org, band);
            if (actor != null && actor.id().equals(user.toString()) && actor.org().equals(org.toString())
                    && actor.bandId().equals(band.toString())) return actor;
        }
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "无法核实平台身份与帮区");
    }

    public Account login(String id, HttpServletRequest request) {
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "平台身份禁止本地切换");
    }
    public List<Account> accounts() { return gateway.accounts(); }
    public List<Facility> facilities() { return gateway.facilities(); }
    public Band createBand(String id, Account customer) { return gateway.createBand(id, customer); }
}
