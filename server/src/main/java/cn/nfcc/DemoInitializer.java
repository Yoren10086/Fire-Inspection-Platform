package cn.nfcc;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class DemoInitializer implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    private final boolean demoEnabled;

    public DemoInitializer(JdbcTemplate jdbc, @Value("${nfcc.demo-enabled}") boolean demoEnabled) {
        this.jdbc = jdbc;
        this.demoEnabled = demoEnabled;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!demoEnabled) {
            return;
        }
        jdbc.queryForObject("SELECT next_value FROM nf_config_counter WHERE key_name = 'global' FOR UPDATE",
                Long.class);
        seed("demo-v1", "core-demo-data.sql", "workflow-data.sql");
        seed("notice-v1", "notice-demo-data.sql");
    }

    private void seed(String marker, String... resources) {
        Integer seeded = jdbc.queryForObject(
                "SELECT COUNT(*) FROM nf_config_counter WHERE key_name = ?", Integer.class, marker);
        if (seeded != null && seeded > 0) {
            return;
        }
        ResourceDatabasePopulator scripts = new ResourceDatabasePopulator();
        scripts.setSqlScriptEncoding("UTF-8");
        for (String resource : resources) {
            scripts.addScript(new ClassPathResource(resource));
        }
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            scripts.populate(connection);
            return null;
        });
        jdbc.update("INSERT INTO nf_config_counter (key_name, next_value) VALUES (?, 1)", marker);
    }
}
