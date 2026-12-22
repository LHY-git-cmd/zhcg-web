package local.platform;

import java.util.List;
import java.util.Locale;

import static local.platform.PlatformData.*;

final class CatalogQuery {
    private CatalogQuery() {}

    static List<Service> published(List<Service> services, String search, Mode mode) {
        String query = search == null ? "" : search.strip().toLowerCase(Locale.ROOT);
        return services.stream()
                .filter(service -> service.status() == Status.PUBLISHED)
                .filter(service -> mode == null || service.template().mode() == mode)
                .filter(service -> matches(service, query))
                .toList();
    }

    private static boolean matches(Service service, String query) {
        Template template = service.template();
        return template.name().toLowerCase(Locale.ROOT).contains(query)
                || template.description().toLowerCase(Locale.ROOT).contains(query)
                || service.provider().toLowerCase(Locale.ROOT).contains(query);
    }
}
