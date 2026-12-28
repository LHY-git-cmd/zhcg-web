package local.platform;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static local.platform.PlatformData.*;
import static local.platform.PlatformStore.Table.*;

@org.springframework.stereotype.Service
class PlatformService {
    private final PlatformStore store;
    private final PlatformDirectory directory;

    PlatformService(PlatformStore store) { this(store, new LocalDirectory()); }

    @org.springframework.beans.factory.annotation.Autowired
    PlatformService(PlatformStore store, PlatformDirectory directory) {
        this.store = store;
        this.directory = directory;
        store.write(db -> {
            if (directory instanceof LocalDirectory && db.all(SERVICE, Service.class).isEmpty()) {
                seed(db, "repair", "设备报修协作", "日常运维", Mode.SHARED, Status.PUBLISHED,
                        "为设备故障跟进提供统一的说明、进度消息和处置清单。");
                seed(db, "delivery", "项目交付协作", "项目协作", Mode.SEMI_PRIVATE, Status.PUBLISHED,
                        "留存验收材料和待办，由客户与服务商共同推进交付。");
                seed(db, "archive", "内部资料归档", "文档管理", Mode.PRIVATE, Status.PUBLISHED,
                        "在客户机构自己的空间里整理内部文档和归档记录。");
                seed(db, "onboarding", "新成员入职协作", "项目协作", Mode.SHARED, Status.PENDING,
                        "提供入职材料、提醒与办理事项，等待平台审核。");
                seed(db, "inventory", "物资盘点协作", "日常运维", Mode.PRIVATE, Status.DRAFT,
                        "按机构维护盘点说明、进度和待确认事项。");
            }
            return null;
        });
    }

    Account account(String id) {
        return directory.account(id);
    }

    // Local status changes overlay the directory. Previously opened spaces keep their own facility snapshots.
    private List<FacilityRecord> records(PlatformStore.Session db) {
        Map<String, FacilityRecord> result = new LinkedHashMap<>();
        for (Facility f : directory.facilities()) {
            String org = directory.accounts().stream().filter(a -> a.org().equals(f.org()))
                    .map(Account::orgName).findFirst().orElse(f.org());
            result.put(f.id(), new FacilityRecord(f, org, null, "", FacilityState.ACTIVE, "", null));
        }
        for (FacilityRecord r : db.all(FACILITY, FacilityRecord.class)) result.put(r.facility().id(), r);
        return List.copyOf(result.values());
    }

    List<Facility> facilities(Account actor) {
        return store.read(db -> records(db).stream().filter(r -> r.state() == FacilityState.ACTIVE)
                .map(FacilityRecord::facility).filter(f -> actor.org().equals(f.org())).toList());
    }

    List<FacilityView> facilityRecords(Account actor) {
        return store.read(db -> {
            List<Space> visible = actor.role() == Role.CUSTOMER
                    ? db.byOwner(SPACE, actor.org(), Space.class).stream().filter(s -> s.state() == State.ACTIVE
                        ? access(db, actor, s) : s.state() == State.PAUSED && s.owner().equals(actor.id())).toList()
                    : List.of();
            return records(db).stream().filter(r -> actor.role() == Role.ADMIN || r.facility().org().equals(actor.org()))
                    .map(r -> new FacilityView(r, visible.stream().filter(s -> s.facility().id().equals(r.facility().id()))
                            .map(Space::name).toList())).toList();
        });
    }

    FacilityRecord applyFacility(Account actor, String name, String purpose) {
        requireRole(actor, Role.CUSTOMER);
        String label = text(name, "设施区名称", 70, true);
        String reason = text(purpose, "申请用途", 300, true);
        return store.write(db -> {
            if (records(db).stream().anyMatch(r -> r.facility().org().equals(actor.org())
                    && r.state() != FacilityState.REJECTED && r.facility().name().equalsIgnoreCase(label))) {
                throw error(HttpStatus.CONFLICT, "本机构已有同名设施或待审核申请");
            }
            Facility f = new Facility(id(), actor.org(), label, label + " · 模拟运行节点", label + " · 逻辑存储");
            FacilityRecord record = new FacilityRecord(f, actor.orgName(), actor.name(), reason,
                    FacilityState.PENDING, "", now());
            db.put(FACILITY, f.id(), actor.org(), record);
            return record;
        });
    }

    FacilityRecord reviewFacility(Account actor, String id, String action, String note) {
        requireRole(actor, Role.ADMIN);
        return store.write(db -> {
            FacilityRecord current = records(db).stream().filter(r -> r.facility().id().equals(id)).findFirst()
                    .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "设施不存在"));
            FacilityState next = switch (Objects.toString(action, "")) {
                case "APPROVE" -> current.state() == FacilityState.PENDING ? FacilityState.ACTIVE : null;
                case "REJECT" -> current.state() == FacilityState.PENDING ? FacilityState.REJECTED : null;
                case "DISABLE" -> current.state() == FacilityState.ACTIVE ? FacilityState.DISABLED : null;
                case "ENABLE" -> current.state() == FacilityState.DISABLED ? FacilityState.ACTIVE : null;
                default -> throw error(HttpStatus.BAD_REQUEST, "无效的设施操作");
            };
            if (next == null) throw error(HttpStatus.CONFLICT, "设施状态已变化，请刷新后重试");
            FacilityRecord result = new FacilityRecord(current.facility(), current.orgName(), current.applicant(),
                    current.purpose(), next, text(note, "审核意见", 300, next == FacilityState.REJECTED), current.createdAt());
            db.put(FACILITY, id, result.facility().org(), result);
            return result;
        });
    }

    List<Opening> openings(Account actor) {
        requireRole(actor, Role.CUSTOMER);
        return store.read(db -> db.byOwner(SPACE, actor.org(), Space.class).stream()
                .filter(s -> s.state() != State.DELETED).map(s -> {
                    if (s.state() == State.PAUSED) return new Opening(s.serviceId(), "PAUSED", null);
                    return access(db, actor, s) ? new Opening(s.serviceId(), "ACTIVE", s.id())
                            : new Opening(s.serviceId(), "RESTRICTED", null);
                }).toList());
    }

    List<Service> catalog(String search, Mode mode) {
        return store.read(db -> CatalogQuery.published(db.all(SERVICE, Service.class), search, mode));
    }

    Service catalogDetail(String id) {
        return store.read(db -> {
            Service service = service(db, id);
            if (service.status() != Status.PUBLISHED) {
                throw error(HttpStatus.NOT_FOUND, "该服务当前未上架");
            }
            return service;
        });
    }

    List<ServiceView> workbench(Account actor) {
        if (actor.role() == Role.CUSTOMER) {
            throw error(HttpStatus.FORBIDDEN, "当前账号无权进入工作台");
        }
        return store.read(db -> {
            List<Service> services = actor.role() == Role.ADMIN
                    ? db.all(SERVICE, Service.class) : db.byOwner(SERVICE, actor.org(), Service.class);
            List<Space> spaces = db.all(SPACE, Space.class);
            return services.stream().map(service -> {
                List<Instance> instances = spaces.stream().filter(space -> space.serviceId().equals(service.id()))
                        .filter(space -> space.state() != State.DELETED).map(space -> new Instance(space.id(),
                                account(space.owner()).orgName(), account(space.owner()).name(), space.state(),
                                space.version(), space.band(), space.facility().name(),
                                db.byOwner(VISIT, space.id(), Visit.class))).toList();
                return new ServiceView(service, db.byOwner(EVENT, service.id(), Event.class), instances.size(),
                        instances, instances.stream().mapToLong(item -> item.visits().size()).sum());
            }).toList();
        });
    }

    Attachment download(Account actor, String id, Purpose purpose, boolean spaceFile) {
        return store.read(db -> {
            if (spaceFile) return Attachments.get(db, authorizedSpace(db, actor, id).template(), purpose);
            Service service = actor.role() == Role.ADMIN ? service(db, id) : ownService(db, actor, id);
            return Attachments.get(db, service.template(), purpose);
        });
    }

    Service saveService(Account actor, String id, Template draft) {
        requireRole(actor, Role.PROVIDER);
        return store.write(db -> {
            Service previous = id == null ? null : ownService(db, actor, id);
            if (previous != null && switch (previous.status()) {
                case DRAFT, REJECTED, PAUSED -> false;
                default -> true;
            }) {
                throw error(HttpStatus.CONFLICT, "请在草稿、驳回或停用状态编辑服务");
            }
            String key = previous == null ? id() : previous.id();
            Template template = normalize(db, key, previous, actor, draft);
            Service service = new Service(key, actor.org(), actor.orgName(), template, Status.DRAFT, now(),
                    previous == null ? 1 : previous.version() + 1);
            save(db, service);
            event(db, service, actor, previous == null ? "CREATED" : "UPDATED", "");
            return service;
        });
    }

    Service transition(Account actor, String serviceId, String action, String note) {
        return store.write(db -> {
            Service service = service(db, serviceId);
            Status next;
            String reason = "";
            switch (action == null ? "" : action) {
                case "SUBMIT", "WITHDRAW", "PAUSE", "RESUME" -> {
                    requireRole(actor, Role.PROVIDER);
                    ownService(db, actor, serviceId);
                    next = switch (action) {
                        case "SUBMIT" -> {
                            requireStatus(service, Status.DRAFT, Status.REJECTED);
                            yield Status.PENDING;
                        }
                        case "WITHDRAW" -> {
                            requireStatus(service, Status.PENDING);
                            yield Status.DRAFT;
                        }
                        case "PAUSE" -> {
                            requireStatus(service, Status.PUBLISHED);
                            yield Status.PAUSED;
                        }
                        default -> {
                            requireStatus(service, Status.PAUSED);
                            yield Status.PUBLISHED;
                        }
                    };
                }
                case "APPROVE", "REJECT" -> {
                    requireRole(actor, Role.ADMIN);
                    requireStatus(service, Status.PENDING);
                    reason = text(note, "审核意见", 500, action.equals("REJECT"));
                    next = action.equals("APPROVE") ? Status.PUBLISHED : Status.REJECTED;
                }
                default -> throw error(HttpStatus.BAD_REQUEST, "无效的状态操作");
            }
            Service updated = new Service(service.id(), service.org(), service.provider(),
                    service.template(), next, now(), service.version());
            save(db, updated);
            event(db, updated, actor, action, reason);
            return updated;
        });
    }

    Space createSpace(Account actor, String serviceId, String name, String facilityId, boolean accepted,
                      Integer version, Map<String, Permission> permissions) {
        requireRole(actor, Role.CUSTOMER);
        String spaceName = text(name, "空间名称", 70, true);
        if (!accepted) {
            throw error(HttpStatus.BAD_REQUEST, "请先阅读并同意服务协议");
        }
        return store.write(db -> {
            Service service = service(db, serviceId);
            for (Space existing : db.byOwner(SPACE, actor.org(), Space.class)) {
                if (existing.state() != State.DELETED && existing.serviceId().equals(serviceId)) {
                    authorizeSpace(db, actor, existing);
                    return existing;
                }
            }
            requireStatus(service, Status.PUBLISHED);
            if (version == null || version != service.version()) {
                throw error(HttpStatus.CONFLICT, "服务版本已变化，请重新查看服务并确认配置");
            }
            Template template = service.template();
            if (template.mode() == Mode.SEMI_PRIVATE && permissions == null) {
                throw error(HttpStatus.BAD_REQUEST, "请明确确认服务商权限，可选择全部不授权");
            }
            Map<String, Permission> confirmed = new LinkedHashMap<>();
            if (permissions != null) permissions.forEach((person, level) -> {
                validatePermission(template, service.org(), person, level);
                if (level != Permission.NONE) confirmed.put(person, level);
            });
            Facility facility = template.mode() == Mode.SHARED
                    ? facility(db, template.facilityId(), service.org(), "服务商共享设施暂不可用，请联系服务商")
                    : facility(db, facilityId, actor.org(), "设施不可用，请重新载入服务配置并选择本机构设施");
            String spaceId = id();
            Space space = new Space(spaceId, service.id(), service.org(), actor.org(), actor.id(), spaceName,
                    template.mode(), facility, template, now(), directory.createBand(spaceId, actor),
                    State.ACTIVE, service.version());
            db.put(SPACE, space.id(), space.org(), space);
            if (space.mode() == Mode.SEMI_PRIVATE) {
                db.put(PROVIDER_GRANTS, spaceId, actor.org(), new Grants(confirmed));
                confirmed.forEach((person, level) -> audit(db, space, actor, "GRANT", person, "NONE", level.name()));
            }
            for (ResourceTemplate item : template.resources()) {
                Resource resource = new Resource(id(), space.id(), item.type(), item.name(),
                        item.content(), item.shared(), List.of(), 1);
                db.put(RESOURCE, resource.id(), space.id(), resource);
            }
            audit(db, space, actor, "SPACE_CREATED", actor.id(), "", "ACTIVE");
            return space;
        });
    }

    List<SpaceSummary> spaces(Account actor) {
        return store.read(db -> {
            List<Space> candidates = actor.role() == Role.CUSTOMER ? db.byOwner(SPACE, actor.org(), Space.class)
                    : db.all(SPACE, Space.class);
            return candidates.stream().filter(space -> space.state() == State.ACTIVE
                            ? access(db, actor, space) : space.state() == State.PAUSED && space.owner().equals(actor.id()))
                    .map(space -> new SpaceSummary(space.id(), space.template().name(), space.name(),
                            space.mode(), account(space.owner()).orgName(), space.createdAt(), space.state(),
                            space.owner().equals(actor.id()))).toList();
        });
    }

    State changeState(Account actor, String id, State next) {
        return store.write(db -> {
            Space space = existingSpace(db, id);
            if (!actor.id().equals(space.owner()) || !actor.org().equals(space.org())) {
                throw error(HttpStatus.FORBIDDEN, "仅本机构空间负责人可以管理实例");
            }
            if (next == null || next == space.state()) throw error(HttpStatus.CONFLICT, "无效的实例状态变更");
            db.put(SPACE, id, space.org(), space.withState(next));
            audit(db, space, actor, "INSTANCE_" + next, id, space.state().name(), next.name());
            return next;
        });
    }

    SpaceView space(Account actor, String id) {
        return space(actor, id, false);
    }

    SpaceView space(Account actor, String id, boolean entering) {
        return store.write(db -> {
            Space space = authorizedSpace(db, actor, id);
            // A deliberate entry counts once. Resource refreshes and rejected requests never count.
            if (entering) {
                Visit visit = new Visit(id(), id, actor.name(), now());
                db.put(VISIT, visit.id(), id, visit);
            }
            boolean manages = space.owner().equals(actor.id());
            List<Member> members = db.byOwner(MEMBER, id, Member.class);
            List<MemberView> people = new ArrayList<>();
            people.add(new MemberView(account(space.owner()), "OWNER"));
            for (Member member : members) {
                people.add(new MemberView(account(member.accountId()), member.editor() ? "EDITOR" : "READER"));
            }
            Map<String, Permission> permissions = grants(db, space);
            if (space.mode() == Mode.SEMI_PRIVATE) {
                directory.accounts().stream().filter(item -> item.role() == Role.PROVIDER && item.org().equals(space.providerOrg())
                                && permissions.containsKey(item.id()))
                        .forEach(item -> people.add(new MemberView(item, "PROVIDER")));
            }
            List<Account> options = manages ? directory.accounts().stream().filter(item -> item.role() == Role.CUSTOMER)
                    .filter(item -> item.org().equals(space.org()) && !item.id().equals(space.owner()))
                    .filter(item -> members.stream().noneMatch(member -> member.accountId().equals(item.id())))
                    .toList() : List.of();
            List<Resource> resources = db.byOwner(RESOURCE, id, Resource.class);
            Collections.reverse(resources);
            return new SpaceView(space, resources, people, options, canWrite(db, actor, space), manages,
                    manages ? db.byOwner(VISIT, id, Visit.class) : List.of(),
                    manages ? db.byOwner(EVENT, space.serviceId(), Event.class).stream()
                            .filter(event -> id.equals(event.spaceId())).toList() : List.of(), permissions);
        });
    }

    private Map<String, Permission> grants(PlatformStore.Session db, Space space) {
        if (space.mode() != Mode.SEMI_PRIVATE) return Map.of();
        // Only spaces created before explicit grants existed may inherit the template. An empty row is final.
        return db.find(PROVIDER_GRANTS, space.id(), Grants.class).map(Grants::permissions).orElseGet(() -> {
            Map<String, Permission> legacy = new LinkedHashMap<>();
            space.template().collaborators().forEach(person -> legacy.put(person,
                    space.template().providerMayWrite() ? Permission.EDITOR : Permission.READER));
            return legacy;
        });
    }

    private void validatePermission(Template template, String org, String person, Permission permission) {
        if (permission == null) throw error(HttpStatus.BAD_REQUEST, "请指定服务商权限");
        if (template.mode() != Mode.SEMI_PRIVATE || !template.collaborators().contains(person)
                || account(person).role() != Role.PROVIDER || !org.equals(account(person).org())) {
            throw error(HttpStatus.FORBIDDEN, "只能授权模板指定的服务商候选人");
        }
        if (permission == Permission.EDITOR && !template.providerMayWrite()) {
            throw error(HttpStatus.FORBIDDEN, "该服务仅允许服务商查看");
        }
    }

    void providerPermission(Account actor, String id, String person, Permission permission) {
        store.write(db -> {
            Space space = authorizedSpace(db, actor, id);
            if (!space.owner().equals(actor.id())) throw error(HttpStatus.FORBIDDEN, "仅空间负责人可授权服务商");
            validatePermission(space.template(), space.providerOrg(), person, permission);
            Map<String, Permission> current = new LinkedHashMap<>(grants(db, space));
            Permission before = current.getOrDefault(person, Permission.NONE);
            if (permission == before) return null;
            if (permission == Permission.NONE) current.remove(person);
            else current.put(person, permission);
            db.put(PROVIDER_GRANTS, id, space.org(), new Grants(current));
            audit(db, space, actor, permission == Permission.NONE ? "REVOKE" : before == Permission.NONE ? "GRANT" : "CHANGE",
                    person, before.name(), permission.name());
            return null;
        });
    }

    void member(Account actor, String spaceId, String accountId, Boolean editor) {
        store.write(db -> {
            Space space = authorizedSpace(db, actor, spaceId);
            if (!space.owner().equals(actor.id())) {
                throw error(HttpStatus.FORBIDDEN, "仅空间负责人可维护成员");
            }
            Account person = account(accountId);
            if (person.role() != Role.CUSTOMER || !person.org().equals(space.org())
                    || person.id().equals(space.owner())) {
                throw error(HttpStatus.FORBIDDEN, "仅可管理本机构的其他客户账号");
            }
            String key = memberKey(spaceId, accountId);
            String before = db.find(MEMBER, key, Member.class).map(item -> item.editor() ? "EDITOR" : "READER")
                    .orElse("NONE");
            String after = editor == null ? "NONE" : editor ? "EDITOR" : "READER";
            if (before.equals(after)) return null;
            audit(db, space, actor, editor == null ? "REVOKE" : before.equals("NONE") ? "GRANT" : "CHANGE",
                    accountId, before, after);
            if (editor == null) {
                db.delete(MEMBER, key);
            } else {
                db.put(MEMBER, key, spaceId, new Member(spaceId, accountId, editor));
            }
            return null;
        });
    }

    Resource resource(Account actor, String spaceId, String resourceId, String operation, String value, String entryId) {
        return resource(actor, spaceId, resourceId, operation, value, entryId, null, null);
    }

    Resource resource(Account actor, String spaceId, String resourceId, String operation, String value, String entryId,
                      Integer version, TaskDetails task) {
        return store.write(db -> {
            Space space = authorizedSpace(db, actor, spaceId);
            if (!canWrite(db, actor, space)) {
                throw error(HttpStatus.FORBIDDEN, "当前角色只有读取权限");
            }
            Resource resource = db.find(RESOURCE, resourceId, Resource.class)
                    .filter(item -> item.spaceId().equals(spaceId))
                    .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "资源不存在"));
            if (resource.shared()) {
                throw error(HttpStatus.FORBIDDEN, "共享模板资源是只读的");
            }
            String content = resource.content();
            List<Entry> entries = new ArrayList<>(resource.entries());
            switch (operation == null ? "" : operation) {
                case "EDIT" -> {
                    requireKind(resource, Kind.DOCUMENT);
                    if (version == null) throw error(HttpStatus.BAD_REQUEST, "请携带文档版本");
                    if (version != resource.version()) throw error(HttpStatus.CONFLICT, "文档已被其他成员修改，草稿已保留");
                    content = text(value, "文档正文", 10000, false);
                }
                case "ADD" -> {
                    requireKind(resource, Kind.BOARD, Kind.TOOL);
                    TaskDetails details = resource.type() == Kind.TOOL ? validateTask(db, space, task) : null;
                    entries.add(new Entry(id(), text(value, "内容", 1500, true), actor.name(), now(), false, details));
                }
                case "TOGGLE", "ASSIGN" -> {
                    requireKind(resource, Kind.TOOL);
                    int index = 0;
                    while (index < entries.size() && !entries.get(index).id().equals(entryId)) {
                        index++;
                    }
                    if (index == entries.size()) {
                        throw error(HttpStatus.NOT_FOUND, "事项不存在");
                    }
                    Entry entry = entries.get(index);
                    boolean toggle = operation.equals("TOGGLE");
                    if (!toggle && task == null) throw error(HttpStatus.BAD_REQUEST, "请提供事项配置");
                    entries.set(index, new Entry(entry.id(), entry.text(), entry.author(), entry.at(),
                            toggle ? !entry.done() : entry.done(), toggle ? entry.task() : validateTask(db, space, task)));
                }
                default -> throw error(HttpStatus.BAD_REQUEST, "无效的资源操作");
            }
            Resource updated = new Resource(resource.id(), spaceId, resource.type(), resource.name(),
                    content, false, entries, resource.version() + 1);
            db.put(RESOURCE, updated.id(), spaceId, updated);
            audit(db, space, actor, "RESOURCE_" + operation, resourceId, "", resource.type().name());
            return updated;
        });
    }

    private TaskDetails validateTask(PlatformStore.Session db, Space space, TaskDetails task) {
        if (task == null) return new TaskDetails("", "", Priority.NORMAL);
        String assignee = Objects.toString(task.assignee(), "");
        if (!assignee.isEmpty() && !access(db, account(assignee), space)) {
            throw error(HttpStatus.FORBIDDEN, "负责人必须是当前空间成员");
        }
        String date = Objects.toString(task.dueDate(), "");
        if (!date.isEmpty()) {
            try {
                if (date.length() != 10 || LocalDate.parse(date).getYear() < 1) {
                    throw error(HttpStatus.BAD_REQUEST, "请填写有效的截止日期");
                }
            } catch (DateTimeParseException e) {
                throw error(HttpStatus.BAD_REQUEST, "请填写有效的截止日期");
            }
        }
        return new TaskDetails(assignee, date, task.priority() == null ? Priority.NORMAL : task.priority());
    }

    private Template normalize(PlatformStore.Session db, String key, Service previous, Account actor, Template template) {
        if (template == null || template.mode() == null) {
            throw error(HttpStatus.BAD_REQUEST, "请选择空间模式");
        }
        if (template.resources() == null || template.resources().isEmpty() || template.resources().size() > 30) {
            throw error(HttpStatus.BAD_REQUEST, "请配置 1 到 30 项资源");
        }
        List<ResourceTemplate> resources = template.resources().stream().map(item -> {
            if (item == null || item.type() == null) {
                throw error(HttpStatus.BAD_REQUEST, "请选择资源类型");
            }
            return new ResourceTemplate(item.type(), text(item.name(), "资源名称", 70, true),
                    text(item.content(), "资源说明或正文", 10000, false), item.shared());
        }).toList();
        String facilityId = template.mode() == Mode.SHARED
                ? facility(db, template.facilityId(), actor.org(), "请选择当前机构的可用设施区").id() : "";
        List<String> collaborators = template.mode() == Mode.SEMI_PRIVATE ? template.collaborators().stream()
                .distinct().toList() : List.of();
        for (String collaborator : collaborators) {
            Account person = account(collaborator);
            if (person.role() != Role.PROVIDER || !person.org().equals(actor.org())) {
                throw error(HttpStatus.FORBIDDEN, "仅能指定本服务商的协作人员");
            }
        }
        return new Template(text(template.name(), "服务名称", 70, true),
                text(template.description(), "简介", 500, true), text(template.category(), "分类", 30, true),
                template.mode(), facilityId, text(template.protocol(), "服务协议", 10000, true),
                text(template.instructions(), "使用说明", 10000, true),
                template.editorMayWrite(), template.providerMayWrite(), resources, collaborators,
                Attachments.save(db, key, previous, template.files()));
    }

    private boolean access(PlatformStore.Session db, Account actor, Space space) {
        return switch (actor.role()) {
            case ADMIN -> false;
            case PROVIDER -> space.mode() == Mode.SEMI_PRIVATE && space.providerOrg().equals(actor.org())
                    && space.template().collaborators().contains(actor.id()) && grants(db, space).containsKey(actor.id());
            case CUSTOMER -> space.org().equals(actor.org()) && (space.owner().equals(actor.id())
                    || db.find(MEMBER, memberKey(space.id(), actor.id()), Member.class).isPresent());
        };
    }

    private boolean canWrite(PlatformStore.Session db, Account actor, Space space) {
        if (space.owner().equals(actor.id())) {
            return true;
        }
        if (actor.role() == Role.PROVIDER) {
            return space.template().providerMayWrite() && grants(db, space).get(actor.id()) == Permission.EDITOR;
        }
        return space.template().editorMayWrite()
                && db.find(MEMBER, memberKey(space.id(), actor.id()), Member.class).map(Member::editor).orElse(false);
    }

    private void authorizeSpace(PlatformStore.Session db, Account actor, Space space) {
        if (space.state() != State.ACTIVE || !access(db, actor, space)) {
            throw error(HttpStatus.FORBIDDEN, "当前账号无权进入此空间");
        }
    }

    private Space authorizedSpace(PlatformStore.Session db, Account actor, String id) {
        Space space = existingSpace(db, id);
        authorizeSpace(db, actor, space);
        return space;
    }

    private Space existingSpace(PlatformStore.Session db, String id) {
        return db.find(SPACE, id, Space.class).filter(space -> space.state() != State.DELETED)
                .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "服务空间不存在"));
    }

    private Service service(PlatformStore.Session db, String id) {
        return db.find(SERVICE, id, Service.class).orElseThrow(() -> error(HttpStatus.NOT_FOUND, "服务不存在"));
    }

    private Service ownService(PlatformStore.Session db, Account actor, String id) {
        Service service = service(db, id);
        requireRole(actor, Role.PROVIDER);
        if (!service.org().equals(actor.org())) {
            throw error(HttpStatus.FORBIDDEN, "只能管理本机构的服务");
        }
        return service;
    }

    private Facility facility(PlatformStore.Session db, String id, String org, String message) {
        return records(db).stream().filter(r -> r.state() == FacilityState.ACTIVE)
                .map(FacilityRecord::facility).filter(item -> item.id().equals(id) && item.org().equals(org)).findFirst()
                .orElseThrow(() -> error(HttpStatus.BAD_REQUEST, message));
    }

    private void seed(PlatformStore.Session db, String id, String name, String category, Mode mode,
                      Status status, String description) {
        Account provider = account("provider");
        Template template = new Template(name, description, category, mode, "vendor-main",
                "本服务用于本地学习演示。仅在授权空间内访问资料，请勿上传真实业务数据。",
                "开通服务后，在服务空间的文档区阅读说明，用消息板沟通进度，用事项清单记录任务。",
                true, true, List.of(
                new ResourceTemplate(Kind.DOCUMENT, "使用指南", "先确认工作范围，再在消息板记录进度。", true),
                new ResourceTemplate(Kind.DOCUMENT, "项目工作记录", "在这里记录本空间的工作内容。", false),
                new ResourceTemplate(Kind.BOARD, "进度消息板", "发布进展与问题。", false),
                new ResourceTemplate(Kind.TOOL, "事项清单", "添加事项并标记处理状态。", false)));
        Service service = new Service(id, provider.org(), provider.orgName(), template, status, now());
        save(db, service);
        event(db, service, provider, "CREATED", "初始化本地演示服务");
        if (status == Status.PENDING || status == Status.PUBLISHED) {
            event(db, service, provider, "SUBMIT", "");
        }
        if (status == Status.PUBLISHED) {
            event(db, service, account("admin"), "APPROVE", "内置演示服务已上架");
        }
    }

    private static void save(PlatformStore.Session db, Service service) {
        db.put(SERVICE, service.id(), service.org(), service);
    }

    private static void event(PlatformStore.Session db, Service service, Account actor, String action, String note) {
        Event entry = new Event(id(), service.id(), actor.name(), action, note, now(), null, null, null, null);
        db.put(EVENT, entry.id(), service.id(), entry);
    }

    private static void audit(PlatformStore.Session db, Space space, Account actor, String action,
                              String target, String before, String after) {
        Event event = new Event(id(), space.serviceId(), actor.name(), action, "", now(), space.id(), target, before, after);
        db.put(EVENT, event.id(), space.serviceId(), event);
    }

    private static void requireRole(Account actor, Role role) {
        if (actor.role() != role) {
            throw error(HttpStatus.FORBIDDEN, "当前账号无权执行此操作");
        }
    }

    private static void requireStatus(Service service, Status... allowed) {
        if (!List.of(allowed).contains(service.status())) {
            throw error(HttpStatus.CONFLICT, "当前服务状态不支持此操作");
        }
    }

    private static void requireKind(Resource resource, Kind... allowed) {
        if (!List.of(allowed).contains(resource.type())) {
            throw error(HttpStatus.BAD_REQUEST, "此类资源不支持该操作");
        }
    }

    private static String text(String value, String label, int limit, boolean required) {
        String clean = Objects.toString(value, "").strip();
        if ((required && clean.isEmpty()) || clean.length() > limit) {
            throw error(HttpStatus.BAD_REQUEST, label + "必须符合" + (required ? " 1 至 " : "最多 ") + limit + " 字的限制");
        }
        return clean;
    }

    private static String memberKey(String spaceId, String actorId) {
        return spaceId + ":" + actorId;
    }

    private static String now() {
        return Instant.now().toString();
    }

    private static String id() {
        return UUID.randomUUID().toString();
    }

    private static ResponseStatusException error(HttpStatus status, String message) {
        return new ResponseStatusException(status, message);
    }
}
