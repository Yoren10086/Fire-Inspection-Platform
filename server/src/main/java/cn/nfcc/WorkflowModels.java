package cn.nfcc;

import java.time.Instant;
import java.util.List;

import cn.nfcc.Attachments.Photo;

final class WorkflowModels {
    private WorkflowModels() {
    }

    record PublishTask(String place, String template, String inspector) {
    }

    record Checklist(int version, List<ChecklistAnswer> items, String intent) {
    }

    record ChecklistAnswer(String id, String result, String reason, List<String> photoIds) {
    }

    record Task(String id, String place, String template, String inspector, Instant created,
                Instant submitted, List<TaskItem> items, int version) {
    }

    record TaskItem(String id, String point, String pointName, String label, boolean photo,
                    String result, String reason, List<Photo> photos, String issueId) {
    }

    record ReportIssue(String place, String point, String task, String item, String request,
                       String title, String description, String priority, List<String> beforeIds,
                       boolean onsite, String onsiteBy, String onsiteText, List<String> onsitePhotoIds) {
    }

    record IssueAction(int version, String reviewer, String assignee, String due, String text,
                       String precaution, String outcome, boolean combined, List<String> photoIds) {
    }

    record Source(String task, String item, String label, boolean readable) {
    }

    record Contact(String label, String id, String name, String phone) {
    }

    record Event(String id, String actor, String name, String action, String text,
                 List<Photo> photos, Instant time) {
    }

    record Onsite(String by, String text, List<Photo> photos) {
    }

    record Issue(String id, String title, String description, String place, String point, String pointName,
                 Source source, String priority, Instant found, String state, int version,
                 String assignee, Instant due, String reviewer, String reporter, Onsite onsite,
                 List<Event> events, List<Contact> contacts, Event receipt, Actions actions,
                 boolean late, String currentOwner, String lastRepairer) {
    }

    record Actions(boolean receive, boolean assign, boolean repair, boolean review, boolean reassign,
                   boolean sign, boolean supplement) {
    }

    record Todo(String kind, String title, String context, String place, String path, String status, boolean late) {
    }

    record Statistics(String id, String name, int planned, int done, int open, int waiting, int late) {
    }
}
