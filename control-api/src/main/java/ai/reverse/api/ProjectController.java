package ai.reverse.api;

import ai.reverse.domain.Project;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/projects")
class ProjectController {
    private final JdbcTemplate db;
    ProjectController(JdbcTemplate db) { this.db = db; }
    record Create(@NotBlank @Size(max=120) String name) {}
    @GetMapping List<Project> list(@AuthenticationPrincipal Security.Identity user) {
        return db.query("select * from projects where tenant_id=? order by created_at,id limit 100",
            (rs,n) -> new Project(rs.getObject("id",UUID.class),rs.getString("name"),rs.getString("mode"),rs.getString("model_data_consent"),rs.getTimestamp("created_at").toInstant()),user.tenant);
    }
    @GetMapping("/{id}") Project get(@AuthenticationPrincipal Security.Identity user, @PathVariable UUID id) {
        return db.query("select * from projects where tenant_id=? and id=?",
            (rs,n) -> new Project(rs.getObject("id",UUID.class),rs.getString("name"),rs.getString("mode"),rs.getString("model_data_consent"),rs.getTimestamp("created_at").toInstant()),user.tenant,id).stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    Project create(@AuthenticationPrincipal Security.Identity user, @Valid @RequestBody Create input) {
        if (user.getAuthorities().stream().noneMatch(a -> a.getAuthority().equals("ROLE_ADMIN")))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        UUID id = UUID.randomUUID();
        db.update("insert into projects(id,tenant_id,name,mode,model_data_consent) values (?,?,?,'REPOSITORY','LOCAL_ONLY')",id,user.tenant,input.name().strip());
        return get(user,id);
    }
}
