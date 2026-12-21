package local.platform;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

import static local.platform.PlatformData.*;
import static local.platform.PlatformStore.Table.*;

@org.springframework.stereotype.Service
class PlatformService {
    static final List<Account> ACCOUNTS = List.of(
            new Account("customer-a", "林晓", Role.CUSTOMER, "north", "北辰客户机构"),
            new Account("customer-b", "周宁", Role.CUSTOMER, "south", "向南客户机构"),
            new Account("customer-staff", "陈禾", Role.CUSTOMER, "north", "北辰客户机构"),
            new Account("provider", "许诺", Role.PROVIDER, "vendor", "同舟服务团队"),
            new Account("admin", "平台管理员", Role.ADMIN, "platform", "本地运营平台")
    );
    private static final List<Facility> FACILITIES = List.of(
            new Facility("vendor-main", "vendor", "服务商共享设施区", "共享应用运行节点", "本地逻辑存储"),
            new Facility("north-main", "north", "北辰私有设施区", "北辰应用运行节点", "北辰本地逻辑存储"),
            new Facility("south-main", "south", "向南私有设施区", "向南应用运行节点", "向南本地逻辑存储")
    );
    private final PlatformStore store;

    PlatformService(PlatformStore store) {
        this.store = store;
        store.write(db -> {
            if (db.all(SERVICE, Service.class).isEmpty()) {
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
        return ACCOUNTS.stream().filter(account -> account.id().equals(id)).findFirst()
                .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "没有这个本地账号"));
    }

    List<Facility> facilities(Account account) {
        return FACILITIES.stream().filter(facility -> facility.org().equals(account.org())).toList();
    }

    List<Service> catalog(String search, Mode mode) {
        String query = search == null ? "" : search.strip().toLowerCase(Locale.ROOT);
        return store.read(db -> db.all(SERVICE, Service.class).stream()
                .filter(service -> service.status() == Status.PUBLISHED)
                .filter(service -> mode == null || service.template().mode() == mode)
                .filter(service -> (service.template().name() + service.template().description()
                        + service.provider()).toLowerCase(Locale.ROOT).contains(query))
                .toList());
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
            return services.stream().map(service -> new ServiceView(service,
                    db.byOwner(EVENT, service.id(), Event.class),
                    spaces.stream().filter(space -> space.serviceId().equals(service.id())).count())).toList();
        });
    }

    Service saveService(Account actor, String id, Template draft) {
        requireRole(actor, Role.PROVIDER);
        Template template = normalize(actor, draft);
        return store.write(db -> {
            Service previous = id == null ? null : ownService(db, actor, id);
            if (previous != null && switch (previous.status()) {
                case DRAFT, REJECTED, PAUSED -> false;
                default -> true;
            }) {
                throw error(HttpStatus.CONFLICT, "请在草稿、驳回或停用状态编辑服务");
            }
            Service service = new Service(previous == null ? id() : previous.id(), actor.org(),
                    actor.orgName(), template, Status.DRAFT, now());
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
                    service.template(), next, now());
            save(db, updated);
            event(db, updated, actor, action, reason);
            return updated;
        });
    }

    Space createSpace(Account actor, String serviceId, String name, String facilityId, boolean accepted) {
        requireRole(actor, Role.CUSTOMER);
        String spaceName = text(name, "空间名称", 70, true);
        if (!accepted) {
            throw error(HttpStatus.BAD_REQUEST, "请先阅读并同意服务协议");
        }
        return store.write(db -> {
            Service service = service(db, serviceId);
            for (Space existing : db.byOwner(SPACE, actor.org(), Space.class)) {
                if (existing.serviceId().equals(serviceId)) {
                    authorizeSpace(db, actor, existing);
                    return existing;
                }
            }
            requireStatus(service, Status.PUBLISHED);
            Template template = service.template();
            Facility facility = template.mode() == Mode.SHARED
                    ? facility(template.facilityId(), service.org()) : facility(facilityId, actor.org());
            Space space = new Space(id(), service.id(), service.org(), actor.org(), actor.id(), spaceName,
                    template.mode(), facility, template, now());
            db.put(SPACE, space.id(), space.org(), space);
            for (ResourceTemplate item : template.resources()) {
                Resource resource = new Resource(id(), space.id(), item.type(), item.name(),
                        item.content(), item.shared(), List.of());
                db.put(RESOURCE, resource.id(), space.id(), resource);
            }
            event(db, service, actor, "SPACE_CREATED", "客户已开通服务");
            return space;
        });
    }

    List<SpaceSummary> spaces(Account actor) {
        return store.read(db -> {
            List<Space> candidates = actor.role() == Role.CUSTOMER ? db.byOwner(SPACE, actor.org(), Space.class)
                    : db.all(SPACE, Space.class);
            return candidates.stream().filter(space -> access(db, actor, space))
                    .map(space -> new SpaceSummary(space.id(), space.template().name(), space.name(),
                            space.mode(), account(space.owner()).orgName(), space.createdAt())).toList();
        });
    }

    SpaceView space(Account actor, String id) {
        return store.read(db -> {
            Space space = authorizedSpace(db, actor, id);
            boolean manages = space.owner().equals(actor.id());
            List<Member> members = db.byOwner(MEMBER, id, Member.class);
            List<MemberView> people = new ArrayList<>();
            people.add(new MemberView(account(space.owner()), "OWNER"));
            for (Member member : members) {
                people.add(new MemberView(account(member.accountId()), member.editor() ? "EDITOR" : "READER"));
            }
            if (space.mode() == Mode.SEMI_PRIVATE) {
                ACCOUNTS.stream().filter(item -> item.role() == Role.PROVIDER && item.org().equals(space.providerOrg()))
                        .forEach(item -> people.add(new MemberView(item, "PROVIDER")));
            }
            List<Account> options = manages ? ACCOUNTS.stream().filter(item -> item.role() == Role.CUSTOMER)
                    .filter(item -> item.org().equals(space.org()) && !item.id().equals(space.owner()))
                    .filter(item -> members.stream().noneMatch(member -> member.accountId().equals(item.id())))
                    .toList() : List.of();
            List<Resource> resources = db.byOwner(RESOURCE, id, Resource.class);
            Collections.reverse(resources);
            return new SpaceView(space, resources, people, options, canWrite(db, actor, space), manages);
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
            if (editor == null) {
                db.delete(MEMBER, key);
            } else {
                db.put(MEMBER, key, spaceId, new Member(spaceId, accountId, editor));
            }
            return null;
        });
    }

    Resource resource(Account actor, String spaceId, String resourceId, String operation, String value, String entryId) {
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
                    content = text(value, "文档正文", 10000, false);
                }
                case "ADD" -> {
                    requireKind(resource, Kind.BOARD, Kind.TOOL);
                    entries.add(new Entry(id(), text(value, "内容", 1500, true), actor.name(), now(), false));
                }
                case "TOGGLE" -> {
                    requireKind(resource, Kind.TOOL);
                    int index = 0;
                    while (index < entries.size() && !entries.get(index).id().equals(entryId)) {
                        index++;
                    }
                    if (index == entries.size()) {
                        throw error(HttpStatus.NOT_FOUND, "事项不存在");
                    }
                    Entry entry = entries.get(index);
                    entries.set(index, new Entry(entry.id(), entry.text(), entry.author(), entry.at(), !entry.done()));
                }
                default -> throw error(HttpStatus.BAD_REQUEST, "无效的资源操作");
            }
            Resource updated = new Resource(resource.id(), spaceId, resource.type(), resource.name(),
                    content, false, entries);
            db.put(RESOURCE, updated.id(), spaceId, updated);
            return updated;
        });
    }

    private Template normalize(Account actor, Template template) {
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
        String facilityId = template.mode() == Mode.SHARED ? facility(template.facilityId(), actor.org()).id() : "";
        return new Template(text(template.name(), "服务名称", 70, true),
                text(template.description(), "简介", 500, true), text(template.category(), "分类", 30, true),
                template.mode(), facilityId, text(template.protocol(), "服务协议", 10000, true),
                text(template.instructions(), "使用说明", 10000, true),
                template.editorMayWrite(), template.providerMayWrite(), resources);
    }

    private boolean access(PlatformStore.Session db, Account actor, Space space) {
        return switch (actor.role()) {
            case ADMIN -> false;
            case PROVIDER -> space.mode() == Mode.SEMI_PRIVATE && space.providerOrg().equals(actor.org());
            case CUSTOMER -> space.org().equals(actor.org()) && (space.owner().equals(actor.id())
                    || db.find(MEMBER, memberKey(space.id(), actor.id()), Member.class).isPresent());
        };
    }

    private boolean canWrite(PlatformStore.Session db, Account actor, Space space) {
        if (space.owner().equals(actor.id())) {
            return true;
        }
        if (actor.role() == Role.PROVIDER) {
            return space.template().providerMayWrite();
        }
        return space.template().editorMayWrite()
                && db.find(MEMBER, memberKey(space.id(), actor.id()), Member.class).map(Member::editor).orElse(false);
    }

    private void authorizeSpace(PlatformStore.Session db, Account actor, Space space) {
        if (!access(db, actor, space)) {
            throw error(HttpStatus.FORBIDDEN, "当前账号无权进入此空间");
        }
    }

    private Space authorizedSpace(PlatformStore.Session db, Account actor, String id) {
        Space space = db.find(SPACE, id, Space.class)
                .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "服务空间不存在"));
        authorizeSpace(db, actor, space);
        return space;
    }

    private Service service(PlatformStore.Session db, String id) {
        return db.find(SERVICE, id, Service.class).orElseThrow(() -> error(HttpStatus.NOT_FOUND, "服务不存在"));
    }

    private Service ownService(PlatformStore.Session db, Account actor, String id) {
        Service service = service(db, id);
        if (!service.org().equals(actor.org())) {
            throw error(HttpStatus.FORBIDDEN, "只能管理本机构的服务");
        }
        return service;
    }

    private Facility facility(String id, String org) {
        return FACILITIES.stream().filter(item -> item.id().equals(id) && item.org().equals(org)).findFirst()
                .orElseThrow(() -> error(HttpStatus.BAD_REQUEST, "请选择当前机构的可用设施区"));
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
        Event entry = new Event(id(), service.id(), actor.name(), action, note, now());
        db.put(EVENT, entry.id(), service.id(), entry);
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
