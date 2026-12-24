package ai.reverse.api;
import java.time.*;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import io.temporal.client.WorkflowClient;

@RestController
@RequestMapping("/api/v1")
class ScanController {
    private final JdbcTemplate db; private final FixturePolicy fixtures; private final ObjectProvider<WorkflowClient> temporal;private final com.fasterxml.jackson.databind.ObjectMapper json;
    ScanController(JdbcTemplate db,FixturePolicy fixtures,ObjectProvider<WorkflowClient> temporal,com.fasterxml.jackson.databind.ObjectMapper json) {this.db=db;this.fixtures=fixtures;this.temporal=temporal;this.json=json;}
    record Grant(@NotBlank String fixture,@Pattern(regexp="[0-9a-f]{40}") @NotNull String commit) {}
    record Start(@NotNull UUID scopeGrantId) {}
    @PostMapping("/projects/{project}/scope-grants") @ResponseStatus(HttpStatus.CREATED)
    Map<String,Object> grant(@AuthenticationPrincipal Security.Identity user,@PathVariable UUID project,@Valid @RequestBody Grant grant) {
        admin(user); project(user,project);
        try { fixtures.gitDirectory(grant.fixture()); } catch(Exception denied) { throw new ResponseStatusException(HttpStatus.FORBIDDEN); }
        UUID id=UUID.randomUUID();
        db.update("insert into scope_grants(id,tenant_id,project_id,proof_reference,state,expires_at,fixture,commit_sha) values (?,?,?,'OPERATOR_APPROVED_FIXTURE_ROOT','APPROVED',?,?,?)",
            id,user.tenant,project,java.sql.Timestamp.from(Instant.now().plusSeconds(3600)),grant.fixture(),grant.commit());
        return Map.of("id",id,"state","APPROVED","profile","STATIC_ONLY");
    }
    @PostMapping("/projects/{project}/scans") @ResponseStatus(HttpStatus.ACCEPTED) @Transactional
    public Map<String,Object> start(@AuthenticationPrincipal Security.Identity user,@PathVariable UUID project,@Valid @RequestBody Start start,@RequestHeader("Idempotency-Key") String key) {
        admin(user); project(user,project);
        if(temporal.getIfAvailable()==null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        if(!key.matches("[A-Za-z0-9._-]{1,120}")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        db.queryForObject("select id from tenants where id=? for update",UUID.class,user.tenant);
        var previous=db.queryForList("select id,scope_grant_id from scans where tenant_id=? and project_id=? and idempotency_key=?",user.tenant,project,key);
        if(!previous.isEmpty()) {
            if(!previous.get(0).get("scope_grant_id").equals(start.scopeGrantId())) throw new ResponseStatusException(HttpStatus.CONFLICT);
            return scan(user,(UUID)previous.get(0).get("id"));
        }
        Integer count=db.queryForObject("select count(*) from scope_grants where tenant_id=? and project_id=? and id=? and state='APPROVED' and expires_at>now()",Integer.class,user.tenant,project,start.scopeGrantId());
        if(count!=1) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if(db.queryForObject("select count(*) from scans where tenant_id=? and status not in ('COMPLETED','PARTIAL','CANCELLED','FAILED')",Integer.class,user.tenant)>=2)
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        UUID id=UUID.randomUUID();
        db.update("insert into scans(id,tenant_id,project_id,scope_grant_id,idempotency_key,status) values (?,?,?,?,?,'QUEUED')",id,user.tenant,project,start.scopeGrantId(),key);
        db.update("update scans set configuration_fingerprint=encode(sha256(convert_to(configuration::text,'UTF8')),'hex') where id=?",id);
        db.update("insert into scan_events(tenant_id,scan_id,status) values (?,?,'QUEUED')",user.tenant,id);
        return scan(user,id);
    }
    @GetMapping("/scans/{id}") Map<String,Object> scan(@AuthenticationPrincipal Security.Identity user,@PathVariable UUID id) {
        var rows=db.queryForList("select id,status,error_code,manifest_hash,configuration_fingerprint,configuration::text as configuration,created_at from scans where tenant_id=? and id=?",user.tenant,id);
        if(rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return rows.get(0);
    }
    @GetMapping("/scans/{id}/findings") List<Map<String,Object>> findings(@AuthenticationPrincipal Security.Identity user,@PathVariable UUID id,@RequestParam(defaultValue="100") int limit,@RequestParam(required=false) UUID cursor) {
        scan(user,id);if(limit<1||limit>100)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return decodeEvidence(db.queryForList("select id,evidence::text as evidence from findings where tenant_id=? and scan_id=? and (?::uuid is null or id>?::uuid) order by id limit ?",user.tenant,id,cursor,cursor,limit));
    }
    @GetMapping("/findings/{finding}") Map<String,Object> finding(@AuthenticationPrincipal Security.Identity user,@PathVariable UUID finding) {
        var rows=decodeEvidence(db.queryForList("select id,scan_id,evidence::text as evidence from findings where tenant_id=? and id=?",user.tenant,finding));
        if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);return rows.get(0);
    }
    @GetMapping("/scans/{id}/files") List<Map<String,Object>> files(@AuthenticationPrincipal Security.Identity user,@PathVariable UUID id,@RequestParam(defaultValue="100") int limit,@RequestParam(required=false) String cursor) {
        scan(user,id);if(limit<1||limit>100||cursor!=null&&(cursor.length()>2048||cursor.indexOf('\0')>=0))throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return decodeEvidence(db.queryForList("select path,evidence::text as evidence from scan_files where tenant_id=? and scan_id=? and (?::text is null or path>?::text) order by path limit ?",user.tenant,id,cursor,cursor,limit));
    }
    @PostMapping("/scans/{id}/cancel") @Transactional
    public Map<String,Object> cancel(@AuthenticationPrincipal Security.Identity user,@PathVariable UUID id,@RequestHeader("Idempotency-Key") String key) {
        admin(user); scan(user,id);
        if(!key.matches("[A-Za-z0-9._-]{1,120}")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        db.update("update scans set status='CANCEL_REQUESTED' where tenant_id=? and id=? and status not in ('COMPLETED','PARTIAL','FAILED','CANCELLED')",user.tenant,id);
        // Activity polls persisted cancellation; signal also stops subsequent workflow work.
        var client=temporal.getIfAvailable();
        if(client!=null) { try {client.newWorkflowStub(ScanWorkflow.class,"scan-"+id).cancel();}catch(RuntimeException retryLater) { /* persisted cancellation survives worker outage */ } }
        return scan(user,id);
    }
    @GetMapping(value="/scans/{id}/events",produces=MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter events(@AuthenticationPrincipal Security.Identity user,@PathVariable UUID id,@RequestHeader(value="Last-Event-ID",defaultValue="0") long cursor) throws java.io.IOException {
        scan(user,id); if(cursor<0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var emitter=new SseEmitter(5000L);
        for(var event:db.queryForList("select sequence,status,created_at from scan_events where tenant_id=? and scan_id=? and sequence>? order by sequence limit 100",user.tenant,id,cursor))
            emitter.send(SseEmitter.event().id(event.get("sequence").toString()).name("scan.phase").data(event));
        emitter.complete(); return emitter;
    }
    @GetMapping("/scans/{id}/export") Map<String,Object> export(@AuthenticationPrincipal Security.Identity user,@PathVariable UUID id) {
        var counts=db.queryForMap("select (select count(*) from findings where tenant_id=? and scan_id=?) as findings,(select count(*) from scan_files where tenant_id=? and scan_id=?) as files",user.tenant,id,user.tenant,id);
        return Map.of("scan",scan(user,id),"findings",findings(user,id,100,null),"files",files(user,id,100,null),"counts",counts,"limitations",List.of("Static literal rules only","No runtime execution","Agent plan evidence is separate from verified findings","First 100 files/findings; use cursor endpoints for remaining rows"));
    }
    @GetMapping(value="/scans/{id}/export",params="format=markdown",produces="text/markdown")
    ResponseEntity<String> markdown(@AuthenticationPrincipal Security.Identity user,@PathVariable UUID id) {
        try {
            String report=json.writerWithDefaultPrettyPrinter().writeValueAsString(export(user,id));
            return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/markdown;charset=UTF-8"))
                .body("# ReVerse AI scan "+id+"\n\nStatic observations only. Runtime reachability and business impact are not established. Export is limited to the first 100 files/findings.\n\n```json\n"+report+"\n```\n");
        }catch(com.fasterxml.jackson.core.JsonProcessingException corrupt){throw new IllegalStateException("REPORT_ENCODING_FAILED");}
    }
    @GetMapping("/scans/{id}/coverage") Map<String,Object> coverage(@AuthenticationPrincipal Security.Identity user,@PathVariable UUID id) {
        scan(user,id);
        return Map.of("staticFiles",db.queryForMap("select count(*) as discovered,count(*) filter(where evidence->>'status'='PARSED') as parsed,count(*) filter(where evidence->>'status' in ('PARSE_FAILED','INVALID_UTF8')) as parse_failed,count(*) filter(where evidence->>'status' in ('UNSUPPORTED_LANGUAGE','UNSUPPORTED_GIT_MODE')) as unsupported from scan_files where tenant_id=? and scan_id=?",user.tenant,id),
            "runtimeCoverage",Map.of("status","NOT_RUN","reason","No instrumented target runtime has executed"),"scope","Persisted files in this exact scan only; not code line/branch coverage");
    }
    @GetMapping("/projects/{project}/capabilities") List<Map<String,String>> capabilities(@AuthenticationPrincipal Security.Identity user,@PathVariable UUID project) {
        project(user,project); return List.of(Map.of("id","repo.inventory.v1","status","CONDITIONAL","reason","Requires an approved exact-commit local fixture and Temporal"),
            Map.of("id","java.static.literal.v1","status",temporal.getIfAvailable()==null?"BLOCKED":"CONDITIONAL","reason","Two literal-rule families only; approved fixture grant and Temporal required"),
            Map.of("id","retrieval.lexical.v1","status","CONDITIONAL","reason","Requires a completed scan with parsed source chunks"),
            Map.of("id","retrieval.hybrid.v1","status","CONDITIONAL","reason","Requires opt-in pgvector schema, local BGE-M3 and indexed vectors; quality gate remains open"),
            Map.of("id","agent.plan.v1","status","CONDITIONAL","reason","Requires explicit external-source consent, configured free provider quota and matching evidence; execution additionally requires Temporal"),
            Map.of("id","runtime","status","UNAVAILABLE","reason","Sandbox adapter not implemented"));
    }
    private void project(Security.Identity user,UUID id) {if(db.queryForObject("select count(*) from projects where tenant_id=? and id=?",Integer.class,user.tenant,id)!=1)throw new ResponseStatusException(HttpStatus.NOT_FOUND);}
    private List<Map<String,Object>> decodeEvidence(List<Map<String,Object>> rows) {
        for(var row:rows)try{row.put("evidence",json.readTree((String)row.get("evidence")));}catch(com.fasterxml.jackson.core.JsonProcessingException corrupt){throw new IllegalStateException("INVALID_STORED_EVIDENCE");}
        return rows;
    }
    private void admin(Security.Identity user) {if(user.getAuthorities().stream().noneMatch(a->a.getAuthority().equals("ROLE_ADMIN")))throw new ResponseStatusException(HttpStatus.FORBIDDEN);}
}
