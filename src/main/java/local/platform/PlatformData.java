package local.platform;

import java.util.List;
import java.util.Map;

final class PlatformData {
    private PlatformData() {}

    enum Role { PROVIDER, ADMIN, CUSTOMER }
    enum Mode { SHARED, SEMI_PRIVATE, PRIVATE }
    enum Status { DRAFT, PENDING, REJECTED, PUBLISHED, PAUSED }
    enum State { ACTIVE, PAUSED, DELETED }
    enum Kind { DOCUMENT, BOARD, TOOL }
    enum Purpose { PROTOCOL, INSTRUCTIONS }

    record Account(String id, String name, Role role, String org, String orgName, String bandId) {}
    record Facility(String id, String org, String name, String runtime, String storage) {}
    enum FacilityState { PENDING, ACTIVE, DISABLED, REJECTED }
    enum Permission { NONE, READER, EDITOR }
    enum Priority { LOW, NORMAL, HIGH }
    record FacilityRecord(Facility facility, String orgName, String applicant, String purpose,
                          FacilityState state, String note, String createdAt) {}
    record FacilityView(FacilityRecord record, List<String> spaces) {}
    record Opening(String serviceId, String status, String spaceId) {}
    record Grants(Map<String, Permission> permissions) {}
    record TaskDetails(String assignee, String dueDate, Priority priority) {}
    record Band(String id, String org) {}
    record Attachment(Purpose purpose, String id, String name, byte[] bytes) {}
    record Template(
            String name, String description, String category, Mode mode, String facilityId,
            String protocol, String instructions, boolean editorMayWrite, boolean providerMayWrite,
            List<ResourceTemplate> resources, List<String> collaborators, List<Attachment> files) {
        Template {
            // Older semi-private snapshots authorized the original supplier account.
            if (collaborators == null) collaborators = mode == Mode.SEMI_PRIVATE ? List.of("provider") : List.of();
            if (files == null) files = List.of();
        }
        Template(String name, String description, String category, Mode mode, String facilityId,
                 String protocol, String instructions, boolean editorMayWrite, boolean providerMayWrite,
                 List<ResourceTemplate> resources) {
            this(name, description, category, mode, facilityId, protocol, instructions, editorMayWrite,
                    providerMayWrite, resources, null, null);
        }
    }
    record ResourceTemplate(Kind type, String name, String content, boolean shared) {}
    record Service(String id, String org, String provider, Template template, Status status, String updatedAt, int version) {
        Service { if (version == 0) version = 1; }
        Service(String id, String org, String provider, Template template, Status status, String updatedAt) {
            this(id, org, provider, template, status, updatedAt, 1);
        }
    }
    record Space(String id, String serviceId, String providerOrg, String org, String owner, String name,
                 Mode mode, Facility facility, Template template, String createdAt, Band band, State state, int version) {
        Space {
            if (band == null) band = new Band("band-" + id, org);
            if (state == null) state = State.ACTIVE;
            if (version == 0) version = 1;
        }
        Space withState(State next) {
            return new Space(id, serviceId, providerOrg, org, owner, name, mode, facility, template,
                    createdAt, band, next, version);
        }
    }
    record Resource(String id, String spaceId, Kind type, String name, String content, boolean shared,
                    List<Entry> entries, int version) {
        Resource { if (version == 0) version = 1; } // Pre-versioned documents start at version 1.
    }
    record Entry(String id, String text, String author, String at, boolean done, TaskDetails task) {}
    record Member(String spaceId, String accountId, boolean editor) {}
    record Event(String id, String serviceId, String actor, String action, String note, String at,
                 String spaceId, String target, String before, String after) {}
    record Visit(String id, String spaceId, String actor, String at) {}
    record SpaceSummary(String id, String serviceName, String name, Mode mode, String orgName, String createdAt,
                        State state, boolean canManage) {}
    record Instance(String id, String orgName, String owner, State state, int version, Band band,
                    String facility, List<Visit> visits) {}
    record ServiceView(Service service, List<Event> events, long spaceCount, List<Instance> instances, long visits) {}
    record MemberView(Account account, String role) {}
    record SpaceView(Space space, List<Resource> resources, List<MemberView> members, List<Account> inviteOptions,
                     boolean canWrite, boolean canManage, List<Visit> visits, List<Event> changes, Map<String, Permission> providerPermissions) {}
}
