package ai.reverse.api;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/v1/health")
class HealthController {
    private final JdbcTemplate db;
    HealthController(JdbcTemplate db) { this.db=db; }
    @GetMapping("/live") Map<String,String> live() { return Map.of("status","UP"); }
    @GetMapping("/ready") ResponseEntity<Map<String,String>> ready() {
        try { db.queryForObject("select count(*) from flyway_schema_history where success=true",Integer.class);
            return ResponseEntity.ok(Map.of("status","UP"));
        } catch (RuntimeException e) { return ResponseEntity.status(503).body(Map.of("status","DOWN")); }
    }
}
