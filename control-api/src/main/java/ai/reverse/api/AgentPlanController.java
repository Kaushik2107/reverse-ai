package ai.reverse.api;
import ai.reverse.domain.AgentPlan;
import ai.reverse.gateway.QuotaModelRouter;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/scans/{id}/agent-plan")
class AgentPlanController {
    private final JdbcTemplate db;private final CodeRetrieval retrieval;private final ConfiguredModels models;private final ObjectMapper json;
    AgentPlanController(JdbcTemplate db,CodeRetrieval retrieval,ConfiguredModels models,ObjectMapper json){this.db=db;this.retrieval=retrieval;this.models=models;this.json=json;}
    @org.springframework.beans.factory.annotation.Autowired org.springframework.beans.factory.ObjectProvider<io.temporal.client.WorkflowClient> temporal;
    record Request(@NotBlank @Size(max=1000) String query,@jakarta.validation.constraints.Pattern(regexp="LEXICAL|HYBRID") String retrievalMode) {}
    @PostMapping("/{plan}/cancel") Map<String,Object> cancel(@AuthenticationPrincipal Security.Identity user,@PathVariable UUID id,@PathVariable UUID plan,@RequestHeader("Idempotency-Key") String key) {
        if(user.getAuthorities().stream().noneMatch(a->a.getAuthority().equals("ROLE_ADMIN")))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if(!key.matches("[A-Za-z0-9._-]{1,120}"))throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        read(user,id,plan);
        db.update("update agent_plans set execution_status='CANCEL_REQUESTED' where tenant_id=? and id=? and execution_status not in ('COMPLETED','FAILED','CANCELLED')",user.tenant,plan);
        var client=temporal.getIfAvailable();if(client!=null)try{client.newWorkflowStub(AgentWorkflow.class,"plan-"+plan).cancel();}catch(RuntimeException absent){ /* reconciliation starts the persisted cancellation intent */ }
        return read(user,id,plan);
    }
    @GetMapping("/{plan}") Map<String,Object> read(@AuthenticationPrincipal Security.Identity user,@PathVariable UUID id,@PathVariable UUID plan) {
        var rows=db.queryForList("select id,provider,model,plan::text as plan,grounding_metadata::text as grounding_metadata,execution_status from agent_plans where tenant_id=? and scan_id=? and id=?",user.tenant,id,plan);
        if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return Map.of("plan",rows.get(0),"tasks",db.queryForList("select task_id,status,result::text as result from agent_tasks where tenant_id=? and plan_id=? order by task_id",user.tenant,plan));
    }
    @PostMapping("/{plan}/execute") @ResponseStatus(HttpStatus.ACCEPTED) @org.springframework.transaction.annotation.Transactional
    public Map<String,Object> execute(@AuthenticationPrincipal Security.Identity user,@PathVariable UUID id,@PathVariable UUID plan,@RequestHeader("Idempotency-Key") String key) {
        if(user.getAuthorities().stream().noneMatch(a->a.getAuthority().equals("ROLE_ADMIN")))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if(!key.matches("[A-Za-z0-9._-]{1,120}"))throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var scans=db.queryForList("select id from scans where tenant_id=? and id=? for update",user.tenant,id);if(scans.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        db.queryForObject("select id from tenants where id=? for update",UUID.class,user.tenant);
        read(user,id,plan);if(temporal.getIfAvailable()==null)throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        var status=db.queryForObject("select execution_status from agent_plans where tenant_id=? and id=? for update",String.class,user.tenant,plan);
        if("NOT_EXECUTED".equals(status)&&db.queryForObject("select count(*) from agent_plans where tenant_id=? and execution_status in ('QUEUED','RUNNING','CANCEL_REQUESTED')",Integer.class,user.tenant)>=2)throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        db.update("update agent_plans set execution_status='QUEUED' where tenant_id=? and id=? and execution_status='NOT_EXECUTED'",user.tenant,plan);
        return read(user,id,plan);
    }
    @PostMapping Map<String,Object> propose(@AuthenticationPrincipal Security.Identity user,@PathVariable UUID id,@Valid @RequestBody Request request) {
        if(user.getAuthorities().stream().noneMatch(a->a.getAuthority().equals("ROLE_ADMIN")))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var scans=db.queryForList("select s.status,p.model_data_consent from scans s join projects p on p.id=s.project_id and p.tenant_id=s.tenant_id where s.tenant_id=? and s.id=?",user.tenant,id);
        if(scans.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if(!"EXTERNAL_ALLOWED".equals(scans.get(0).get("model_data_consent")))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if(!Set.of("COMPLETED","PARTIAL").contains(scans.get(0).get("status")))throw new ResponseStatusException(HttpStatus.CONFLICT);
        if(db.queryForObject("select count(*) from agent_plans where tenant_id=? and scan_id=?",Integer.class,user.tenant,id)>=100)throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        String requestedMode=request.retrievalMode()==null?"LEXICAL":request.retrievalMode();Map<String,Object> context;
        try{context=retrieval.retrieve(user.tenant,id,request.query(),5,6000,requestedMode,true);}
        catch(IllegalStateException unavailable){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);}
        if(requestedMode.equals("HYBRID") && !"HYBRID_RRF".equals(context.get("mode")))throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        @SuppressWarnings("unchecked") var results=(List<Map<String,Object>>)context.get("results");
        if(results.isEmpty())throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,"PLAN_NO_EVIDENCE");
        Set<UUID> allowed=new HashSet<>();for(var row:results)allowed.add((UUID)row.get("id"));
        String task="Propose a bounded static investigation plan for the supplied evidence. Return JSON with hypothesis:string and tasks:array. Each task has id:string, role:INVESTIGATION or VERIFICATION, capability:retrieval.lexical.v1 or java.static.literal.v1, dependencies:array of task IDs, query:string, evidenceIds:array using only UUIDs in allowedChunkIds (not graph node IDs), maxTokens:integer 1..2000, wallSeconds:integer 1..60. Maximum 4 tasks, aggregate 6000 tokens and 180 seconds. Do not include commands or additional fields. The plan is a hypothesis, never a verified finding.";
        try {
            String payload=json.writeValueAsString(Map.of("sourceEvidence",context,"allowedChunkIds",allowed.stream().map(UUID::toString).sorted().toList()));
            var answer=models.complete(task,payload,true,true);
            AgentPlan plan=json.readValue(answer.text(),AgentPlan.class);var ordered=plan.validateAndOrder(allowed);
            UUID planId=UUID.randomUUID();
            var grounding=Map.of("retrievalMode",context.get("mode"),"retrievalCoverage",context.get("sourceCoverage"),"promptVersion","supervisor-static-v1","taskHash",hash(task),"contextHash",hash(payload),"evidenceCount",allowed.size(),"sourceCommit",context.get("commit"));
            db.update("insert into agent_plans(id,tenant_id,scan_id,provider,model,plan,grounding_metadata) values (?,?,?,?,?,?::jsonb,?::jsonb)",planId,user.tenant,id,answer.provider(),answer.model(),json.writeValueAsString(plan),json.writeValueAsString(grounding));
            return Map.of("id",planId,"provider",answer.provider(),"model",answer.model(),"plan",plan,"grounding",grounding,"validatedOrder",ordered.stream().map(AgentPlan.Task::id).toList(),"executionStatus","NOT_EXECUTED");
        }catch(QuotaModelRouter.Unavailable unavailable){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,unavailable.getMessage());}
        catch(com.fasterxml.jackson.core.JsonProcessingException invalid){throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,"PLAN_JSON_INVALID");}
        catch(IllegalArgumentException invalid){throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,"PLAN_POLICY_REJECTED");}
    }
    private static String hash(String value) {
        try{return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException unavailable){throw new IllegalStateException(unavailable);}
    }
}
