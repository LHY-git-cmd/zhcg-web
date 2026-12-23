package local.platform;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static local.platform.PlatformData.*;
import static local.platform.PlatformStore.Table.ATTACHMENT;

/** File bodies stay outside the template JSON. Only references in the previous version can be reused. */
final class Attachments {
    private Attachments() {}
    static List<Attachment> save(PlatformStore.Session db, String serviceId, Service previous, List<Attachment> files) {
        List<Attachment> refs = new ArrayList<>();
        Set<Purpose> used = EnumSet.noneOf(Purpose.class);
        for (Attachment file : files) {
            if (file == null || file.purpose() == null || !used.add(file.purpose())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "协议与说明各限一个附件");
            }
            if (file.bytes() == null) {
                if (previous == null || !previous.template().files().contains(file)) {
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "不可引用其他服务或版本的附件");
                }
                refs.add(file);
                continue;
            }
            if (file.name() == null || !file.name().matches("(?i)[^/\\\\\\p{Cntrl}]{1,100}\\.(txt|pdf|docx)")
                    || file.bytes().length == 0 || file.bytes().length > 1024 * 1024) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "附件限非空 TXT、PDF 或 DOCX，每份不超过 1 MiB");
            }
            String id = UUID.randomUUID().toString();
            db.put(ATTACHMENT, id, serviceId, new Attachment(file.purpose(), id, file.name(), file.bytes()));
            refs.add(new Attachment(file.purpose(), id, file.name(), null));
        }
        return refs;
    }

    static Attachment get(PlatformStore.Session db, Template template, Purpose purpose) {
        return template.files().stream().filter(file -> file.purpose() == purpose).findFirst()
                .flatMap(file -> db.find(ATTACHMENT, file.id(), Attachment.class))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "附件不存在"));
    }
}
