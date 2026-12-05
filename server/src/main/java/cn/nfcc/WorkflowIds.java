package cn.nfcc;

import java.util.Locale;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
final class WorkflowIds {
    private final JdbcTemplate db;

    WorkflowIds(JdbcTemplate db) {
        this.db = db;
    }

    String next(String kind) {
        long value = db.queryForObject("SELECT next_value FROM nf_workflow_sequence WHERE kind=? FOR UPDATE", Long.class, kind);
        db.update("UPDATE nf_workflow_sequence SET next_value=? WHERE kind=?", value + 1, kind);
        return String.format(Locale.ROOT, "%s-%03d", kind, value);
    }
}
