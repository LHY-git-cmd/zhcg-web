package local.platform;

import java.util.List;

final class PlatformData {
    private PlatformData() {}

    enum Role { PROVIDER, ADMIN, CUSTOMER }
    enum Mode { SHARED, SEMI_PRIVATE, PRIVATE }
    enum Status { DRAFT, PENDING, REJECTED, PUBLISHED, PAUSED }
    enum Kind { DOCUMENT, BOARD, TOOL }

    record Account(String id, String name, Role role, String org, String orgName) {}
    record Facility(String id, String org, String name, String runtime, String storage) {}
    record Template(
            String name, String description, String category, Mode mode, String facilityId,
            String protocol, String instructions, boolean editorMayWrite, boolean providerMayWrite,
            List<ResourceTemplate> resources) {}
    record ResourceTemplate(Kind type, String name, String content, boolean shared) {}
    record Service(String id, String org, String provider, Template template, Status status, String updatedAt) {}
    record Space(
            String id, String serviceId, String providerOrg, String org, String owner, String name,
            Mode mode, Facility facility, Template template, String createdAt) {}
    record Resource(
            String id, String spaceId, Kind type, String name, String content, boolean shared,
            List<Entry> entries) {}
    record Entry(String id, String text, String author, String at, boolean done) {}
    record Member(String spaceId, String accountId, boolean editor) {}
    record Event(String id, String serviceId, String actor, String action, String note, String at) {}
    record SpaceSummary(String id, String serviceName, String name, Mode mode, String orgName, String createdAt) {}
    record ServiceView(Service service, List<Event> events, long spaceCount) {}
    record MemberView(Account account, String role) {}
    record SpaceView(
            Space space, List<Resource> resources, List<MemberView> members, List<Account> inviteOptions,
            boolean canWrite, boolean canManage) {}
}
