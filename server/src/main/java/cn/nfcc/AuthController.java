package cn.nfcc;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import cn.nfcc.Access.Account;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class AuthController {
    private static final Duration SESSION_AGE = Duration.ofHours(8);
    private static final Duration REMEMBERED_AGE = Duration.ofDays(30);
    private static final String DUMMY_HASH = Passwords.hash(Passwords.newToken());

    private final Access access;
    private final JdbcTemplate jdbc;
    private final ConfigurationStore configuration;
    private final boolean demoEnabled;
    private final boolean secureCookie;

    public AuthController(Access access, JdbcTemplate jdbc, ConfigurationStore configuration,
                          @Value("${nfcc.demo-enabled}") boolean demoEnabled,
                          @Value("${nfcc.secure-cookie}") boolean secureCookie) {
        this.access = access;
        this.jdbc = jdbc;
        this.configuration = configuration;
        this.demoEnabled = demoEnabled;
        this.secureCookie = secureCookie;
    }

    public record Credentials(String account, String password, boolean remember) {
    }

    public record Login(Account account, String token) {
    }

    public record Registration(String name, String username, String email, String password) {
    }

    private record LoginIdentity(String id, String hash) {
    }

    @GetMapping("/demo/accounts")
    public ResponseEntity<List<Account>> demoAccounts() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(demoEnabled ? access.demoAccounts() : List.of());
    }

    @PostMapping("/auth/demo")
    public ResponseEntity<Login> demo(@RequestBody Credentials credentials) {
        if (!demoEnabled) {
            throw ApiException.notFound("演示登录未启用。");
        }
        String accountId = accountId(credentials);
        List<String> matches = jdbc.queryForList(
                "SELECT id FROM nf_user WHERE id = ? AND demo_access = TRUE", String.class, accountId);
        if (matches.isEmpty()) {
            throw ApiException.unauthorized("请选择有效的演示账号。");
        }
        return login(access.find(matches.get(0)), SESSION_AGE);
    }

    @PostMapping("/auth/login")
    public ResponseEntity<Login> password(@RequestBody Credentials credentials) {
        String identifier = WorkflowRules.value(credentials.account());
        String password = credentials.password();
        if (identifier.isEmpty() || identifier.length() > 254 || password == null || password.length() > 128) {
            throw ApiException.unauthorized("账号或密码不正确。");
        }
        String alias = identifier.toLowerCase(Locale.ROOT);
        List<LoginIdentity> matches = jdbc.query("""
                SELECT u.id, u.password_hash FROM nf_user u
                LEFT JOIN nf_login_identity identity ON identity.user_id = u.id
                WHERE (u.id = ? OR identity.username = ? OR identity.email = ?)
                  AND (? = TRUE OR u.demo_access = FALSE)
                """, (rs, row) -> new LoginIdentity(rs.getString("id"), rs.getString("password_hash")),
                identifier.toUpperCase(Locale.ROOT), alias, alias, demoEnabled);
        LoginIdentity match = matches.isEmpty() ? null : matches.get(0);
        if (!Passwords.matches(password, match == null ? DUMMY_HASH : match.hash()) || match == null) {
            throw ApiException.unauthorized("账号或密码不正确。");
        }
        return login(access.find(match.id()), credentials.remember() ? REMEMBERED_AGE : SESSION_AGE);
    }

    @PostMapping("/auth/register")
    @Transactional
    public ResponseEntity<Void> register(@RequestBody Registration input) {
        String name = WorkflowRules.text(input.name(), 100, "姓名", true);
        String username = WorkflowRules.value(input.username()).toLowerCase(Locale.ROOT);
        String email = WorkflowRules.text(input.email(), 254, "工作邮箱", false).toLowerCase(Locale.ROOT);
        WorkflowRules.require(username.matches("[\\p{L}\\p{N}][\\p{L}\\p{N}_.-]{2,39}") && !username.matches("u-[0-9]+"),
                "用户名须为 3 至 40 个字符，可使用文字、数字、点、下划线和短横线。");
        WorkflowRules.require(email.isEmpty() || email.matches("[^\\s@]+@[^\\s@.]+(?:\\.[^\\s@.]+)+"), "请输入有效的工作邮箱。");
        WorkflowRules.require(Passwords.valid(input.password()), "请输入 8 至 128 个字符的密码。");
        configuration.lockConfiguration();
        Integer duplicates = jdbc.queryForObject("""
                SELECT COUNT(*) FROM nf_login_identity WHERE username = ? OR email = ?
                """, Integer.class, username, email);
        if (duplicates != null && duplicates > 0) {
            throw ApiException.conflict("用户名或工作邮箱已注册。");
        }
        String id = configuration.nextId("U");
        jdbc.update("""
                INSERT INTO nf_user (id, name, role, phone, password_hash, demo_access)
                VALUES (?, ?, 'pending', '', ?, FALSE)
                """, id, name, Passwords.hash(input.password()));
        jdbc.update("INSERT INTO nf_login_identity (user_id, username, email) VALUES (?, ?, ?)",
                id, username, email.isEmpty() ? null : email);
        return ResponseEntity.status(201).build();
    }

    @GetMapping("/auth/me")
    public ResponseEntity<Account> me() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(access.current());
    }

    @PostMapping("/auth/logout")
    public ResponseEntity<Void> logout() {
        String token = access.token();
        if (token != null) {
            jdbc.update("DELETE FROM nf_session WHERE token_hash = ?", Passwords.digestToken(token));
        }
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString()).build();
    }

    private ResponseEntity<Login> login(Account account, Duration age) {
        if (account == null) {
            throw ApiException.unauthorized("账号不存在。");
        }
        String token = Passwords.newToken();
        jdbc.update("DELETE FROM nf_session WHERE expires_at <= CURRENT_TIMESTAMP");
        jdbc.update("INSERT INTO nf_session (token_hash, user_id, expires_at) VALUES (?, ?, ?)",
                Passwords.digestToken(token), account.id(), Timestamp.from(Instant.now().plus(age)));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, cookie(token, age).toString())
                .body(new Login(account, token));
    }

    private ResponseCookie cookie(String token, Duration duration) {
        return ResponseCookie.from(Access.COOKIE, token).httpOnly(true).secure(secureCookie)
                .sameSite("Strict").path("/api").maxAge(duration).build();
    }

    private static String accountId(Credentials credentials) {
        String id = credentials.account();
        if (id == null || id.isBlank() || id.length() > 40) {
            throw ApiException.unauthorized("请输入有效的账号。");
        }
        return id.strip().toUpperCase(java.util.Locale.ROOT);
    }
}
