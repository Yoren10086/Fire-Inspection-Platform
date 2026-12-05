package cn.nfcc;

import static cn.nfcc.WorkflowRules.CLOSED;
import static cn.nfcc.WorkflowRules.REPAIR;
import static cn.nfcc.WorkflowRules.REVIEW;
import static cn.nfcc.WorkflowRules.present;
import static cn.nfcc.WorkflowRules.timestamp;

import java.time.Instant;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import cn.nfcc.Access.Account;
import cn.nfcc.WorkflowModels.Statistics;

@Service
class WorkflowStatistics {
    private final JdbcTemplate db;
    private final Access access;

    WorkflowStatistics(JdbcTemplate db, Access access) {
        this.db = db;
        this.access = access;
    }

    @Transactional(readOnly = true)
    public List<Statistics> list(String place) {
        Account actor = access.current();
        return db.query("""
            SELECT s.id,s.name,COALESCE(t.planned,0) AS planned,COALESCE(t.done,0) AS done,
                COALESCE(g.open_count,0) AS open_count,COALESCE(g.waiting,0) AS waiting,COALESCE(g.late,0) AS late
            FROM nf_site s
            LEFT JOIN (
                SELECT site_id,COUNT(*) AS planned,COUNT(submitted_at) AS done FROM nf_task GROUP BY site_id
            ) t ON t.site_id=s.id
            LEFT JOIN (
                SELECT site_id,
                    SUM(CASE WHEN status<>? THEN 1 ELSE 0 END) AS open_count,
                    SUM(CASE WHEN status=? THEN 1 ELSE 0 END) AS waiting,
                    SUM(CASE WHEN status=? AND repair_due<? THEN 1 ELSE 0 END) AS late
                FROM nf_issue GROUP BY site_id
            ) g ON g.site_id=s.id
            ORDER BY s.id
            """, (result, index) -> new Statistics(result.getString("id"), result.getString("name"),
            result.getInt("planned"), result.getInt("done"), result.getInt("open_count"), result.getInt("waiting"),
            result.getInt("late")), CLOSED, REVIEW, REPAIR, timestamp(Instant.now())).stream()
            .filter(row -> actor.hasSite(row.id()))
            .filter(row -> !present(place) || row.id().equals(place))
            .toList();
    }
}
