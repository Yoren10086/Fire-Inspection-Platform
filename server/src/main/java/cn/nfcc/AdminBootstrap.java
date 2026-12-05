package cn.nfcc;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class AdminBootstrap implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    private final String password;
    private final boolean demoEnabled;

    public AdminBootstrap(JdbcTemplate jdbc, @Value("${nfcc.admin-password}") String password,
                          @Value("${nfcc.demo-enabled}") boolean demoEnabled) {
        this.jdbc = jdbc;
        this.password = password;
        this.demoEnabled = demoEnabled;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (demoEnabled || password.isEmpty()) {
            return;
        }
        if (!Passwords.valid(password)) {
            throw new IllegalStateException("NFCC_ADMIN_PASSWORD must contain 8-128 characters");
        }
        int added = jdbc.update("""
                INSERT IGNORE INTO nf_user (id, name, role, phone, password_hash, demo_access)
                VALUES ('U-01', '系统管理员', 'admin', '', ?, FALSE)
                """, Passwords.hash(password));
        if (added == 1) {
            jdbc.update("INSERT INTO nf_user_site (user_id, site_id) VALUES ('U-01', '*')");
        }
    }
}
