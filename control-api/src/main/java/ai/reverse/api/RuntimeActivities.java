package ai.reverse.api;

import com.fasterxml.jackson.databind.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
class RuntimeActivities implements RuntimeScanWorkflow.Activities {
    private final JdbcTemplate db;private final ObjectMapper json;private final RuntimeFixturePolicy policy;private final FixtureSandbox sandbox;private final TransactionTemplate tx;
    RuntimeActivities(JdbcTemplate db,ObjectMapper json,RuntimeFixturePolicy policy,FixtureSandbox sandbox,org.springframework.transaction.PlatformTransactionManager manager){this.db=db;this.json=json;this.policy=policy;this.sandbox=sandbox;tx=new TransactionTemplate(manager);}
    private Map<String,Object> scope(UUID id) {
        var row=db.queryForMap("select s.tenant_id,s.status,s.configuration::text as configuration,g.fixture,g.commit_sha,g.state,g.expires_at,g.execution_profile from scans s join scope_grants g on g.id=s.scope_grant_id and g.tenant_id=s.tenant_id where s.id=?",id);
        if(!"TRUSTED_FIXTURE".equals(row.get("execution_profile")) || !"APPROVED".equals(row.get("state")) || !((java.sql.Timestamp)row.get("expires_at")).toInstant().isAfter(java.time.Instant.now()))throw new IllegalStateException("SCOPE_DENIED");
        return row;
    }
    private boolean stopped(UUID id){return db.queryForObject("select count(*) from scans s join scope_grants g on g.id=s.scope_grant_id and g.tenant_id=s.tenant_id where s.id=? and s.status not in ('CANCEL_REQUESTED','CANCELLED','COMPLETED','PARTIAL','FAILED') and g.state='APPROVED' and g.expires_at>now() and s.deadline_at>now()",Integer.class,id)!=1;}
    public void attempt(String value,String attempt) {
        UUID id=UUID.fromString(value);
        try {
            var row=scope(id);UUID tenant=(UUID)row.get("tenant_id");
            if(Set.of("CANCELLED","COMPLETED","PARTIAL","FAILED").contains(row.get("status")))return;
            if(stopped(id))throw new java.util.concurrent.CancellationException();
            if(db.queryForObject("select count(*) from runtime_attempts where tenant_id=? and scan_id=? and attempt=?",Integer.class,tenant,id,attempt)>0)return;
            var manifest=policy.authorize((String)row.get("fixture"),((String)row.get("commit_sha")).strip());
            JsonNode config=json.readTree((String)row.get("configuration"));
            if(!"TRUSTED_FIXTURE".equals(config.path("profile").asText()) || !manifest.imageId().equals(config.path("imageId").asText()))throw new IllegalStateException("FIXTURE_IMAGE_CHANGED");
            phase(id,"EXECUTING");
            var result=sandbox.run(tenant,id,attempt,manifest,()->stopped(id));
            String encoded=json.writeValueAsString(result);
            tx.executeWithoutResult(transaction->{
                var current=db.queryForMap("select status from scans where id=? for update",id);scope(id);
                if(stopped(id))return;
                db.update("insert into runtime_attempts(tenant_id,scan_id,attempt,observation) values (?,?,?,?::jsonb) on conflict do nothing",tenant,id,attempt,encoded);
            });
        }catch(Exception failure){
            if(failure instanceof FixtureSandbox.ProbeFailure tool)try{
                db.update("insert into runtime_attempts(tenant_id,scan_id,attempt,observation) select tenant_id,id,?,?::jsonb from scans where id=? and status not in ('COMPLETED','PARTIAL','FAILED','CANCELLED','CANCEL_REQUESTED') on conflict do nothing",attempt,json.writeValueAsString(tool.evidence),id);
            }catch(com.fasterxml.jackson.core.JsonProcessingException encoding){ /* safe error code below still records tool failure */ }
            String safe=failure instanceof java.util.concurrent.CancellationException?"RUNTIME_CANCELLED":failure.getMessage()!=null && Set.of("SCOPE_DENIED","FIXTURE_IMAGE_CHANGED","RUNTIME_FIXTURE_NOT_APPROVED","TRUSTED_RUNTIME_UNAVAILABLE").contains(failure.getMessage())?failure.getMessage():"RUNTIME_TOOL_FAILED";
            db.update("update scans set error_code=case when error_code in ('DEADLINE_EXCEEDED','SCOPE_REVOKED') then error_code else ? end where id=? and status not in ('COMPLETED','PARTIAL','FAILED','CANCELLED')",safe,id);
            throw io.temporal.failure.ApplicationFailure.newNonRetryableFailure("Runtime check could not complete",safe);
        }
    }
    public void verdict(String value) {
        UUID id=UUID.fromString(value);
        phase(id,"VERIFYING");
        try {
        tx.executeWithoutResult(transaction->{
            var row=db.queryForMap("select status,tenant_id from scans where id=? for update",id);
            if(stopped(id))return;
            var authorized=scope(id);UUID tenant=(UUID)row.get("tenant_id");
            var attempts=db.queryForList("select attempt,observation::text as observation from runtime_attempts where tenant_id=? and scan_id=? order by attempt",tenant,id);
            if(attempts.size()!=3)throw new IllegalStateException("RUNTIME_ATTEMPTS_INCOMPLETE");
            try {
                var observations=new LinkedHashMap<String,JsonNode>();for(var attempt:attempts)observations.put((String)attempt.get("attempt"),json.readTree((String)attempt.get("observation")));
                JsonNode first=observations.get("REPRODUCE_1").path("observation"),second=observations.get("REPRODUCE_2").path("observation"),control=observations.get("CLEAN_CONTROL").path("observation");
                if(!"PASSED".equals(control.path("verdict").asText()) || !first.equals(second))throw new IllegalStateException("RUNTIME_INCONCLUSIVE");
                if(!"VIOLATION".equals(first.path("verdict").asText()))return;
                var manifest=policy.authorize((String)authorized.get("fixture"),((String)authorized.get("commit_sha")).strip());
                var plan=Map.of("capability","booking.quantity.v1","imageId",manifest.imageId(),"commit",manifest.sourceCommit(),"profile","TRUSTED_FIXTURE","method","POST","path","/reservations","body",Map.of("quantity",-1),"expectedStatus",first.path("expectedStatus").asInt(),"expectedAvailable",first.path("beforeAvailable").asInt(),"adapter",manifest.toolVersion());
                String encodedPlan=json.writeValueAsString(new TreeMap<>(plan));UUID regression=UUID.nameUUIDFromBytes((id+":booking.quantity.v1").getBytes(java.nio.charset.StandardCharsets.UTF_8));
                db.update("insert into runtime_regressions(id,tenant_id,scan_id,plan,plan_hash) values (?,?,?,?::jsonb,?) on conflict do nothing",regression,tenant,id,encodedPlan,FixtureSandbox.hash(encodedPlan));
                var issue=Map.of("rule","BOOKING_NONPOSITIVE_QUANTITY","expected","Reject nonpositive quantity and preserve availability according to booking.quantity.v1","actual",first.toString(),"verificationMethod","RUNTIME","status","VERIFIED","oracleQuality","DOCUMENTED_CONTRACT");
                var evidence=Map.of("commit",manifest.sourceCommit(),"issue",issue,"attempts",observations,"regressionArtifactId",regression,"scope","TRUSTED_FIXTURE_ONLY","severity","MEDIUM","limitations","Owned synthetic fixture and pinned configuration only; source root cause and other applications are not established");
                db.update("insert into findings(id,tenant_id,scan_id,fingerprint,evidence) values (?,?,?,?,?::jsonb) on conflict do nothing",UUID.randomUUID(),tenant,id,FixtureSandbox.hash(encodedPlan),json.writeValueAsString(evidence));
            }catch(com.fasterxml.jackson.core.JsonProcessingException corrupt){throw new IllegalStateException("INVALID_RUNTIME_EVIDENCE");}
        });
        }catch(RuntimeException failure){
            db.update("update scans set error_code='RUNTIME_INCONCLUSIVE' where id=? and status not in ('COMPLETED','PARTIAL','FAILED','CANCELLED')",id);
            throw io.temporal.failure.ApplicationFailure.newNonRetryableFailure("Runtime evidence inconclusive","RUNTIME_INCONCLUSIVE");
        }
    }
    public void cleanup(String value) {
        UUID id=UUID.fromString(value);
        phase(id,"CLEANING");
        db.update("update scans set error_code=coalesce(error_code,'RUNTIME_INCOMPLETE') where id=? and status='CLEANING' and (select count(*) from runtime_attempts where scan_id=?)<case when configuration->>'profile'='TRUSTED_WEB' then 7 when configuration->>'profile'='TRUSTED_QA' then 2 else 3 end",id,id);
        try{sandbox.cleanupScan(id);}catch(Exception unavailable){throw io.temporal.failure.ApplicationFailure.newFailure("Fixture cleanup pending","RUNTIME_CLEANUP_PENDING");}
    }
    private void phase(UUID id,String phase) {
        tx.executeWithoutResult(transaction->{
            var changed=db.queryForList("update scans set status=? where id=? and status<>? and status not in ('CANCEL_REQUESTED','CANCELLED','COMPLETED','PARTIAL','FAILED') returning tenant_id",phase,id,phase);
            if(!changed.isEmpty())db.update("insert into scan_events(tenant_id,scan_id,status) values (?,?,?)",changed.get(0).get("tenant_id"),id,phase);
        });
    }
}
