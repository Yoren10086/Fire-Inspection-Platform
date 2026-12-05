package cn.nfcc;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import cn.nfcc.Access.Account;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class Attachments {
    static final long MAX_SIZE = 10L * 1024 * 1024;
    private static final Set<String> DEMO_FILES = Set.of("demo-lighting.webp", "demo-aisle.webp");

    private final JdbcTemplate jdbc;
    private final Access access;
    private final Path directory;
    private final boolean demoEnabled;

    public Attachments(JdbcTemplate jdbc, Access access, @Value("${nfcc.upload-dir}") String directory,
                       @Value("${nfcc.demo-enabled}") boolean demoEnabled) {
        this.jdbc = jdbc;
        this.access = access;
        this.directory = Path.of(directory).toAbsolutePath().normalize();
        this.demoEnabled = demoEnabled;
    }

    public record Photo(String id, String name, String url) {
    }

    record Download(Resource resource, String mediaType, String name, long length) {
    }

    private record Attachment(String id, String ownerId, String name, String mediaType, long length,
                              String storedName, String taskItemId, String issueEventId) {
        Photo photo() {
            return new Photo(id, name, "/api/attachments/" + id);
        }
    }

    public Photo upload(MultipartFile file) {
        Account actor = access.current();
        if (!actor.permits("report") && !actor.permits("repair")) {
            throw ApiException.forbidden("当前账号没有上传证据的权限。");
        }
        if (file.isEmpty()) {
            throw ApiException.badRequest("请选择照片。");
        }
        if (file.getSize() > MAX_SIZE) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "照片大小不能超过 10 MB。");
        }
        String id = UUID.randomUUID().toString();
        String name = displayName(file.getOriginalFilename());
        String storedName = id + ".image";
        Path filePath = directory.resolve(storedName);
        boolean copied = false;
        try {
            String mediaType;
            try (InputStream data = file.getInputStream()) {
                mediaType = imageType(data.readNBytes(12));
            }
            Files.createDirectories(directory);
            try (InputStream data = file.getInputStream()) {
                Files.copy(data, filePath);
                copied = true;
            }
            jdbc.update("""
                    INSERT INTO nf_attachment (id, owner_id, name, media_type, byte_length, stored_name, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, id, actor.id(), name, mediaType, file.getSize(), storedName, Timestamp.from(Instant.now()));
            return new Photo(id, name, "/api/attachments/" + id);
        } catch (IOException error) {
            deleteFile(filePath, error);
            throw new IllegalStateException("Unable to store evidence image", error);
        } catch (RuntimeException error) {
            if (copied) {
                deleteFile(filePath, error);
            }
            throw error;
        }
    }

    Download download(String id) {
        Account actor = access.current();
        Attachment attachment = read(id, false);
        if (attachment == null || !canRead(actor, attachment)) {
            throw ApiException.notFound("照片不存在，或当前账号无权访问。");
        }
        Resource resource = resource(attachment);
        if (resource == null || !resource.isReadable()) {
            throw ApiException.notFound("照片文件已不可用。");
        }
        return new Download(resource, attachment.mediaType(), attachment.name(), attachment.length());
    }

    public List<Photo> forTaskItem(String itemId) {
        return photosFor("task_item_id", itemId);
    }

    public List<Photo> forIssueEvent(String eventId) {
        return photosFor("issue_event_id", eventId);
    }

    public void claim(List<String> ids, String taskItemId, String issueEventId) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        if (taskItemId == null && issueEventId == null) {
            throw new IllegalArgumentException("An attachment must have an evidence record");
        }
        if (ids.size() > 20 || ids.stream().anyMatch(id -> id == null || id.length() > 64)
                || new HashSet<>(ids).size() != ids.size()) {
            throw ApiException.badRequest("请提供有效且不重复的照片。");
        }

        String actor = access.current().id();
        for (String id : ids.stream().sorted().toList()) {
            Attachment attachment = read(id, true);
            if (attachment == null || !actor.equals(attachment.ownerId())
                    || attachment.taskItemId() != null || attachment.issueEventId() != null) {
                throw ApiException.badRequest("选中的照片无效或已关联其他记录。");
            }
        }
        for (String id : ids) {
            jdbc.update("UPDATE nf_attachment SET task_item_id = ?, issue_event_id = ? WHERE id = ?",
                    taskItemId, issueEventId, id);
        }
    }

    public void associateTaskPhotosWithEvent(String taskItemId, String eventId) {
        jdbc.update("""
                UPDATE nf_attachment SET issue_event_id = ?
                WHERE task_item_id = ? AND issue_event_id IS NULL
                """, eventId, taskItemId);
    }

    public void archiveTaskItem(String itemId) {
        jdbc.update("UPDATE nf_attachment SET task_item_id = NULL WHERE task_item_id = ?", itemId);
    }

    private List<Photo> photosFor(String column, String recordId) {
        String select = "SELECT id, name FROM nf_attachment WHERE " + column + " = ? ORDER BY created_at, id";
        return jdbc.query(select, (rs, row) -> new Photo(rs.getString("id"), rs.getString("name"),
                "/api/attachments/" + rs.getString("id")), recordId);
    }

    private Attachment read(String id, boolean lock) {
        if (id == null || id.length() > 64) {
            return null;
        }
        String select = """
                SELECT id, owner_id, name, media_type, byte_length, stored_name, task_item_id, issue_event_id
                FROM nf_attachment WHERE id = ?
                """;
        if (lock) {
            select += " FOR UPDATE";
        }
        return jdbc.query(select, (rs, row) -> new Attachment(rs.getString("id"), rs.getString("owner_id"),
                rs.getString("name"), rs.getString("media_type"), rs.getLong("byte_length"),
                rs.getString("stored_name"), rs.getString("task_item_id"), rs.getString("issue_event_id")), id)
                .stream().findFirst().orElse(null);
    }

    private boolean canRead(Account actor, Attachment attachment) {
        boolean unbound = attachment.issueEventId() == null && attachment.taskItemId() == null;
        if (unbound) {
            return actor.id().equals(attachment.ownerId());
        }
        if (attachment.issueEventId() != null) {
            List<String> sites = jdbc.queryForList("""
                    SELECT i.site_id FROM nf_issue_event e JOIN nf_issue i ON i.id = e.issue_id WHERE e.id = ?
                    """, String.class, attachment.issueEventId());
            if (sites.stream().anyMatch(actor::hasSite)) {
                return true;
            }
        }
        if (attachment.taskItemId() == null) {
            return false;
        }
        return jdbc.query("""
                SELECT t.site_id, t.inspector_id FROM nf_task_item item JOIN nf_task t ON t.id = item.task_id
                WHERE item.id = ?
                """, (rs, row) -> actor.hasSite(rs.getString("site_id"))
                && (actor.id().equals(rs.getString("inspector_id")) || actor.permits("publish")),
                attachment.taskItemId()).stream().anyMatch(Boolean.TRUE::equals);
    }

    private Resource resource(Attachment attachment) {
        if (demoEnabled && DEMO_FILES.contains(attachment.storedName())) {
            return new ClassPathResource("demo-evidence/" + attachment.storedName());
        }
        if (attachment.storedName().equals(attachment.id() + ".image")
                && attachment.id().matches("[0-9a-f-]{36}")) {
            return new FileSystemResource(directory.resolve(attachment.storedName()));
        }
        return null;
    }

    static String displayName(String original) {
        if (original == null) {
            return "证据照片";
        }
        String clean = original.replace('\\', '/');
        clean = clean.substring(clean.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}\\u007F]", "").strip();
        if (clean.isBlank()) {
            return "证据照片";
        }
        int count = clean.codePointCount(0, clean.length());
        return count <= 200 ? clean : clean.substring(0, clean.offsetByCodePoints(0, 200));
    }

    static String imageType(byte[] bytes) {
        if (prefix(bytes, 0, 0xff, 0xd8, 0xff)) {
            return "image/jpeg";
        }
        if (prefix(bytes, 0, 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)) {
            return "image/png";
        }
        if (prefix(bytes, 0, 'R', 'I', 'F', 'F') && prefix(bytes, 8, 'W', 'E', 'B', 'P')) {
            return "image/webp";
        }
        throw ApiException.badRequest("请上传 JPG、PNG 或 WebP 照片。");
    }

    private static boolean prefix(byte[] bytes, int offset, int... signature) {
        if (bytes.length < offset + signature.length) {
            return false;
        }
        for (int index = 0; index < signature.length; index++) {
            if (Byte.toUnsignedInt(bytes[offset + index]) != signature[index]) {
                return false;
            }
        }
        return true;
    }

    private static void deleteFile(Path file, Exception original) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException cleanup) {
            original.addSuppressed(cleanup);
        }
    }
}
