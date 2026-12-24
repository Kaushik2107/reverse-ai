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
import org.springframework.transaction.annotation.Transactional;

@RestController
@RequestMapping("/api/v1/projects")
class ProjectController {
    private final JdbcTemplate db;
    ProjectController(JdbcTemplate db) { this.db = db; }
    record Create(@NotBlank @Size(max=120) String name,@jakarta.validation.constraints.Pattern(regexp="LOCAL_ONLY|EXTERNAL_ALLOWED") String modelDataConsent) {}
    @GetMapping List<Project> list(@AuthenticationPrincipal Security.Identity user,
            @RequestParam(defaultValue="100") int limit, @RequestParam(required=false) UUID cursor) {
        if(limit<1 || limit>100) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return db.query("select * from projects where tenant_id=? and (?::uuid is null or id>?::uuid) order by id limit ?",
            (rs,n) -> new Project(rs.getObject("id",UUID.class),rs.getString("name"),rs.getString("mode"),rs.getString("model_data_consent"),rs.getTimestamp("created_at").toInstant()),user.tenant,cursor,cursor,limit);
    }
    @GetMapping("/{id}") Project get(@AuthenticationPrincipal Security.Identity user, @PathVariable UUID id) {
        return db.query("select * from projects where tenant_id=? and id=?",
            (rs,n) -> new Project(rs.getObject("id",UUID.class),rs.getString("name"),rs.getString("mode"),rs.getString("model_data_consent"),rs.getTimestamp("created_at").toInstant()),user.tenant,id).stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
    @PostMapping @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public Project create(@AuthenticationPrincipal Security.Identity user, @Valid @RequestBody Create input,
            @RequestHeader("Idempotency-Key") String key) {
        if (user.getAuthorities().stream().noneMatch(a -> a.getAuthority().equals("ROLE_ADMIN")))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        UUID id = UUID.randomUUID();
        String consent=input.modelDataConsent()==null?"LOCAL_ONLY":input.modelDataConsent();
        if(!key.matches("[A-Za-z0-9._-]{1,120}")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        db.queryForObject("select id from tenants where id=? for update",UUID.class,user.tenant);
        var existing=db.queryForList("select id,name,model_data_consent from projects where tenant_id=? and idempotency_key=?",user.tenant,key);
        if(!existing.isEmpty()) {
            if(!existing.get(0).get("name").equals(input.name().strip()) || !existing.get(0).get("model_data_consent").equals(consent)) throw new ResponseStatusException(HttpStatus.CONFLICT);
            return get(user,(UUID)existing.get(0).get("id"));
        }
        db.update("insert into projects(id,tenant_id,name,mode,model_data_consent,idempotency_key) values (?,?,?,'REPOSITORY',?,?)",id,user.tenant,input.name().strip(),consent,key);
        return get(user,id);
    }
}
