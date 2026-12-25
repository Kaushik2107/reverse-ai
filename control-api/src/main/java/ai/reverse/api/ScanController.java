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
    private final JdbcTemplate db; private final FixturePolicy fixtures; private final ObjectProvider<WorkflowClient> temporal;private final com.fasterxml.jackson.databind.ObjectMapper json;private final RuntimeFixturePolicy runtime;private final QaFixturePolicy qa;private final SourceParsers parsers;private final SecurityAudit audit;private final ArtifactRepository artifacts;
    ScanController(JdbcTemplate db,FixturePolicy fixtures,ObjectProvider<WorkflowClient> temporal,com.fasterxml.jackson.databind.ObjectMapper json,RuntimeFixturePolicy runtime,QaFixturePolicy qa,SourceParsers parsers,SecurityAudit audit,ArtifactRepository artifacts) {this.db=db;this.fixtures=fixtures;this.temporal=temporal;this.json=json;this.runtime=runtime;this.qa=qa;this.parsers=parsers;this.audit=audit;this.artifacts=artifacts;}
    record Grant(@NotBlank String fixture,@Pattern(regexp="[0-9a-f]{40}") @NotNull String commit,@Pattern(regexp="STATIC_ONLY|TRUSTED_FIXTURE|TRUSTED_WEB|TRUSTED_QA") String executionProfile) {}
    record Start(@NotNull UUID scopeGrantId,@Pattern(regexp="STATIC_ONLY|TRUSTED_FIXTURE|TRUSTED_WEB|TRUSTED_QA") String profile) {}
    @PostMapping("/projects/{project}/scope-grants") @ResponseStatus(HttpStatus.CREATED)
    Map<String,Object> grant(@AuthenticationPrincipal Security.Identity user,@PathVariable UUID project,@Valid @RequestBody Grant grant) {
        admin(user); project(user,project);
        try { fixtures.gitDirectory(grant.fixture()); } catch(Exception denied) { throw new ResponseStatusException(HttpStatus.FORBIDDEN); }
        String profile=grant.executionProfile()==null?"STATIC_ONLY":grant.executionProfile();
        if(profile.equals("TRUSTED_QA"))authorizeQa(grant.fixture(),grant.commit());
        else if(!profile.equals("STATIC_ONLY"))authorizeRuntime(grant.fixture(),grant.commit(),profile.equals("TRUSTED_WEB"));
        UUID id=UUID.randomUUID();
        db.update("insert into scope_grants(id,tenant_id,project_id,proof_reference,state,expires_at,fixture,commit_sha,execution_profile) values (?,?,?,'OPERATOR_APPROVED_FIXTURE_ROOT','APPROVED',?,?,?,?)",
            id,user.tenant,project,java.sql.Timestamp.from(Instant.now().plusSeconds(3600)),grant.fixture(),grant.commit(),profile);
        return Map.of("id",id,"state","APPROVED","profile",profile);
    }
    @PostMapping("/projects/{project}/scans") @ResponseStatus(HttpStatus.ACCEPTED) @Transactional
    public Map<String,Object> start(@AuthenticationPrincipal Security.Identity user,@PathVariable UUID project,@Valid @RequestBody Start start,@RequestHeader("Idempotency-Key") String key) {
        admin(user); project(user,project);
        if(temporal.getIfAvailable()==null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        if(!key.matches("[A-Za-z0-9._-]{1,120}")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        db.queryForObject("select id from tenants where id=? for update",UUID.class,user.tenant);
        if(db.queryForObject("select count(*) from scan_deletions where tenant_id=? and project_id=? and request_key_hash=?",Integer.class,user.tenant,project,FixtureSandbox.hash(key))>0)throw new ResponseStatusException(HttpStatus.GONE);
        String profile=start.profile()==null?"STATIC_ONLY":start.profile();
        var previous=db.queryForList("select id,scope_grant_id,configuration->>'profile' as profile from scans where tenant_id=? and project_id=? and idempotency_key=?",user.tenant,project,key);
        if(!previous.isEmpty()) {
            if(!previous.get(0).get("scope_grant_id").equals(start.scopeGrantId()) || !profile.equals(previous.get(0).get("profile"))) throw new ResponseStatusException(HttpStatus.CONFLICT);
            return scan(user,(UUID)previous.get(0).get("id"));
        }
        Integer count=db.queryForObject("select count(*) from scope_grants where tenant_id=? and project_id=? and id=? and state='APPROVED' and expires_at>now()",Integer.class,user.tenant,project,start.scopeGrantId());
        if(count!=1) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        RuntimeFixturePolicy.Manifest manifest=null;
        QaFixturePolicy.Manifest qaManifest=null;
        if(!profile.equals("STATIC_ONLY")){
            var grant=db.queryForMap("select fixture,commit_sha,execution_profile from scope_grants where tenant_id=? and id=?",user.tenant,start.scopeGrantId());
            if(!profile.equals(grant.get("execution_profile")))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
            if(profile.equals("TRUSTED_QA"))qaManifest=authorizeQa((String)grant.get("fixture"),((String)grant.get("commit_sha")).strip());
            else manifest=authorizeRuntime((String)grant.get("fixture"),((String)grant.get("commit_sha")).strip(),profile.equals("TRUSTED_WEB"));
        }
        if(db.queryForObject("select count(*) from scans where tenant_id=? and status not in ('COMPLETED','PARTIAL','CANCELLED','FAILED')",Integer.class,user.tenant)>=db.queryForObject("select max_active_scans from tenants where id=?",Integer.class,user.tenant))
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        if(db.queryForObject("select count(*) from scans where tenant_id=?",Integer.class,user.tenant)>=db.queryForObject("select max_retained_scans from tenants where id=?",Integer.class,user.tenant))throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        UUID id=UUID.randomUUID();
        db.update("insert into scans(id,tenant_id,project_id,scope_grant_id,idempotency_key,status) values (?,?,?,?,?,'QUEUED')",id,user.tenant,project,start.scopeGrantId(),key);
        if(manifest!=null)try{
            boolean web=profile.equals("TRUSTED_WEB");var frozen=new LinkedHashMap<String,Object>(Map.of("profile",profile,"imageId",manifest.imageId(),"capability",web?"booking.web.v1":manifest.capability(),"maxWallSeconds",web?900:420,"runtimeAttempts",web?7:3,"policy",manifest.policy(),"toolVersion",manifest.toolVersion(),"sourceCommit",manifest.sourceCommit()));
            if(web){frozen.put("browserImageId",manifest.browserImageId());frozen.put("advisoryImageId",manifest.advisoryImageId());}
            db.update("update scans set configuration=configuration || ?::jsonb where id=?",json.writeValueAsString(frozen),id);
        }catch(com.fasterxml.jackson.core.JsonProcessingException invalid){throw new IllegalStateException(invalid);}
        if(qaManifest!=null)try{
            var frozen=Map.of("profile","TRUSTED_QA","imageId",qaManifest.imageId(),"proxyImageId",qaManifest.proxyImageId(),"sourceCommit",qaManifest.sourceCommit(),"policy",qaManifest.policy(),"capability",qaManifest.capability(),"runtimeAttempts",2,"maxWallSeconds",600,"toolVersion","k6/2.4.0;toxiproxy/2.13.0;jacoco/0.8.16;pitest/1.31.1;otel/1.49.0");
            db.update("update scans set configuration=configuration || ?::jsonb where id=?",json.writeValueAsString(frozen),id);
        }catch(com.fasterxml.jackson.core.JsonProcessingException invalid){throw new IllegalStateException(invalid);}
        try{var source=new LinkedHashMap<String,Object>(parsers.configuration());source.put("artifactStorageId",artifacts.identity());db.update("update scans set configuration=configuration || ?::jsonb where id=?",json.writeValueAsString(source),id);}
        catch(IllegalStateException unavailable){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);}
        catch(com.fasterxml.jackson.core.JsonProcessingException invalid){throw new IllegalStateException(invalid);}
        db.update("update scans set configuration_fingerprint=encode(sha256(convert_to(configuration::text,'UTF8')),'hex') where id=?",id);
        db.update("update scans set deadline_at=created_at+make_interval(secs=>coalesce((configuration->>'maxWallSeconds')::int,600)) where id=?",id);
        db.update("insert into scan_dispatch_outbox(tenant_id,scan_id) values (?,?)",user.tenant,id);
        audit.record(user.tenant,user.getUsername(),"SCAN_ADMITTED",id,Map.of("profile",profile));
        db.update("insert into scan_events(tenant_id,scan_id,status) values (?,?,'QUEUED')",user.tenant,id);
        return scan(user,id);
    }
    @GetMapping("/scans/{id}") Map<String,Object> scan(@AuthenticationPrincipal Security.Identity user,@PathVariable UUID id) {
        var rows=db.queryForList("select id,project_id,scope_grant_id,status,error_code,manifest_hash,configuration_fingerprint,configuration::text as configuration,created_at,deadline_at from scans where tenant_id=? and id=?",user.tenant,id);
        if(rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return rows.get(0);
    }
    @GetMapping("/projects/{project}/scans") List<Map<String,Object>> history(@AuthenticationPrincipal Security.Identity user,@PathVariable UUID project,@RequestParam(defaultValue="50")int limit,@RequestParam(required=false)UUID cursor){
        project(user,project);if(limit<1||limit>100)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return db.queryForList("select id,project_id,scope_grant_id,status,error_code,manifest_hash,configuration_fingerprint,configuration::text as configuration,created_at,deadline_at from scans where tenant_id=? and project_id=? and (?::uuid is null or (created_at,id)<(select created_at,id from scans where tenant_id=? and project_id=? and id=?)) order by created_at desc,id desc limit ?",user.tenant,project,cursor,user.tenant,project,cursor,limit);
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
        audit.record(user.tenant,user.getUsername(),"SCAN_CANCELLED",id,Map.of("operation","CANCEL_REQUESTED"));
        // Activity polls persisted cancellation; signal also stops subsequent workflow work.
        var client=temporal.getIfAvailable();
        if(client!=null) { try {
            String profile=db.queryForObject("select configuration->>'profile' from scans where id=?",String.class,id);
            if("TRUSTED_QA".equals(profile))client.newWorkflowStub(QaScanWorkflow.class,"scan-"+id).cancel();
            else if("TRUSTED_WEB".equals(profile))client.newWorkflowStub(WebScanWorkflow.class,"scan-"+id).cancel();
            else if("TRUSTED_FIXTURE".equals(profile))client.newWorkflowStub(RuntimeScanWorkflow.class,"scan-"+id).cancel();
            else client.newWorkflowStub(ScanWorkflow.class,"scan-"+id).cancel();
        }catch(RuntimeException retryLater) { /* persisted cancellation survives worker outage */ } }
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
        return Map.of("scan",scan(user,id),"findings",findings(user,id,100,null),"files",files(user,id,100,null),"counts",counts,
            "runtimeAttempts",decodeEvidence(db.queryForList("select attempt,observation::text as evidence from runtime_attempts where tenant_id=? and scan_id=? order by attempt",user.tenant,id)),
            "artifacts",db.queryForList("select id,mime,content_hash,byte_size as bytes from evidence_artifacts where tenant_id=? and scan_id=? order by id limit 100",user.tenant,id),
            "coverage",coverage(user,id),"limitations",List.of("Static support limited to documented literal-rule families; optional JS/TS/Python parser prerequisites apply","Runtime applies only when actual trusted fixture observations are present","Agent plan evidence is separate from verified findings","First 100 files/findings; use cursor endpoints for remaining rows"));
    }
    @GetMapping(value="/scans/{id}/export",params="format=markdown",produces="text/markdown")
    ResponseEntity<String> markdown(@AuthenticationPrincipal Security.Identity user,@PathVariable UUID id) {
        try {
            String report=json.writerWithDefaultPrettyPrinter().writeValueAsString(export(user,id));
            return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/markdown;charset=UTF-8"))
                .body("# ReVerse AI scan "+id+"\n\nVerification method and scope are recorded per finding. Runtime evidence applies only to its pinned trusted fixture. Export is limited to the first 100 files/findings.\n\n```json\n"+report+"\n```\n");
        }catch(com.fasterxml.jackson.core.JsonProcessingException corrupt){throw new IllegalStateException("REPORT_ENCODING_FAILED");}
    }
    @GetMapping("/scans/{id}/coverage") Map<String,Object> coverage(@AuthenticationPrincipal Security.Identity user,@PathVariable UUID id) {
        scan(user,id);
        var measured=decodeEvidence(db.queryForList("select attempt,(observation->'observation')::text as evidence,observation->>'rawArtifactId' as artifact_id,observation->>'rawArtifactHash' as artifact_hash from runtime_attempts where tenant_id=? and scan_id=? and attempt in ('QA_1','QA_2') and observation->'observation'->'coverage' is not null order by attempt",user.tenant,id));
        var indexing=decodeEvidence(db.queryForList("select base_scan_id,analyzed_files,reused_files,persisted_files,total_files,completed,metrics::text as evidence from scan_index_state where tenant_id=? and scan_id=?",user.tenant,id));
        return Map.of("staticFiles",db.queryForMap("select count(*) as discovered,count(*) filter(where evidence->>'status'='PARSED') as parsed,count(*) filter(where evidence->>'status' in ('PARSE_FAILED','INVALID_UTF8')) as parse_failed,count(*) filter(where evidence->>'status' in ('UNSUPPORTED_LANGUAGE','UNSUPPORTED_GIT_MODE')) as unsupported from scan_files where tenant_id=? and scan_id=?",user.tenant,id),
            "runtimeCoverage",Map.of("instrumentedLineBranchStatus",measured.isEmpty()?"NOT_RUN":"OBSERVED","reason",measured.isEmpty()?"No completed instrumented attempt":"JaCoCo counters for the explicitly listed QA fixture classes only","attempts",db.queryForObject("select count(*) from runtime_attempts where tenant_id=? and scan_id=?",Integer.class,user.tenant,id),
                "knownPlannedAttempts",db.queryForObject("select coalesce((configuration->>'runtimeAttempts')::int,0) from scans where tenant_id=? and id=?",Integer.class,user.tenant,id),
                "attemptKinds",db.queryForList("select attempt,case when observation->>'status'='TOOL_ERROR' then 'TOOL_ERROR' else 'OBSERVED' end as status from runtime_attempts where tenant_id=? and scan_id=? order by attempt",user.tenant,id),
                "applicableContract","Only the selected pinned fixture contracts and reported DOM rules; no universal behavioral coverage"),"qaMeasurements",measured,"indexing",indexing,"scope","Static inventory and explicit attempts; instrumented counters apply only to named classes in QA measurements");
    }
    @GetMapping("/scans/{id}/runtime-regression") Map<String,Object> regression(@AuthenticationPrincipal Security.Identity user,@PathVariable UUID id) {
        scan(user,id);var rows=decodeEvidence(db.queryForList("select id,plan::text as evidence,plan_hash from runtime_regressions where tenant_id=? and scan_id=?",user.tenant,id));
        if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return Map.of("artifact",rows.get(0),"replay","Create a new scan with the plan's exact profile, approved grant, commit and images; never execute this plan on the host");
    }
    @GetMapping("/projects/{project}/capabilities") List<Map<String,String>> capabilities(@AuthenticationPrincipal Security.Identity user,@PathVariable UUID project) {
        project(user,project); return List.of(Map.of("id","repo.inventory.v1","status","CONDITIONAL","reason","Requires an approved exact-commit local fixture and Temporal"),
            Map.of("id","java.static.literal.v1","status",temporal.getIfAvailable()==null?"BLOCKED":"CONDITIONAL","reason","Two literal-rule families only; approved fixture grant and Temporal required"),
            Map.of("id","retrieval.lexical.v1","status","CONDITIONAL","reason","Requires a completed scan with parsed source chunks"),
            Map.of("id","retrieval.hybrid.v1","status","CONDITIONAL","reason","Requires opt-in pgvector schema, local BGE-M3 and indexed vectors; quality gate remains open"),
            Map.of("id","agent.plan.v1","status","CONDITIONAL","reason","Requires explicit external-source consent, configured free provider quota and matching evidence; execution additionally requires Temporal"),
            Map.of("id","booking.quantity.v1","status",runtime.available()?"CONDITIONAL":"UNAVAILABLE","reason","Only the bundled pinned image, explicit TRUSTED_FIXTURE grant and enabled local Docker worker; no arbitrary target runtime"),
            Map.of("id","booking.web.v1","status",runtime.webAvailable()?"CONDITIONAL":"UNAVAILABLE","reason","Explicit TRUSTED_WEB grant and pinned owned browser/schema/advisory images only; generic live URLs remain unsupported"),
            Map.of("id","booking.qa.v1","status",qa.available()?"CONDITIONAL":"UNAVAILABLE","reason","Explicit TRUSTED_QA grant, pinned owned fixture/proxy and bounded private Docker network only; no production load"),
            Map.of("id","source.multilanguage.v1","status",parsers.available()?"CONDITIONAL":"UNAVAILABLE","reason","Pinned network-disabled Babel/Python tool required; declarations/imports plus narrow literal arithmetic rules only"),
            Map.of("id","source.incremental.v1","status","CONDITIONAL","reason","Same-tenant/project versioned blob reuse, 200-file durable batches, 50k file and 64 MiB chunk budgets; resolved-import impact is bounded"),
            Map.of("id","runtime.hardened.v1","status","BLOCKED","reason","No reviewed separate hardened execution worker is configured; arbitrary target code execution is disabled"));
    }
    private void project(Security.Identity user,UUID id) {if(db.queryForObject("select count(*) from projects where tenant_id=? and id=?",Integer.class,user.tenant,id)!=1)throw new ResponseStatusException(HttpStatus.NOT_FOUND);}
    private List<Map<String,Object>> decodeEvidence(List<Map<String,Object>> rows) {
        for(var row:rows)try{row.put("evidence",json.readTree((String)row.get("evidence")));}catch(com.fasterxml.jackson.core.JsonProcessingException corrupt){throw new IllegalStateException("INVALID_STORED_EVIDENCE");}
        return rows;
    }
    private void admin(Security.Identity user) {if(user.getAuthorities().stream().noneMatch(a->a.getAuthority().equals("ROLE_ADMIN")))throw new ResponseStatusException(HttpStatus.FORBIDDEN);}
    private RuntimeFixturePolicy.Manifest authorizeRuntime(String fixture,String commit,boolean web) {
        try{return web?runtime.authorizeWeb(fixture,commit):runtime.authorize(fixture,commit);}catch(IllegalArgumentException denied){throw new ResponseStatusException(HttpStatus.FORBIDDEN);}catch(IllegalStateException unavailable){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    private QaFixturePolicy.Manifest authorizeQa(String fixture,String commit){
        try{return qa.authorize(fixture,commit);}catch(IllegalArgumentException denied){throw new ResponseStatusException(HttpStatus.FORBIDDEN);}catch(IllegalStateException unavailable){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);}
    }
}
