package cn.nfcc;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class Access {
    static final String COOKIE = "nfcc_session";
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]{43}");
    private static final Map<String, Set<String>> PERMISSIONS = Map.of(
            "admin", Set.of("manage", "publish", "assign", "review", "sign", "report", "receive"),
            "inspector", Set.of("report"),
            "repairer", Set.of("repair", "report"),
            "repairReviewer", Set.of("repair", "review", "report"),
            "reviewer", Set.of("review", "report"),
            "signer", Set.of("sign"),
            "contact", Set.of("receive"),
            "pending", Set.of());

    private final JdbcTemplate jdbc;
    private final HttpServletRequest request;

    public Access(JdbcTemplate jdbc, HttpServletRequest request) {
        this.jdbc = jdbc;
        this.request = request;
    }

    public record Account(String id, String name, String role, String phone, List<String> sites) {
        public boolean hasSite(String siteId) {
            return siteId != null && (sites.contains("*") || sites.contains(siteId));
        }

        public boolean permits(String permission) {
            return PERMISSIONS.getOrDefault(role, Set.of()).contains(permission);
        }

        public boolean may(String permission, String siteId) {
            return permits(permission) && hasSite(siteId);
        }
    }

    static boolean validRole(String role) {
        return role != null && PERMISSIONS.containsKey(role);
    }

    public Account current() {
        Account account = optional();
        if (account == null) {
            throw ApiException.unauthorized("请先登录。");
        }
        return account;
    }

    public Account find(String id) {
        if (id == null || id.length() > 40) {
            return null;
        }
        return jdbc.query("""
                SELECT id, name, role, phone FROM nf_user WHERE id = ?
                """, (rs, row) -> new Account(
                rs.getString("id"), rs.getString("name"), rs.getString("role"), rs.getString("phone"),
                jdbc.queryForList("SELECT site_id FROM nf_user_site WHERE user_id = ? ORDER BY site_id",
                        String.class, rs.getString("id"))), id).stream().findFirst().orElse(null);
    }

    public List<Account> accounts() {
        return findAccounts("SELECT id FROM nf_user ORDER BY id");
    }

    List<Account> demoAccounts() {
        return findAccounts("SELECT id FROM nf_user WHERE demo_access = TRUE ORDER BY id");
    }

    private List<Account> findAccounts(String sql) {
        return jdbc.queryForList(sql, String.class).stream().map(this::find)
                .filter(account -> account != null).toList();
    }

    private Account optional() {
        String token = token();
        if (token == null) {
            return null;
        }
        return jdbc.queryForList("""
                SELECT user_id FROM nf_session WHERE token_hash = ? AND expires_at > CURRENT_TIMESTAMP
                """, String.class, Passwords.digestToken(token)).stream().findFirst().map(this::find).orElse(null);
    }

    String token() {
        String header = request.getHeader("Authorization");
        if (header != null) {
            return header.regionMatches(true, 0, "Bearer ", 0, 7) ? validToken(header.substring(7)) : null;
        }
        // The cookie makes image URLs usable in <img>. Changing data requires an explicit token.
        if (!Set.of("GET", "HEAD").contains(request.getMethod()) || request.getCookies() == null) {
            return null;
        }
        for (Cookie cookie : request.getCookies()) {
            if (COOKIE.equals(cookie.getName())) {
                return validToken(cookie.getValue());
            }
        }
        return null;
    }

    private static String validToken(String token) {
        return TOKEN.matcher(token).matches() ? token : null;
    }
}
