package cn.nfcc;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import cn.nfcc.Access.Account;
import cn.nfcc.ConfigurationController.AccountInput;
import cn.nfcc.ConfigurationController.Configuration;
import cn.nfcc.ConfigurationController.Place;
import cn.nfcc.ConfigurationController.Point;
import cn.nfcc.ConfigurationController.Template;
import cn.nfcc.ConfigurationController.TemplateItem;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ConfigurationStore {
    private final JdbcTemplate jdbc;
    private final Access access;
    private final ObjectMapper json;
    private final boolean demoEnabled;

    public ConfigurationStore(JdbcTemplate jdbc, Access access, ObjectMapper json,
                              @Value("${nfcc.demo-enabled}") boolean demoEnabled) {
        this.jdbc = jdbc;
        this.access = access;
        this.json = json;
        this.demoEnabled = demoEnabled;
    }

    @Transactional(readOnly = true)
    public Configuration snapshot() {
        Account actor = access.current();
        List<Place> places = places().stream().filter(place -> actor.hasSite(place.id())).toList();
        Set<String> scope = new HashSet<>(places.stream().map(Place::id).toList());
        List<Account> users = access.accounts().stream()
                .filter(user -> actor.sites().contains("*") || user.sites().contains("*")
                        || user.sites().stream().anyMatch(scope::contains))
                .map(user -> scopedAccount(user, actor))
                .toList();
        List<Template> templates = jdbc.queryForList("SELECT id FROM nf_template ORDER BY id", String.class)
                .stream().map(this::template).filter(template -> scope.contains(template.place())).toList();
        return new Configuration(users, places, templates);
    }

    @Transactional
    public Object save(String type, String id, JsonNode body) {
        need(access.current().permits("manage"), "当前账号没有基础配置权限。", true);
        lockConfiguration();
        Account actor = access.current();
        need(actor.permits("manage"), "当前账号没有基础配置权限。", true);
        need(body.isObject(), "请提供有效的配置数据。");
        return switch (type) {
            case "places" -> savePlace(actor, id, body);
            case "templates" -> saveTemplate(actor, id, body);
            case "accounts" -> saveAccount(actor, id, body);
            default -> throw ApiException.notFound("配置类别不存在。");
        };
    }

    private Place savePlace(Account actor, String id, JsonNode body) {
        Place existing = id == null ? null : place(id);
        if (id != null && existing == null) {
            throw ApiException.notFound("场所不存在。");
        }
        need(existing == null ? actor.sites().contains("*") : actor.hasSite(id),
                "当前账号没有该场所的管理权限。", true);
        checkSnapshot(existing, body);

        Place input = read(body, Place.class);
        String placeId = existing == null ? nextId("P") : existing.id();
        String name = text(input.name(), 100, "请填写有效的场所名称。");
        need(can(input.manager(), "assign", placeId) && can(input.reviewer(), "review", placeId),
                "请选择该场所授权的消防管理岗和复验人。");
        need(!Objects.equals(input.primary(), input.backup())
                        && validContact(input.primary(), placeId) && validContact(input.backup(), placeId),
                "请选择两位不同且已填写联系电话的授权接报人。");
        need(input.points() != null && !input.points().isEmpty() && input.points().size() <= 100,
                "请配置 1 至 100 个检查点。");
        List<Point> points = preparePoints(input.points(), existing);
        Set<String> pointIds = Set.copyOf(points.stream().map(Point::id).toList());
        List<String> referenced = jdbc.queryForList("""
                SELECT ti.point_id FROM nf_template_item ti JOIN nf_template t ON t.id = ti.template_id
                WHERE t.site_id = ?
                """, String.class, placeId);
        need(pointIds.containsAll(referenced), "有点位已被模板引用，请先调整对应的检查模板。");

        if (existing == null) {
            jdbc.update("""
                    INSERT INTO nf_site (id, name, manager_id, reviewer_id, primary_id, backup_id)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """, placeId, name, input.manager(), input.reviewer(), input.primary(), input.backup());
        } else {
            jdbc.update("""
                    UPDATE nf_site SET name = ?, manager_id = ?, reviewer_id = ?, primary_id = ?, backup_id = ?
                    WHERE id = ?
                    """, name, input.manager(), input.reviewer(), input.primary(), input.backup(), placeId);
        }
        jdbc.update("UPDATE nf_point SET active = FALSE WHERE site_id = ? AND active = TRUE", placeId);
        Set<String> previousIds = existing == null ? Set.of()
                : Set.copyOf(existing.points().stream().map(Point::id).toList());
        for (int index = 0; index < points.size(); index++) {
            Point point = points.get(index);
            if (previousIds.contains(point.id())) {
                jdbc.update("UPDATE nf_point SET name = ?, active = TRUE, position = ? WHERE id = ?",
                        point.name(), index + 1, point.id());
            } else {
                jdbc.update("INSERT INTO nf_point (id, site_id, name, position) VALUES (?, ?, ?, ?)",
                        point.id(), placeId, point.name(), index + 1);
            }
        }
        return place(placeId);
    }

    private List<Point> preparePoints(List<Point> input, Place existing) {
        Set<String> previous = existing == null ? Set.of()
                : Set.copyOf(existing.points().stream().map(Point::id).toList());
        Set<String> names = new HashSet<>();
        Set<String> ids = new HashSet<>();
        return input.stream().map(point -> {
            need(point != null, "请填写点位。");
            String name = text(point.name(), 100, "请填写有效的点位名称。");
            need(names.add(name), "检查点名称不能重复。");
            String id = point.id();
            if (id == null || id.isBlank()) {
                id = nextId("D");
            } else {
                need(previous.contains(id), "检查点不属于当前场所。");
            }
            need(ids.add(id), "检查点编号不能重复。");
            return new Point(id, name);
        }).toList();
    }

    private Template saveTemplate(Account actor, String id, JsonNode body) {
        Template existing = id == null ? null : template(id);
        if (id != null && existing == null) {
            throw ApiException.notFound("检查模板不存在。");
        }
        Template input = read(body, Template.class);
        need(actor.hasSite(input.place()) && (existing == null || existing.place().equals(input.place())),
                "请选择有权限维护的场所。", true);
        checkSnapshot(existing, body);
        Place place = place(input.place());
        need(place != null, "请选择有效的场所。");
        String name = text(input.name(), 100, "请填写有效的模板名称。");
        need(input.items() != null && !input.items().isEmpty() && input.items().size() <= 100,
                "请配置 1 至 100 个检查项。");
        Set<String> points = Set.copyOf(place.points().stream().map(Point::id).toList());
        List<TemplateItem> items = input.items().stream().map(item -> {
            need(item != null && item.point() != null && points.contains(item.point()),
                    "请选择该场所的有效点位。");
            return new TemplateItem(item.point(), text(item.label(), 200, "请填写有效的检查内容。"),
                    item.photo());
        }).toList();

        String templateId = existing == null ? nextId("M") : existing.id();
        if (existing == null) {
            jdbc.update("INSERT INTO nf_template (id, site_id, name) VALUES (?, ?, ?)", templateId, place.id(), name);
        } else {
            jdbc.update("UPDATE nf_template SET name = ? WHERE id = ?", name, templateId);
            jdbc.update("DELETE FROM nf_template_item WHERE template_id = ?", templateId);
        }
        for (int index = 0; index < items.size(); index++) {
            TemplateItem item = items.get(index);
            jdbc.update("""
                    INSERT INTO nf_template_item (template_id, point_id, label, photo_required, position)
                    VALUES (?, ?, ?, ?, ?)
                    """, templateId, item.point(), item.label(), item.photo(), index + 1);
        }
        return template(templateId);
    }

    private Account saveAccount(Account actor, String id, JsonNode body) {
        need(actor.sites().contains("*"), "账号配置需要具备全部场所管理权限。", true);
        Account existing = id == null ? null : access.find(id);
        if (id != null && existing == null) {
            throw ApiException.notFound("账号不存在。");
        }
        checkSnapshot(existing, body);
        AccountInput input = read(body, AccountInput.class);
        String name = text(input.name(), 100, "请填写有效的账号姓名。");
        need(Access.validRole(input.role()) && !"pending".equals(input.role()), "请选择有效角色。");
        String phone = input.phone() == null ? "" : input.phone().strip();
        need(phone.isEmpty() || phone.matches("[0-9+() -]{5,30}"), "请填写有效的联系电话。");
        List<String> scopes = accountScopes(input.sites());
        String password = input.password();
        boolean passwordChanged = password != null && !password.isEmpty();
        if (passwordChanged || (existing == null && !demoEnabled)) {
            need(Passwords.valid(password), "请输入 8 至 128 个字符的密码。");
        }

        String accountId = existing == null ? nextId("U") : existing.id();
        Account updated = new Account(accountId, name, input.role(), phone, scopes);
        if (existing == null) {
            String initialPassword = passwordChanged ? password : Passwords.newToken();
            jdbc.update("""
                    INSERT INTO nf_user (id, name, role, phone, password_hash, demo_access)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """, accountId, name, updated.role(), phone, Passwords.hash(initialPassword),
                    demoEnabled && !passwordChanged);
        } else {
            validateAccountChange(actor, updated);
            jdbc.update("UPDATE nf_user SET name = ?, role = ?, phone = ? WHERE id = ?",
                    name, updated.role(), phone, accountId);
            if (passwordChanged) {
                jdbc.update("UPDATE nf_user SET password_hash = ?, demo_access = FALSE WHERE id = ?",
                        Passwords.hash(password), accountId);
                jdbc.update("DELETE FROM nf_session WHERE user_id = ?", accountId);
            }
            jdbc.update("DELETE FROM nf_user_site WHERE user_id = ?", accountId);
        }
        for (String siteId : scopes) {
            jdbc.update("INSERT INTO nf_user_site (user_id, site_id) VALUES (?, ?)", accountId, siteId);
        }
        return access.find(accountId);
    }

    private void validateAccountChange(Account actor, Account updated) {
        String id = updated.id();
        need(!actor.id().equals(id) || ("admin".equals(updated.role()) && updated.sites().contains("*")),
                "请保留当前管理员账号的角色和全部场所权限。");
        for (Place place : places()) {
            need(!place.manager().equals(id) || updated.may("assign", place.id()),
                    "该账号是场所管理岗，请先更改场所设置。");
            need(!place.reviewer().equals(id) || updated.may("review", place.id()),
                    "该账号是默认复验人，请先更改场所设置。");
            need(!List.of(place.primary(), place.backup()).contains(id)
                            || (updated.may("receive", place.id()) && !updated.phone().isBlank()),
                    "该账号是接报联系人，请保留接报权限及联系电话或先调整场所设置。");
        }
        List<String> inspectionSites = jdbc.queryForList("""
                SELECT DISTINCT site_id FROM nf_task WHERE inspector_id = ? AND submitted_at IS NULL
                """, String.class, id);
        need(inspectionSites.isEmpty() || ("inspector".equals(updated.role())
                        && inspectionSites.stream().allMatch(updated::hasSite)), "该账号仍有待检查任务。");
        need(allAuthorized(updated, "repair", """
                SELECT DISTINCT site_id FROM nf_issue WHERE assignee_id = ? AND status <> '已销项'
                """), "该账号仍有待处理的整改任务。");
        need(allAuthorized(updated, "review", """
                SELECT DISTINCT site_id FROM nf_issue WHERE reviewer_id = ? AND status IN ('待整改', '待复验')
                """), "该账号仍有待复验任务。");
        need(allAuthorized(updated, "receive", """
                SELECT DISTINCT i.site_id FROM nf_issue i JOIN nf_issue_contact c ON c.issue_id = i.id
                WHERE c.contact_id = ? AND i.priority = '紧急' AND i.receipt_event_id IS NULL
                """), "该账号仍有待确认的接报任务。");
    }

    private boolean allAuthorized(Account account, String permission, String sql) {
        return jdbc.queryForList(sql, String.class, account.id()).stream()
                .allMatch(siteId -> account.may(permission, siteId));
    }

    private List<String> accountScopes(List<String> input) {
        need(input != null && !input.isEmpty(), "请选择至少一个授权场所。");
        if (input.contains("*")) {
            return List.of("*");
        }
        Set<String> available = Set.copyOf(jdbc.queryForList("SELECT id FROM nf_site", String.class));
        need(input.stream().allMatch(site -> site != null && available.contains(site)), "请选择有效的授权场所。");
        return List.copyOf(new LinkedHashSet<>(input));
    }

    private void checkSnapshot(Object current, JsonNode body) {
        JsonNode expected = body.get("snapshot");
        if (current == null || expected == null || expected.isNull() || (expected.isTextual() && expected.asText().isBlank())) {
            return;
        }
        if (expected.isTextual()) {
            try {
                expected = json.readTree(expected.asText());
            } catch (JsonProcessingException error) {
                throw ApiException.badRequest("原配置快照格式无效。");
            }
        }
        if (!json.valueToTree(current).equals(expected)) {
            throw ApiException.conflict("配置已由其他用户修改，请刷新后重试。");
        }
    }

    private <T> T read(JsonNode body, Class<T> type) {
        try {
            return json.readerFor(type).without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(body);
        } catch (java.io.IOException error) {
            throw ApiException.badRequest("请检查配置字段。");
        }
    }

    private boolean can(String id, String permission, String placeId) {
        Account user = access.find(id);
        return user != null && user.may(permission, placeId);
    }

    private boolean validContact(String id, String placeId) {
        Account user = access.find(id);
        return user != null && user.may("receive", placeId) && !user.phone().isBlank();
    }

    private List<Place> places() {
        return jdbc.queryForList("SELECT id FROM nf_site ORDER BY id", String.class).stream().map(this::place).toList();
    }

    private Place place(String id) {
        if (id == null || id.length() > 40) {
            return null;
        }
        return jdbc.query("""
                SELECT id, name, manager_id, reviewer_id, primary_id, backup_id FROM nf_site WHERE id = ?
                """, (rs, row) -> new Place(rs.getString("id"), rs.getString("name"), rs.getString("manager_id"),
                rs.getString("reviewer_id"), rs.getString("primary_id"), rs.getString("backup_id"),
                jdbc.query("""
                        SELECT id, name FROM nf_point WHERE site_id = ? AND active = TRUE ORDER BY position, id
                        """, (point, i) -> new Point(point.getString("id"), point.getString("name")),
                        rs.getString("id"))), id).stream().findFirst().orElse(null);
    }

    private Template template(String id) {
        return jdbc.query("""
                SELECT id, name, site_id FROM nf_template WHERE id = ?
                """, (rs, row) -> new Template(rs.getString("id"), rs.getString("name"), rs.getString("site_id"),
                jdbc.query("""
                        SELECT point_id, label, photo_required FROM nf_template_item
                        WHERE template_id = ? ORDER BY position
                        """, (item, i) -> new TemplateItem(item.getString("point_id"), item.getString("label"),
                        item.getBoolean("photo_required")), rs.getString("id"))), id).stream().findFirst().orElse(null);
    }

    private static Account scopedAccount(Account user, Account actor) {
        if (actor.sites().contains("*") || user.sites().contains("*")) {
            return user;
        }
        return new Account(user.id(), user.name(), user.role(), user.phone(),
                user.sites().stream().filter(actor::hasSite).toList());
    }

    void lockConfiguration() {
        jdbc.queryForObject("SELECT next_value FROM nf_config_counter WHERE key_name = 'global' FOR UPDATE",
                Long.class);
    }

    String nextId(String prefix) {
        long value = Objects.requireNonNull(jdbc.queryForObject(
                "SELECT next_value FROM nf_config_counter WHERE key_name = 'global'", Long.class));
        jdbc.update("UPDATE nf_config_counter SET next_value = ? WHERE key_name = 'global'", value + 1);
        return prefix + "-" + String.format(Locale.ROOT, "%02d", value);
    }

    private static String text(String value, int maxLength, String message) {
        need(value != null && !value.isBlank() && value.strip().length() <= maxLength, message);
        return value.strip();
    }

    private static void need(boolean condition, String message) {
        need(condition, message, false);
    }

    private static void need(boolean condition, String message, boolean forbidden) {
        if (!condition) {
            throw forbidden ? ApiException.forbidden(message) : ApiException.badRequest(message);
        }
    }
}
