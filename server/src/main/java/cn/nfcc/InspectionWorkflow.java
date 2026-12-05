package cn.nfcc;

import static cn.nfcc.WorkflowRules.ANOMALY;
import static cn.nfcc.WorkflowRules.NOT_APPLICABLE;
import static cn.nfcc.WorkflowRules.URGENT;
import static cn.nfcc.WorkflowRules.authorize;
import static cn.nfcc.WorkflowRules.checkVersion;
import static cn.nfcc.WorkflowRules.instant;
import static cn.nfcc.WorkflowRules.photos;
import static cn.nfcc.WorkflowRules.present;
import static cn.nfcc.WorkflowRules.require;
import static cn.nfcc.WorkflowRules.text;
import static cn.nfcc.WorkflowRules.timestamp;
import static cn.nfcc.WorkflowRules.value;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import cn.nfcc.Access.Account;
import cn.nfcc.WorkflowModels.Checklist;
import cn.nfcc.WorkflowModels.ChecklistAnswer;
import cn.nfcc.WorkflowModels.PublishTask;
import cn.nfcc.WorkflowModels.Task;
import cn.nfcc.WorkflowModels.TaskItem;

@Service
class InspectionWorkflow {
    private final JdbcTemplate db;
    private final Access access;
    private final Attachments attachments;
    private final WorkflowIds ids;
    private final ConfigurationStore configuration;

    InspectionWorkflow(JdbcTemplate db, Access access, Attachments attachments, WorkflowIds ids,
                       ConfigurationStore configuration) {
        this.db = db;
        this.access = access;
        this.attachments = attachments;
        this.ids = ids;
        this.configuration = configuration;
    }

    @Transactional(readOnly = true)
    public List<Task> list(String place, String state) {
        Account actor = access.current();
        require(!present(state) || List.of("待检查", "已完成").contains(state), "检查任务状态无效。");
        return db.query("SELECT * FROM nf_task ORDER BY created_at DESC, id DESC", this::task)
            .stream()
            .filter(row -> canRead(actor, row.site(), row.inspector()))
            .filter(row -> !present(place) || row.site().equals(place))
            .filter(row -> !present(state) || (row.submitted() == null ? "待检查" : "已完成").equals(state))
            .map(row -> view(row, false))
            .toList();
    }

    @Transactional(readOnly = true)
    public Task get(String id) {
        Account actor = access.current();
        TaskRow row = find(id, false);
        authorize(canRead(actor, row.site(), row.inspector()), "当前账号无权访问此检查任务。");
        return view(row, true);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Task publish(PublishTask command) {
        configuration.lockConfiguration();
        Account actor = access.current();
        String site = text(command.place(), 64, "场所", true);
        String templateId = text(command.template(), 64, "检查模板", true);
        authorize(actor.may("publish", site), "当前账号没有该场所的发布权限。");
        Account inspector = access.find(command.inspector());
        require(inspector != null && "inspector".equals(inspector.role()) && inspector.hasSite(site),
            "请选择该场所授权的检查员。");

        List<String> templates = db.query(
            "SELECT name FROM nf_template WHERE id=? AND site_id=? FOR UPDATE",
            (result, index) -> result.getString("name"), templateId, site);
        require(!templates.isEmpty(), "请选择该场所的检查模板。");
        List<TemplateItem> items = db.query("""
            SELECT m.point_id, p.name, m.label, m.photo_required
            FROM nf_template_item m JOIN nf_point p ON p.id=m.point_id
            WHERE m.template_id=? AND p.site_id=? AND p.active=TRUE ORDER BY m.position
            """, (result, index) -> new TemplateItem(result.getString("point_id"), result.getString("name"),
            result.getString("label"), result.getBoolean("photo_required")), templateId, site);
        require(!items.isEmpty(), "检查模板至少需要一个有效检查项。");

        String id = ids.next("JC");
        Instant now = Instant.now();
        db.update("INSERT INTO nf_task(id,site_id,template_name,inspector_id,created_at) VALUES (?,?,?,?,?)",
            id, site, templates.get(0), inspector.id(), timestamp(now));
        for (int index = 0; index < items.size(); index++) {
            TemplateItem item = items.get(index);
            int position = index + 1;
            db.update("""
                INSERT INTO nf_task_item(id,task_id,position,point_id,point_name,label,photo_required)
                VALUES (?,?,?,?,?,?,?)
                """, itemId(id, Integer.toString(position)), id, position, item.point(), item.pointName(),
                item.label(), item.photo());
        }
        return view(find(id, false), true);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Task save(String id, Checklist command) {
        Account actor = access.current();
        TaskRow row = find(id, true);
        authorize(actor.hasSite(row.site()) && actor.id().equals(row.inspector()), "当前账号无权填写此检查任务。");
        if (row.submitted() != null) {
            throw ApiException.conflict("检查任务已归档。");
        }
        checkVersion(command.version(), row.version(), "检查任务");
        String intent = value(command.intent());
        boolean submit = "submit".equals(intent);
        boolean report = intent.startsWith("report:");
        require(intent.isEmpty() || "draft".equals(intent) || submit || report, "检查任务操作无效。");

        Map<String, ItemRow> existing = new LinkedHashMap<>();
        items(id).forEach(item -> existing.put(item.displayId(), item));
        if (command.items() != null) {
            require(command.items().size() <= existing.size(), "检查项数量无效。");
            for (ChecklistAnswer answer : command.items()) {
                ItemRow item = answer == null ? null : existing.remove(answer.id());
                require(item != null, "包含不存在或重复的检查项。");
                updateAnswer(item, answer);
            }
        }

        if (submit) {
            items(id).forEach(this::validateComplete);
        } else if (report) {
            ItemRow item = item(id, intent.substring("report:".length()));
            require(ANOMALY.equals(item.result()), "请选择异常后再上报。");
        }

        int updated = db.update("UPDATE nf_task SET submitted_at=?,version=version+1 WHERE id=? AND version=?",
            submit ? timestamp(Instant.now()) : null, id, command.version());
        checkVersion(1, updated, "检查任务");
        return view(find(id, false), true);
    }

    private void updateAnswer(ItemRow item, ChecklistAnswer answer) {
        String result = item.issueId() == null ? value(answer.result()) : ANOMALY;
        require(List.of("", "正常", ANOMALY, NOT_APPLICABLE).contains(result), "检查结论无效。");
        String reason = NOT_APPLICABLE.equals(result) ? text(answer.reason(), 500, "不适用原因", false) : "";
        List<String> photoIds = photos(answer.photoIds());
        if (NOT_APPLICABLE.equals(result) || !photoIds.isEmpty()) {
            attachments.archiveTaskItem(item.id());
        }
        if (!NOT_APPLICABLE.equals(result) && !photoIds.isEmpty()) {
            attachments.claim(photoIds, item.id(), null);
        }
        db.update("UPDATE nf_task_item SET result=?,reason=? WHERE id=?", result, reason, item.id());
    }

    private void validateComplete(ItemRow item) {
        require(present(item.result()), "请先填写「" + item.label() + "」的检查结论。");
        require(!NOT_APPLICABLE.equals(item.result()) || present(item.reason()),
            "请填写「" + item.label() + "」的不适用原因。");
        require(!ANOMALY.equals(item.result()) || item.issueId() != null,
            "请先上报「" + item.label() + "」的异常。");
        if (!item.photo() || NOT_APPLICABLE.equals(item.result()) || URGENT.equals(item.issuePriority())) {
            return;
        }
        Integer count = db.queryForObject("""
            SELECT COUNT(*) FROM nf_attachment a LEFT JOIN nf_issue_event e ON e.id=a.issue_event_id
            WHERE a.task_item_id=? OR (e.issue_id=? AND e.action_name LIKE '上报%')
            """, Integer.class, item.id(), item.issueId());
        require(count != null && count > 0, "请为「" + item.label() + "」提供检查照片。");
    }

    private Task view(TaskRow row, boolean withPhotos) {
        List<TaskItem> items = items(row.id()).stream()
            .map(item -> new TaskItem(item.displayId(), item.point(), item.pointName(), item.label(),
                item.photo(), item.result(), item.reason(),
                withPhotos ? attachments.forTaskItem(item.id()) : List.of(), item.issueId()))
            .toList();
        return new Task(row.id(), row.site(), row.template(), row.inspector(), row.created(), row.submitted(), items, row.version());
    }

    TaskRow find(String id, boolean lock) {
        String sql = "SELECT * FROM nf_task WHERE id=?" + (lock ? " FOR UPDATE" : "");
        return db.query(sql, this::task, id).stream().findFirst()
            .orElseThrow(() -> ApiException.notFound("检查任务不存在。"));
    }

    List<TaskRow> pending(String inspector) {
        return db.query("""
            SELECT * FROM nf_task WHERE inspector_id=? AND submitted_at IS NULL ORDER BY created_at DESC,id DESC
            """, this::task, inspector);
    }

    static boolean canRead(Account actor, String site, String inspector) {
        return actor.hasSite(site) && (actor.id().equals(inspector) || actor.permits("publish"));
    }

    ItemRow item(String taskId, String position) {
        return db.query("""
            SELECT i.*,g.id AS issue_id,g.priority AS issue_priority
            FROM nf_task_item i LEFT JOIN nf_issue g ON g.source_item_id=i.id WHERE i.task_id=? AND i.id=?
            """, this::item, taskId, itemId(taskId, position)).stream().findFirst()
            .orElseThrow(() -> ApiException.notFound("检查项不存在。"));
    }

    private List<ItemRow> items(String taskId) {
        return db.query("""
            SELECT i.*,g.id AS issue_id,g.priority AS issue_priority
            FROM nf_task_item i LEFT JOIN nf_issue g ON g.source_item_id=i.id WHERE i.task_id=? ORDER BY i.position
            """, this::item, taskId);
    }

    private TaskRow task(ResultSet result, int index) throws SQLException {
        return new TaskRow(result.getString("id"), result.getString("site_id"), result.getString("template_name"),
            result.getString("inspector_id"), instant(result, "created_at"), instant(result, "submitted_at"),
            result.getInt("version"));
    }

    private ItemRow item(ResultSet result, int index) throws SQLException {
        return new ItemRow(result.getString("id"), Integer.toString(result.getInt("position")),
            result.getString("point_id"), result.getString("point_name"), result.getString("label"),
            result.getBoolean("photo_required"), result.getString("result"), result.getString("reason"),
            result.getString("issue_id"), result.getString("issue_priority"));
    }

    private static String itemId(String task, String position) {
        return task + "-" + position;
    }

    record TaskRow(String id, String site, String template, String inspector, Instant created, Instant submitted, int version) {
    }

    record ItemRow(String id, String displayId, String point, String pointName, String label, boolean photo,
                   String result, String reason, String issueId, String issuePriority) {
    }

    private record TemplateItem(String point, String pointName, String label, boolean photo) {
    }
}
