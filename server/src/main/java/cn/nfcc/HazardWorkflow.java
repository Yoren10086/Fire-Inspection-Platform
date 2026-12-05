package cn.nfcc;

import static cn.nfcc.WorkflowRules.ANOMALY;
import static cn.nfcc.WorkflowRules.CLOSED;
import static cn.nfcc.WorkflowRules.NORMAL;
import static cn.nfcc.WorkflowRules.REPAIR;
import static cn.nfcc.WorkflowRules.REPORTED;
import static cn.nfcc.WorkflowRules.REVIEW;
import static cn.nfcc.WorkflowRules.SIGN;
import static cn.nfcc.WorkflowRules.STATES;
import static cn.nfcc.WorkflowRules.URGENT;
import static cn.nfcc.WorkflowRules.authorize;
import static cn.nfcc.WorkflowRules.checkVersion;
import static cn.nfcc.WorkflowRules.deadline;
import static cn.nfcc.WorkflowRules.formatDeadline;
import static cn.nfcc.WorkflowRules.instant;
import static cn.nfcc.WorkflowRules.late;
import static cn.nfcc.WorkflowRules.photos;
import static cn.nfcc.WorkflowRules.present;
import static cn.nfcc.WorkflowRules.require;
import static cn.nfcc.WorkflowRules.text;
import static cn.nfcc.WorkflowRules.timestamp;
import static cn.nfcc.WorkflowRules.value;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import cn.nfcc.Access.Account;
import cn.nfcc.InspectionWorkflow.ItemRow;
import cn.nfcc.InspectionWorkflow.TaskRow;
import cn.nfcc.WorkflowModels.Actions;
import cn.nfcc.WorkflowModels.Contact;
import cn.nfcc.WorkflowModels.Event;
import cn.nfcc.WorkflowModels.Issue;
import cn.nfcc.WorkflowModels.IssueAction;
import cn.nfcc.WorkflowModels.Onsite;
import cn.nfcc.WorkflowModels.ReportIssue;
import cn.nfcc.WorkflowModels.Source;
import cn.nfcc.WorkflowModels.Todo;

@Service
class HazardWorkflow {
    private static final String ISSUE_QUERY = """
        SELECT g.*,s.name AS site_name,s.reviewer_id AS default_reviewer,
            manager.name AS manager_name,reviewer.name AS reviewer_name,
            assignee.name AS assignee_name,signer.name AS signer_name,
            i.task_id,i.position,i.label AS source_label,t.inspector_id AS source_inspector
        FROM nf_issue g JOIN nf_site s ON s.id=g.site_id
        JOIN nf_user manager ON manager.id=s.manager_id
        LEFT JOIN nf_user reviewer ON reviewer.id=g.reviewer_id
        LEFT JOIN nf_user assignee ON assignee.id=g.assignee_id
        LEFT JOIN nf_user signer ON signer.id=g.signed_by
        LEFT JOIN nf_task_item i ON i.id=g.source_item_id
        LEFT JOIN nf_task t ON t.id=i.task_id
        """;
    private static final String NEWEST = " ORDER BY g.found_at DESC,g.id DESC";

    private final JdbcTemplate db;
    private final Access access;
    private final Attachments attachments;
    private final WorkflowIds ids;
    private final InspectionWorkflow inspection;
    private final ConfigurationStore configuration;

    HazardWorkflow(JdbcTemplate db, Access access, Attachments attachments, WorkflowIds ids,
                   InspectionWorkflow inspection, ConfigurationStore configuration) {
        this.db = db;
        this.access = access;
        this.attachments = attachments;
        this.ids = ids;
        this.inspection = inspection;
        this.configuration = configuration;
    }

    @Transactional(readOnly = true)
    public List<Issue> list(String place, String state, boolean open, boolean lateOnly, String keyword) {
        Account actor = access.current();
        require(!present(state) || "open".equals(state) || STATES.contains(state), "工单状态无效。");
        Instant now = Instant.now();
        String search = text(keyword, 100, "搜索工单", false).toLowerCase(Locale.ROOT);
        return db.query(ISSUE_QUERY + NEWEST, this::issue).stream()
            .filter(row -> actor.hasSite(row.site()))
            .filter(row -> !present(place) || place.equals(row.site()))
            .filter(row -> !present(state) || "open".equals(state) || state.equals(row.status()))
            .filter(row -> !(open || "open".equals(state)) || !CLOSED.equals(row.status()))
            .filter(row -> !lateOnly || late(row.status(), row.due(), now))
            .filter(row -> search.isEmpty() || searchable(row).contains(search))
            .map(row -> view(row, actor, false, now))
            .toList();
    }

    @Transactional(readOnly = true)
    public Issue get(String id) {
        Account actor = access.current();
        IssueRow row = find(id);
        authorize(actor.hasSite(row.site()), "当前账号无权访问此工单。");
        return view(row, actor, true, Instant.now());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Issue report(ReportIssue command) {
        configuration.lockConfiguration();
        Account actor = access.current();
        authorize(actor.permits("report"), "当前账号没有上报权限。");
        String request = text(command.request(), 100, "请求编号", true);
        String taskId = text(command.task(), 64, "检查任务编号", false);
        String itemPosition = text(command.item(), 12, "检查项编号", false);
        require(present(taskId) == present(itemPosition), "请同时提供检查任务和检查项。");

        TaskRow task = present(taskId) ? inspection.find(taskId, true) : null;
        String site = task == null ? text(command.place(), 64, "场所", true) : task.site();
        authorize(actor.may("report", site), "当前账号没有该场所的上报权限。");

        ItemRow item = null;
        if (task != null) {
            authorize(actor.id().equals(task.inspector()), "仅该检查任务的检查员可上报检查异常。");
            item = inspection.item(task.id(), itemPosition);
            if (item.issueId() != null) {
                return view(find(item.issueId()), actor, true, Instant.now());
            }
            require(task.submitted() == null && ANOMALY.equals(item.result()), "检查任务或异常项不可上报。");
        }

        String priority = value(command.priority());
        require(NORMAL.equals(priority) || URGENT.equals(priority), "请选择有效的优先级。");
        boolean urgent = URGENT.equals(priority);
        String description = text(command.description(), 1200, "问题描述", true);
        String title = text(command.title(), 100, "隐患名称", !urgent);
        if (title.isEmpty()) {
            String snippet = description.replaceAll("\\s+", " ");
            title = snippet.substring(0, snippet.offsetByCodePoints(0, Math.min(45, snippet.codePointCount(0, snippet.length()))));
        }

        String sourceItem = item == null ? null : item.id();
        String pointId = item == null ? text(command.point(), 64, "检查点位", true) : item.point();
        IssueRow previous = db.query(ISSUE_QUERY + " WHERE g.reporter_id=? AND g.request_id=?",
            this::issue, actor.id(), request).stream().findFirst().orElse(null);
        if (previous != null) {
            boolean sameReport = previous.site().equals(site) && Objects.equals(previous.sourceItem(), sourceItem)
                && previous.point().equals(pointId) && previous.priority().equals(priority)
                && previous.title().equals(title) && previous.description().equals(description)
                && command.onsite() == (previous.onsiteBy() != null)
                && (!command.onsite() || (previous.onsiteBy().equals(command.onsiteBy())
                    && previous.onsiteText().equals(value(command.onsiteText()))));
            if (!sameReport) {
                throw ApiException.conflict("请求编号已被不同内容使用，请刷新表单后重试。");
            }
            return view(previous, actor, true, Instant.now());
        }

        Point point = item == null ? activePoint(site, pointId) : new Point(item.point(), item.pointName());
        List<String> before = photos(command.beforeIds());
        boolean existingEvidence = item != null && !attachments.forTaskItem(item.id()).isEmpty();
        require(urgent || (item != null && !item.photo()) || existingEvidence || !before.isEmpty(), "请提供现场照片。");

        Account onsiteBy = command.onsite() ? access.find(command.onsiteBy()) : null;
        String onsiteText = command.onsite() ? text(command.onsiteText(), 1200, "当场处置措施", true) : null;
        List<String> onsitePhotos = command.onsite() ? photos(command.onsitePhotoIds()) : List.of();
        if (command.onsite()) {
            require(onsiteBy != null && (onsiteBy.may("report", site) || onsiteBy.may("repair", site)),
                "请选择该场所有权限的当场处置人。");
            require(!onsitePhotos.isEmpty(), "请附上当场改正证据。");
        }

        List<Contact> contacts = urgent ? siteContacts(site) : List.of();
        require(!urgent || contacts.size() == 2, "该场所需配置主联系人和备用联系人。");
        String id = ids.next("GD");
        String onsiteEvent = command.onsite() ? UUID.randomUUID().toString() : null;
        Instant now = Instant.now();
        String onsiteId = onsiteBy == null ? null : onsiteBy.id();
        db.update("""
            INSERT INTO nf_issue(id,site_id,point_id,point_name,source_item_id,reporter_id,request_id,title,
              description,priority,status,found_at,onsite_by,onsite_text,onsite_event_id,last_repairer_id)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """, id, site, point.id(), point.name(), sourceItem, actor.id(), request, title, description, priority,
            REPORTED, timestamp(now), onsiteId, onsiteText, onsiteEvent, onsiteId);

        String reportEvent = appendEvent(id, actor, "上报", description, before, now);
        if (existingEvidence) {
            attachments.associateTaskPhotosWithEvent(sourceItem, reportEvent);
        }
        if (onsiteBy != null) {
            writeEvent(onsiteEvent, id, actor, "记录当场改正",
                "处置人 " + onsiteBy.name() + "（" + onsiteBy.id() + "）\n" + onsiteText, onsitePhotos, now);
        }
        for (int index = 0; index < contacts.size(); index++) {
            Contact contact = contacts.get(index);
            db.update("""
                INSERT INTO nf_issue_contact(issue_id,contact_id,rank_number,label,name,phone) VALUES (?,?,?,?,?,?)
                """, id, contact.id(), index + 1, contact.label(), contact.name(), contact.phone());
        }
        return view(find(id), actor, true, now);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Issue change(String id, String action, IssueAction command) {
        if (List.of("assign", "review", "reassign").contains(action)) {
            configuration.lockConfiguration();
        }
        Account actor = access.current();
        IssueRow initial = find(id);
        authorize(actor.hasSite(initial.site()), "当前账号无权访问此工单。");
        db.queryForObject("SELECT id FROM nf_issue WHERE id=? FOR UPDATE", String.class, id);
        IssueRow row = find(id);
        checkVersion(command.version(), row.version(), "工单");
        Actions available = actions(row, actor, contacts(row));
        if ("review".equals(action) && REVIEW.equals(row.status()) && actor.id().equals(row.lastRepairer())) {
            throw ApiException.forbidden("整改人不能复验本人整改，请改派其他授权复验人。");
        }
        authorize(allows(available, action), "当前账号或工单状态不允许此操作。");

        Changes next = new Changes(row);
        Instant now = Instant.now();
        switch (action) {
            case "receive" -> next.receiptEvent = appendEvent(id, actor, "确认接报", "", List.of(), now);
            case "assign" -> assign(row, next, command, actor, now);
            case "repair" -> repair(row, next, command, actor, now);
            case "review" -> review(row, next, command, actor, now);
            case "reassign" -> {
                Account reviewer = authorizedReviewer(command.reviewer(), row, row.lastRepairer());
                require(!reviewer.id().equals(row.reviewer()), "请选择另一位授权复验人。");
                next.reviewer = reviewer.id();
                appendEvent(id, actor, "改派复验", reviewerText(reviewer), List.of(), now);
            }
            case "sign" -> sign(row, next, actor, now);
            case "supplement" -> {
                List<String> evidence = photos(command.photoIds());
                require(!evidence.isEmpty(), "请先选择补录照片。");
                appendEvent(id, actor, "补录现场照片", "", evidence, now);
            }
            default -> throw ApiException.notFound("工单操作不存在。");
        }

        int updated = db.update("""
            UPDATE nf_issue SET status=?,assignee_id=?,repair_due=?,reviewer_id=?,last_repairer_id=?,
                receipt_event_id=?,signed_by=?,version=version+1 WHERE id=? AND version=?
            """, next.status, next.assignee, timestamp(next.due), next.reviewer, next.lastRepairer,
            next.receiptEvent, next.signedBy, id, command.version());
        checkVersion(1, updated, "工单");
        return view(find(id), actor, true, now);
    }

    @Transactional(readOnly = true)
    public List<Todo> todos() {
        Account actor = access.current();
        Instant now = Instant.now();
        List<Todo> pendingReceipts = new ArrayList<>();
        List<Todo> work = new ArrayList<>();
        inspection.pending(actor.id()).stream().filter(task -> actor.hasSite(task.site())).forEach(task ->
            work.add(new Todo("检查", task.template(), task.id(), task.site(), "/tasks/" + task.id(), "待检查", false)));
        for (IssueRow row : db.query(ISSUE_QUERY + " WHERE g.status<>? OR (g.priority=? AND g.receipt_event_id IS NULL)" + NEWEST,
                this::issue, CLOSED, URGENT)) {
            if (!actor.hasSite(row.site())) {
                continue;
            }
            Actions available = actions(row, actor, URGENT.equals(row.priority()) && actor.permits("receive")
                ? contacts(row) : List.of());
            String kind = todoKind(available);
            String context = row.id() + " · " + row.pointName();
            String path = "/issues/" + row.id();
            if (kind != null) {
                work.add(new Todo(kind, row.title(), context, row.site(), path, row.status(), late(row.status(), row.due(), now)));
            }
            if (available.receive()) {
                pendingReceipts.add(new Todo("接报", row.title(), context, row.site(), path, "待确认接报", false));
            }
        }
        pendingReceipts.addAll(work);
        return List.copyOf(pendingReceipts);
    }

    private void assign(IssueRow row, Changes next, IssueAction command, Account actor, Instant now) {
        String excluded = row.onsiteBy() == null ? command.assignee() : row.onsiteBy();
        Account reviewer = authorizedReviewer(
            present(command.reviewer()) ? command.reviewer() : row.defaultReviewer(), row, excluded);
        next.reviewer = reviewer.id();
        if (row.onsiteBy() != null) {
            next.status = REVIEW;
            appendEvent(row.id(), actor, "受理当场改正", reviewerText(reviewer), List.of(), now);
            return;
        }
        String assignment = assignRepair(row, next, command);
        appendEvent(row.id(), actor, "派单", assignment + "。" + reviewerText(reviewer) + "。", List.of(), now);
    }

    private void repair(IssueRow row, Changes next, IssueAction command, Account actor, Instant now) {
        String result = text(command.text(), 1200, "整改措施及结果", true);
        String precaution = text(command.precaution(), 1000, "临时防范措施", URGENT.equals(row.priority()));
        List<String> evidence = photos(command.photoIds());
        require(!evidence.isEmpty(), "请附上整改证据。");
        next.status = REVIEW;
        next.lastRepairer = actor.id();
        String summary = precaution.isEmpty() ? result : result + "\n临时防范措施：" + precaution;
        appendEvent(row.id(), actor, "提交整改", summary, evidence, now);
    }

    private void review(IssueRow row, Changes next, IssueAction command, Account actor, Instant now) {
        String outcome = value(command.outcome());
        require(List.of("通过", "退回").contains(outcome), "请选择复验结论。");
        String conclusion = text(command.text(), 1200, "复验说明", true);
        List<String> evidence = photos(command.photoIds());
        if ("退回".equals(outcome)) {
            require(!command.combined(), "退回整改时不能签认销项。");
            if (row.assignee() == null || row.due() == null) {
                conclusion += "\n" + assignRepair(row, next, command);
            }
            next.status = REPAIR;
            appendEvent(row.id(), actor, "复验退回", conclusion, evidence, now);
            return;
        }
        next.status = SIGN;
        appendEvent(row.id(), actor, "复验通过", conclusion, evidence, now);
        if (command.combined()) {
            authorize(actor.may("sign", row.site()), "当前账号没有该场所的签认权限。");
            sign(row, next, actor, now);
        }
    }

    private void sign(IssueRow row, Changes next, Account actor, Instant now) {
        next.status = CLOSED;
        next.signedBy = actor.id();
        appendEvent(row.id(), actor, "签认销项", "确认本工单完成整改和复验。", List.of(), now);
    }

    private String assignRepair(IssueRow row, Changes next, IssueAction command) {
        Account assignee = access.find(command.assignee());
        require(assignee != null && assignee.may("repair", row.site()), "请选择场所授权的整改人。");
        Instant due = deadline(command.due());
        next.assignee = assignee.id();
        next.due = due;
        next.status = REPAIR;
        return "整改人 " + assignee.name() + "（" + assignee.id() + "），期限 " + formatDeadline(due);
    }

    private Account authorizedReviewer(String id, IssueRow row, String excluded) {
        Account reviewer = access.find(id);
        require(reviewer != null && reviewer.may("review", row.site()), "请选择场所授权的复验人。");
        require(!reviewer.id().equals(excluded), "整改人不能复验本人整改，请选择另一位复验人。");
        return reviewer;
    }

    private static String reviewerText(Account reviewer) {
        return "复验人 " + reviewer.name() + "（" + reviewer.id() + "）";
    }

    private Point activePoint(String site, String id) {
        return db.query("SELECT id,name FROM nf_point WHERE id=? AND site_id=? AND active=TRUE",
            (result, index) -> new Point(result.getString("id"), result.getString("name")), id, site)
            .stream().findFirst().orElseThrow(() -> ApiException.badRequest("请选择该场所的有效检查点位。"));
    }

    private List<Contact> siteContacts(String site) {
        return db.query("""
            SELECT c.id,c.name,c.phone,'主联系人' AS label,1 AS rank_number FROM nf_site s JOIN nf_user c ON c.id=s.primary_id WHERE s.id=?
            UNION ALL
            SELECT c.id,c.name,c.phone,'备用联系人' AS label,2 AS rank_number FROM nf_site s JOIN nf_user c ON c.id=s.backup_id WHERE s.id=?
            ORDER BY rank_number
            """, this::contact, site, site);
    }

    private List<Contact> contacts(IssueRow row) {
        if (!URGENT.equals(row.priority())) {
            return List.of();
        }
        return db.query("SELECT contact_id AS id,label,name,phone FROM nf_issue_contact WHERE issue_id=? ORDER BY rank_number",
            this::contact, row.id());
    }

    private Contact contact(ResultSet result, int index) throws SQLException {
        return new Contact(result.getString("label"), result.getString("id"), result.getString("name"), result.getString("phone"));
    }

    private Actions actions(IssueRow row, Account actor, List<Contact> contacts) {
        boolean assign = actor.may("assign", row.site());
        return new Actions(
            URGENT.equals(row.priority()) && row.receiptEvent() == null && actor.may("receive", row.site())
                && contacts.stream().anyMatch(contact -> contact.id().equals(actor.id())),
            REPORTED.equals(row.status()) && assign,
            REPAIR.equals(row.status()) && actor.id().equals(row.assignee()) && actor.may("repair", row.site()),
            REVIEW.equals(row.status()) && actor.id().equals(row.reviewer()) && actor.may("review", row.site())
                && !actor.id().equals(row.lastRepairer()),
            REVIEW.equals(row.status()) && assign,
            SIGN.equals(row.status()) && actor.may("sign", row.site()),
            URGENT.equals(row.priority()) && !CLOSED.equals(row.status()) && (actor.id().equals(row.reporter()) || assign)
        );
    }

    private static boolean allows(Actions actions, String action) {
        return switch (action) {
            case "receive" -> actions.receive();
            case "assign" -> actions.assign();
            case "repair" -> actions.repair();
            case "review" -> actions.review();
            case "reassign" -> actions.reassign();
            case "sign" -> actions.sign();
            case "supplement" -> actions.supplement();
            default -> throw ApiException.notFound("工单操作不存在。");
        };
    }

    private static String todoKind(Actions actions) {
        if (actions.assign()) return "受理";
        if (actions.repair()) return "整改";
        if (actions.review()) return "复验";
        if (actions.sign()) return "签认";
        return null;
    }

    private IssueRow find(String id) {
        return db.query(ISSUE_QUERY + " WHERE g.id=?", this::issue, id).stream().findFirst()
            .orElseThrow(() -> ApiException.notFound("隐患工单不存在。"));
    }

    private static String searchable(IssueRow row) {
        return String.join(" ", row.id(), row.title(), row.siteName(), row.pointName()).toLowerCase(Locale.ROOT);
    }

    private Issue view(IssueRow row, Account actor, boolean detail, Instant now) {
        List<Contact> contacts = contacts(row);
        List<Event> events = detail ? db.query("""
            SELECT * FROM nf_issue_event WHERE issue_id=? ORDER BY sequence_no
            """, this::event, row.id()) : List.of();
        Event receipt = events.stream().filter(event -> event.id().equals(row.receiptEvent())).findFirst().orElse(null);
        Event onsiteEvent = events.stream().filter(event -> event.id().equals(row.onsiteEvent())).findFirst().orElse(null);
        Event signEvent = events.stream().filter(event -> "签认销项".equals(event.action())).findFirst().orElse(null);
        Onsite onsite = row.onsiteBy() == null ? null
            : new Onsite(row.onsiteBy(), row.onsiteText(), onsiteEvent == null ? List.of() : onsiteEvent.photos());
        Source source = row.task() == null ? null : new Source(row.task(), row.position(), row.sourceLabel(),
            InspectionWorkflow.canRead(actor, row.site(), row.sourceInspector()));
        String owner = switch (row.status()) {
            case REPORTED -> row.managerName();
            case REPAIR -> row.assigneeName();
            case REVIEW -> row.reviewerName();
            case SIGN -> "具备签认权限的账号";
            case CLOSED -> signEvent == null ? row.signerName() : signEvent.name();
            default -> null;
        };
        return new Issue(row.id(), row.title(), row.description(), row.site(), row.point(), row.pointName(),
            source, row.priority(), row.found(), row.status(), row.version(), row.assignee(), row.due(), row.reviewer(),
            row.reporter(), onsite, events, contacts, receipt, actions(row, actor, contacts),
            late(row.status(), row.due(), now), owner == null ? "—" : owner, row.lastRepairer());
    }

    private Event event(ResultSet result, int index) throws SQLException {
        String id = result.getString("id");
        return new Event(id, result.getString("actor_id"), result.getString("actor_name"), result.getString("action_name"),
            result.getString("event_text"), attachments.forIssueEvent(id), instant(result, "event_at"));
    }

    private String appendEvent(String issue, Account actor, String action, String text, List<String> photos, Instant now) {
        String id = UUID.randomUUID().toString();
        writeEvent(id, issue, actor, action, text, photos, now);
        return id;
    }

    private void writeEvent(String id, String issue, Account actor, String action, String text, List<String> photos, Instant now) {
        int seq = db.queryForObject("SELECT COALESCE(MAX(sequence_no),0)+1 FROM nf_issue_event WHERE issue_id=?", Integer.class, issue);
        db.update("""
            INSERT INTO nf_issue_event(id,issue_id,sequence_no,actor_id,actor_name,action_name,event_text,event_at)
            VALUES (?,?,?,?,?,?,?,?)
            """, id, issue, seq, actor.id(), actor.name(), action, text, timestamp(now));
        if (!photos.isEmpty()) {
            attachments.claim(photos, null, id);
        }
    }

    private IssueRow issue(ResultSet r, int index) throws SQLException {
        return new IssueRow(r.getString("id"), r.getString("site_id"), r.getString("site_name"), r.getString("point_id"),
            r.getString("point_name"), r.getString("title"), r.getString("description"), r.getString("priority"),
            r.getString("status"), r.getInt("version"), instant(r, "found_at"), r.getString("assignee_id"),
            instant(r, "repair_due"), r.getString("reviewer_id"), r.getString("reporter_id"), r.getString("onsite_by"),
            r.getString("onsite_text"), r.getString("onsite_event_id"), r.getString("last_repairer_id"),
            r.getString("receipt_event_id"), r.getString("signed_by"), r.getString("default_reviewer"),
            r.getString("manager_name"), r.getString("assignee_name"), r.getString("reviewer_name"), r.getString("signer_name"),
            r.getString("source_item_id"), r.getString("task_id"), r.getString("position"), r.getString("source_label"),
            r.getString("source_inspector"));
    }

    private record Point(String id, String name) {
    }

    private record IssueRow(String id, String site, String siteName, String point, String pointName, String title,
                            String description, String priority, String status, int version, Instant found, String assignee,
                            Instant due, String reviewer, String reporter, String onsiteBy, String onsiteText, String onsiteEvent,
                            String lastRepairer, String receiptEvent, String signedBy, String defaultReviewer, String managerName,
                            String assigneeName, String reviewerName, String signerName, String sourceItem, String task,
                            String position, String sourceLabel, String sourceInspector) {
    }

    private static final class Changes {
        String status;
        String assignee;
        Instant due;
        String reviewer;
        String lastRepairer;
        String receiptEvent;
        String signedBy;

        Changes(IssueRow row) {
            status = row.status();
            assignee = row.assignee();
            due = row.due();
            reviewer = row.reviewer();
            lastRepairer = row.lastRepairer();
            receiptEvent = row.receiptEvent();
            signedBy = row.signedBy();
        }
    }
}
