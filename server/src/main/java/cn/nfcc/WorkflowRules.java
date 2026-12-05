package cn.nfcc;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;

final class WorkflowRules {
    static final String REPORTED = "待受理";
    static final String REPAIR = "待整改";
    static final String REVIEW = "待复验";
    static final String SIGN = "待签认";
    static final String CLOSED = "已销项";
    static final String URGENT = "紧急";
    static final String NORMAL = "普通";
    static final String ANOMALY = "异常";
    static final String NOT_APPLICABLE = "不适用";
    static final List<String> STATES = List.of(REPORTED, REPAIR, REVIEW, SIGN, CLOSED);
    private static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter DEADLINE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(BEIJING);

    private WorkflowRules() {
    }

    static void require(boolean condition, String message) {
        if (!condition) {
            throw ApiException.badRequest(message);
        }
    }

    static void authorize(boolean condition, String message) {
        if (!condition) {
            throw ApiException.forbidden(message);
        }
    }

    static void checkVersion(int expected, int actual, String subject) {
        if (expected != actual) {
            throw ApiException.conflict(subject + "已更新，请刷新后重试。");
        }
    }

    static String value(String text) {
        return text == null ? "" : text.strip();
    }

    static String text(String text, int limit, String field, boolean required) {
        String value = value(text);
        require(!required || !value.isEmpty(), "请填写" + field + "。");
        require(value.length() <= limit, field + "不能超过 " + limit + " 个字符。");
        return value;
    }

    static boolean present(String value) {
        return !value(value).isEmpty();
    }

    static List<String> photos(List<String> ids) {
        if (ids == null) {
            return List.of();
        }
        require(ids.size() <= 10, "每次最多上传 10 张照片。");
        require(ids.stream().allMatch(id -> present(id) && id.length() <= 64), "照片编号无效。");
        require(ids.stream().distinct().count() == ids.size(), "照片编号重复。");
        return ids;
    }

    static LocalDateTime timestamp(Instant value) {
        return value == null ? null : LocalDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    static Instant instant(ResultSet result, String column) throws SQLException {
        LocalDateTime value = result.getObject(column, LocalDateTime.class);
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    static Instant deadline(String value) {
        require(present(value), "请填写整改期限。");
        Instant result;
        try {
            result = Instant.parse(value);
        } catch (DateTimeParseException error) {
            try {
                result = LocalDateTime.parse(value).atZone(BEIJING).toInstant();
            } catch (DateTimeParseException invalidDeadline) {
                throw ApiException.badRequest("整改期限格式无效。");
            }
        }
        require(result.isAfter(Instant.parse("1000-01-01T00:00:00Z"))
            && result.isBefore(Instant.parse("9999-12-31T23:59:59Z")), "整改期限超出可存储的时间范围。");
        return result;
    }

    static String formatDeadline(Instant deadline) {
        return DEADLINE_FORMAT.format(deadline);
    }

    static boolean late(String status, Instant due, Instant now) {
        return REPAIR.equals(status) && due != null && due.isBefore(now);
    }
}
