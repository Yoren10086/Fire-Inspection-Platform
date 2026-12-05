package cn.nfcc;

import java.util.List;
import cn.nfcc.Access.Account;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/config")
public class ConfigurationController {
    private final ConfigurationStore configuration;

    public ConfigurationController(ConfigurationStore configuration) {
        this.configuration = configuration;
    }

    @GetMapping
    public Configuration snapshot() {
        return configuration.snapshot();
    }

    @PostMapping("/{type}")
    public Object create(@PathVariable String type, @RequestBody JsonNode body) {
        return configuration.save(type, null, body);
    }

    @PutMapping("/{type}/{id}")
    public Object update(@PathVariable String type, @PathVariable String id, @RequestBody JsonNode body) {
        return configuration.save(type, id, body);
    }

    public record Configuration(List<Account> users, List<Place> places, List<Template> templates) {
    }

    public record Point(String id, String name) {
    }

    public record Place(String id, String name, String manager, String reviewer, String primary, String backup,
                        List<Point> points) {
    }

    public record TemplateItem(String point, String label, boolean photo) {
    }

    public record Template(String id, String name, String place, List<TemplateItem> items) {
    }

    record AccountInput(String name, String role, String phone, List<String> sites, String password) {
    }
}
