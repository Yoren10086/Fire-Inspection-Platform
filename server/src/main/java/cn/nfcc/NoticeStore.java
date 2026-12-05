package cn.nfcc;

import java.io.IOException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import cn.nfcc.Access.Account;
import cn.nfcc.Attachments.Photo;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import static cn.nfcc.WorkflowRules.*;

@Service
public class NoticeStore {
    private static final String FIELDS = """
            SELECT id, title, body, sample, action_path, action_label, author_id, updated_at, published_at, version
            FROM nf_notice
            """;

    private final JdbcTemplate jdbc;
    private final Access access;

    public NoticeStore(JdbcTemplate jdbc, Access access) {
        this.jdbc = jdbc;
        this.access = access;
    }

    public record Notice(String id, String title, String body, String sample, String path, String action,
                         String author, Instant updatedAt, Instant publishedAt, int version, List<Photo> images) {
    }

    public record Input(String title, String body, boolean keepSample, boolean published, int version, List<String> imageIds) {
    }

    record Image(String name, String mediaType, byte[] bytes) {
    }

    private record Row(String id, String title, String body, String sample, String path, String action,
                       String author, Instant updatedAt, Instant publishedAt, int version) {
    }

    @Transactional(readOnly = true)
    public List<Notice> list(boolean manage) {
        if (manage) manager();
        else access.current();
        String filter = manage ? " ORDER BY updated_at DESC, id" :
                " WHERE published_at IS NOT NULL ORDER BY published_at DESC, id";
        return jdbc.query(FIELDS + filter, this::row).stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public Notice get(String id, boolean manage) {
        if (manage) manager();
        else access.current();
        return view(find(id, !manage, false));
    }

    @Transactional
    public Notice save(String id, Input input) {
        Account actor = manager();
        String title = text(input.title(), 100, "通告标题", true);
        String body = text(input.body(), 12000, "通告正文", true);
        List<String> images = photos(input.imageIds());
        require(images.size() <= 8, "每条通告最多上传 8 张图片。");
        Row previous = id == null ? null : find(id, false, true);
        if (previous != null) checkVersion(input.version(), previous.version(), "通告");
        String target = previous == null ? UUID.randomUUID().toString() : previous.id();
        String sample = previous != null && input.keepSample() ? previous.sample() : null;
        require(!input.published() || sample != null || !images.isEmpty(), "发布通告前请添加图片。");
        Instant now = Instant.now();
        Instant published = input.published()
                ? previous != null && previous.publishedAt() != null ? previous.publishedAt() : now
                : null;
        if (previous == null) {
            jdbc.update("""
                    INSERT INTO nf_notice (id, title, body, author_id, updated_at, published_at)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """, target, title, body, actor.id(), timestamp(now), timestamp(published));
        } else {
            jdbc.update("""
                    UPDATE nf_notice SET title = ?, body = ?, sample = ?, updated_at = ?, published_at = ?, version = version + 1
                    WHERE id = ?
                    """, title, body, sample, timestamp(now), timestamp(published), target);
        }
        replaceImages(target, actor.id(), images);
        return view(find(target, false, false));
    }

    @Transactional
    public void delete(String id, int version) {
        manager();
        checkVersion(version, find(id, false, true).version(), "通告");
        jdbc.update("DELETE FROM nf_notice WHERE id = ?", id);
    }

    @Transactional
    public Photo upload(MultipartFile file) throws IOException {
        Account actor = manager();
        require(!file.isEmpty(), "请选择图片。");
        if (file.getSize() > Attachments.MAX_SIZE) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "单张图片不能超过 10 MB。");
        }
        byte[] bytes = file.getBytes();
        String type = Attachments.imageType(bytes);
        String name = Attachments.displayName(file.getOriginalFilename());
        String id = UUID.randomUUID().toString();
        Instant now = Instant.now();
        jdbc.update("DELETE FROM nf_notice_image WHERE notice_id IS NULL AND uploaded_at < ?",
                timestamp(now.minus(1, ChronoUnit.DAYS)));
        jdbc.update("""
                INSERT INTO nf_notice_image (id, owner_id, name, media_type, image_data, uploaded_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """, id, actor.id(), name, type, bytes, timestamp(now));
        return photo(id, name);
    }

    public Image image(String id) {
        Account actor = access.current();
        return jdbc.query("""
                SELECT i.name, i.media_type, i.image_data FROM nf_notice_image i
                LEFT JOIN nf_notice n ON i.notice_id = n.id
                WHERE i.id = ? AND (n.published_at IS NOT NULL OR
                    (? = TRUE AND (i.notice_id IS NOT NULL OR i.owner_id = ?)))
                """, (rs, index) -> new Image(rs.getString("name"), rs.getString("media_type"), rs.getBytes("image_data")),
                id, actor.permits("manage"), actor.id()).stream().findFirst()
                .orElseThrow(() -> ApiException.notFound("图片不存在。"));
    }

    private Account manager() {
        Account actor = access.current();
        authorize(actor.permits("manage"), "仅消防安全管理人可以管理通告。");
        return actor;
    }

    private void replaceImages(String noticeId, String actorId, List<String> ids) {
        for (String id : ids.stream().sorted().toList()) {
            List<String> eligible = jdbc.queryForList("""
                    SELECT id FROM nf_notice_image WHERE id = ?
                    AND (notice_id = ? OR (notice_id IS NULL AND owner_id = ?)) FOR UPDATE
                    """, String.class, id, noticeId, actorId);
            require(!eligible.isEmpty(), "图片已过期或属于其他通告，请重新添加。");
        }
        List<String> removed = jdbc.queryForList("SELECT id FROM nf_notice_image WHERE notice_id = ?",
                String.class, noticeId).stream().filter(id -> !ids.contains(id)).toList();
        for (String id : removed) jdbc.update("DELETE FROM nf_notice_image WHERE id = ?", id);
        for (int i = 0; i < ids.size(); i++) {
            jdbc.update("UPDATE nf_notice_image SET notice_id = ?, position = ? WHERE id = ?", noticeId, i, ids.get(i));
        }
    }

    private Row find(String id, boolean publishedOnly, boolean lock) {
        String where = " WHERE id = ?" + (publishedOnly ? " AND published_at IS NOT NULL" : "");
        return jdbc.query(FIELDS + where + (lock ? " FOR UPDATE" : ""), this::row, id).stream().findFirst()
                .orElseThrow(() -> ApiException.notFound("通告不存在。"));
    }

    private Row row(ResultSet rs, int index) throws SQLException {
        return new Row(rs.getString("id"), rs.getString("title"), rs.getString("body"), rs.getString("sample"),
                rs.getString("action_path"), rs.getString("action_label"), rs.getString("author_id"),
                instant(rs, "updated_at"), instant(rs, "published_at"), rs.getInt("version"));
    }

    private Notice view(Row row) {
        List<Photo> photos = jdbc.query("SELECT id, name FROM nf_notice_image WHERE notice_id = ? ORDER BY position",
                (rs, index) -> photo(rs.getString("id"), rs.getString("name")), row.id());
        return new Notice(row.id(), row.title(), row.body(), row.sample(), row.path(), row.action(),
                row.author(), row.updatedAt(), row.publishedAt(), row.version(), photos);
    }

    private static Photo photo(String id, String name) {
        return new Photo(id, name, "/api/notices/images/" + id);
    }
}
