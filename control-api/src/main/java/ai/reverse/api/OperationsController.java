package ai.reverse.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
class OperationsController {
    private final JdbcTemplate db;private final SecurityAudit audit;private final ObjectMapper json;private final RetentionService retention;
    OperationsController(JdbcTemplate db,SecurityAudit audit,ObjectMapper json,RetentionService retention){this.db=db;this.audit=audit;this.json=json;this.retention=retention;}
    private void admin(Security.Identity user){if(user.getAuthorities().stream().noneMatch(role->role.getAuthority().equals("ROLE_ADMIN")))throw new ResponseStatusException(HttpStatus.FORBIDDEN);}
    @GetMapping("/operations") Map<String,Object> operations(@AuthenticationPrincipal Security.Identity user){
        admin(user);
        return Map.of("tenantLimits",db.queryForMap("select max_active_scans,max_retained_scans from tenants where id=?",user.tenant),
            "scans",db.queryForList("select status,count(*) as count from scans where tenant_id=? group by status order by status",user.tenant),
            "dispatch",db.queryForList("select state,count(*) as count,max(attempts) as maximum_attempts from scan_dispatch_outbox where tenant_id=? group by state order by state",user.tenant),
            "retention",db.queryForList("select id,scan_id,state,error_code,attempts from scan_deletions where tenant_id=? order by created_at desc limit 20",user.tenant),
            "hardenedExecution",Map.of("status","BLOCKED","reason","No reviewed separate hardened worker is integrated; arbitrary target execution stays disabled"),
            "audit",Map.of("storage","APPLICATION_APPEND_ONLY","limitation","Not an independently tamper-proof audit service"));
    }
    @GetMapping("/audit") List<Map<String,Object>> audit(@AuthenticationPrincipal Security.Identity user,@RequestParam(defaultValue="0")long after,@RequestParam(defaultValue="100")int limit){
        admin(user);if(after<0||limit<1||limit>100)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var rows=db.queryForList("select sequence,actor_hash,action,resource_id,metadata::text as metadata,created_at from security_audit where tenant_id=? and sequence>? order by sequence limit ?",user.tenant,after,limit);
        for(var row:rows)try{row.put("metadata",json.readTree((String)row.get("metadata")));}catch(Exception invalid){throw new IllegalStateException("AUDIT_ENCODING_INVALID");}return rows;
    }
    @PostMapping("/projects/{project}/scope-grants/{grant}/revoke") @Transactional
    public Map<String,Object> revoke(@AuthenticationPrincipal Security.Identity user,@PathVariable UUID project,@PathVariable UUID grant){
        admin(user);var rows=db.queryForList("select id from scope_grants where tenant_id=? and project_id=? and id=? for update",user.tenant,project,grant);
        if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        db.update("update scope_grants set state='REVOKED' where tenant_id=? and id=?",user.tenant,grant);
        int cancelled=db.update("update scans set status='CANCEL_REQUESTED',error_code='SCOPE_REVOKED' where tenant_id=? and scope_grant_id=? and status not in ('COMPLETED','PARTIAL','FAILED','CANCELLED')",user.tenant,grant);
        audit.record(user.tenant,user.getUsername(),"SCOPE_REVOKED",grant,Map.of("activeScansCancellationRequested",cancelled));
        return Map.of("id",grant,"state","REVOKED","activeScansCancellationRequested",cancelled);
    }
    @PostMapping("/scans/{scan}/retention") @ResponseStatus(HttpStatus.ACCEPTED)
    Map<String,Object> retain(@AuthenticationPrincipal Security.Identity user,@PathVariable UUID scan){admin(user);return retention.request(user.tenant,scan,user.getUsername());}
    @GetMapping("/retention/{job}") Map<String,Object> deletion(@AuthenticationPrincipal Security.Identity user,@PathVariable UUID job){
        admin(user);var rows=db.queryForList("select id,scan_id,state,attempts,error_code,created_at,completed_at from scan_deletions where tenant_id=? and id=?",user.tenant,job);if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);return rows.getFirst();
    }
}
