package ai.reverse.api;
import ai.reverse.domain.AgentPlan;
import ai.reverse.intelligence.PinnedSourceReader;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
class AgentActivities implements AgentWorkflow.Activities {
    private final JdbcTemplate db;private final ObjectMapper json;private final CodeRetrieval retrieval;private final FixturePolicy fixtures;private final org.springframework.transaction.support.TransactionTemplate tx;
    AgentActivities(JdbcTemplate db,ObjectMapper json,CodeRetrieval retrieval,FixturePolicy fixtures,org.springframework.transaction.PlatformTransactionManager manager){this.db=db;this.json=json;this.retrieval=retrieval;this.fixtures=fixtures;tx=new org.springframework.transaction.support.TransactionTemplate(manager);}
    public AgentPlan load(String value) {
        UUID id=UUID.fromString(value);var row=db.queryForMap("select tenant_id,scan_id,plan::text as plan from agent_plans where id=?",id);
        try {
            var plan=json.readValue((String)row.get("plan"),AgentPlan.class);
            if(plan.tasks()==null || plan.tasks().size()>8)throw new IllegalArgumentException("PLAN_BUDGET");
            var evidence=new HashSet<UUID>();
            for(var task:plan.tasks()) {
                if(task==null || task.evidenceIds()==null || task.evidenceIds().size()>20)throw new IllegalArgumentException("EVIDENCE_BUDGET");
                for(UUID reference:task.evidenceIds()) if(reference!=null && db.queryForObject("select count(*) from code_chunks where tenant_id=? and scan_id=? and id=?",Integer.class,row.get("tenant_id"),row.get("scan_id"),reference)==1)evidence.add(reference);
            }
            plan.validateAndOrder(evidence);return plan;
        }catch(Exception invalid){throw io.temporal.failure.ApplicationFailure.newNonRetryableFailure("Plan validation failed","INVALID_PLAN");}
    }
    public boolean task(String value,String taskId) {
        UUID id=UUID.fromString(value);AgentPlan plan=load(value);
        var task=plan.tasks().stream().filter(t->t.id().equals(taskId)).findFirst().orElseThrow();
        var row=db.queryForMap("select p.tenant_id,p.scan_id,p.execution_status,g.fixture,g.commit_sha,g.state,g.expires_at from agent_plans p join scans s on s.id=p.scan_id and s.tenant_id=p.tenant_id join scope_grants g on g.id=s.scope_grant_id and g.tenant_id=s.tenant_id where p.id=?",id);
        if(!"APPROVED".equals(row.get("state"))||!((java.sql.Timestamp)row.get("expires_at")).toInstant().isAfter(java.time.Instant.now()))throw io.temporal.failure.ApplicationFailure.newNonRetryableFailure("Scope denied","SCOPE_DENIED");
        UUID tenant=(UUID)row.get("tenant_id"),scan=(UUID)row.get("scan_id");
        if("CANCEL_REQUESTED".equals(row.get("execution_status")))return false;
        var prior=db.queryForList("select status from agent_tasks where tenant_id=? and plan_id=? and task_id=?",tenant,id,taskId);
        if(!prior.isEmpty())return "SUCCEEDED".equals(prior.get(0).get("status"));
        try {
            long deadline=System.nanoTime()+java.time.Duration.ofSeconds(task.wallSeconds()).toNanos();
            Map<String,Object> result;
            if(task.capability().equals("retrieval.lexical.v1")) result=retrieval.retrieve(tenant,scan,task.query(),5,Math.min(task.maxTokens()*2,4000),false);
            else if(task.capability().equals("java.static.literal.v1")) {
                var snapshot=new PinnedSourceReader().inspect(fixtures.gitDirectory((String)row.get("fixture")),((String)row.get("commit_sha")).strip(),new PinnedSourceReader.Limits(10000,268435456,2097152),()->System.nanoTime()>deadline || "CANCEL_REQUESTED".equals(db.queryForObject("select execution_status from agent_plans where id=?",String.class,id)));
                Set<String> paths=new HashSet<>();
                for(UUID evidence:task.evidenceIds())paths.add(db.queryForObject("select path from code_chunks where tenant_id=? and scan_id=? and id=?",String.class,tenant,scan,evidence));
                var observations=snapshot.files().stream().filter(f->paths.contains(f.path())).flatMap(file->file.issues().stream().map(issue->Map.of("path",file.path(),"commit",snapshot.commit(),"issue",issue))).toList();
                result=Map.of("verificationMethod","STATIC","observations",observations,"runtimeExecuted",false);
            } else throw new IllegalArgumentException("CAPABILITY_DENIED");
            String encoded=json.writeValueAsString(result);
            return Boolean.TRUE.equals(tx.execute(transaction->{
                String state=db.queryForObject("select execution_status from agent_plans where id=? for update",String.class,id);
                if(System.nanoTime()>deadline || Set.of("CANCEL_REQUESTED","CANCELLED","FAILED","COMPLETED").contains(state))return false;
                int written=db.update("insert into agent_tasks(tenant_id,plan_id,task_id,status,result) select ?,?,?,'SUCCEEDED',?::jsonb where exists(select 1 from scans s join scope_grants g on g.tenant_id=s.tenant_id and g.id=s.scope_grant_id where s.tenant_id=? and s.id=? and g.state='APPROVED' and g.expires_at>now()) on conflict do nothing",tenant,id,taskId,encoded,tenant,scan);
                return written==1 || db.queryForObject("select count(*) from agent_tasks where tenant_id=? and plan_id=? and task_id=? and status='SUCCEEDED'",Integer.class,tenant,id,taskId)==1;
            }));
        } catch(Exception failure) {
            db.update("insert into agent_tasks(tenant_id,plan_id,task_id,status,result) values (?,?,?,'FAILED','{\"reason\":\"CAPABILITY_EXECUTION_FAILED\"}') on conflict do nothing",tenant,id,taskId);return false;
        }
    }
    public String terminal(String value,String status) {
        if(!Set.of("COMPLETED","FAILED","CANCELLED").contains(status))throw new IllegalArgumentException();
        UUID id=UUID.fromString(value);
        return tx.execute(transaction->{
        var row=db.queryForMap("select tenant_id,execution_status,plan::text as plan from agent_plans where id=? for update",id);
        String actual="CANCEL_REQUESTED".equals(row.get("execution_status"))?"CANCELLED":status;
        if(Set.of("COMPLETED","FAILED","CANCELLED").contains(row.get("execution_status")))return (String)row.get("execution_status");
        if(!"COMPLETED".equals(actual))try {
            var plan=json.readValue((String)row.get("plan"),AgentPlan.class);
            if(plan.tasks()!=null && plan.tasks().size()<=8)for(var task:plan.tasks())if(task!=null && task.id()!=null && task.id().matches("[A-Za-z0-9_-]{1,64}"))
                db.update("insert into agent_tasks(tenant_id,plan_id,task_id,status,result) values (?,?,?,'SKIPPED',?::jsonb) on conflict do nothing",row.get("tenant_id"),id,task.id(),json.writeValueAsString(Map.of("reason",actual.equals("CANCELLED")?"USER_CANCELLED":"DEPENDENCY_OR_POLICY_FAILED")));
        }catch(com.fasterxml.jackson.core.JsonProcessingException invalid){ /* invalid plan remains failed, never dispatched */ }
        db.update("update agent_plans set execution_status=? where id=? and execution_status not in ('COMPLETED','FAILED','CANCELLED')",actual,id);
        return db.queryForObject("select execution_status from agent_plans where id=?",String.class,id);
        });
    }
}
