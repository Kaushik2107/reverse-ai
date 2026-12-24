package ai.reverse.api;

import com.fasterxml.jackson.databind.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
class QaActivities implements QaScanWorkflow.Activities {
    private final JdbcTemplate db;private final ObjectMapper json;private final QaFixturePolicy policy;private final QaFixtureSandbox sandbox;private final TransactionTemplate tx;
    QaActivities(JdbcTemplate db,ObjectMapper json,QaFixturePolicy policy,QaFixtureSandbox sandbox,org.springframework.transaction.PlatformTransactionManager manager){this.db=db;this.json=json;this.policy=policy;this.sandbox=sandbox;tx=new TransactionTemplate(manager);}
    private Map<String,Object> scope(UUID id){
        var row=db.queryForMap("select s.tenant_id,s.configuration::text as configuration,g.fixture,g.commit_sha,g.state,g.expires_at,g.execution_profile from scans s join scope_grants g on g.id=s.scope_grant_id and g.tenant_id=s.tenant_id where s.id=?",id);
        if(!"TRUSTED_QA".equals(row.get("execution_profile")) || !"APPROVED".equals(row.get("state")) || !((java.sql.Timestamp)row.get("expires_at")).toInstant().isAfter(java.time.Instant.now()))throw new IllegalStateException("SCOPE_DENIED");
        return row;
    }
    private boolean stopped(UUID id){return db.queryForObject("select count(*) from scans s join scope_grants g on g.id=s.scope_grant_id and g.tenant_id=s.tenant_id where s.id=? and s.status not in ('CANCEL_REQUESTED','CANCELLED','COMPLETED','PARTIAL','FAILED') and g.state='APPROVED' and g.expires_at>now()",Integer.class,id)!=1;}
    public void qaAttempt(String value,String attempt){
        UUID id=UUID.fromString(value);
        try {
            if(!Set.of("QA_1","QA_2").contains(attempt))throw new IllegalArgumentException("CAPABILITY_DENIED");
            var row=scope(id);UUID tenant=(UUID)row.get("tenant_id");if(stopped(id))throw new java.util.concurrent.CancellationException();
            if(db.queryForObject("select count(*) from runtime_attempts where tenant_id=? and scan_id=? and attempt=?",Integer.class,tenant,id,attempt)>0)return;
            var manifest=policy.authorize((String)row.get("fixture"),((String)row.get("commit_sha")).strip());var config=json.readTree((String)row.get("configuration"));
            if(!"TRUSTED_QA".equals(config.path("profile").asText()) || !manifest.imageId().equals(config.path("imageId").asText()) || !manifest.proxyImageId().equals(config.path("proxyImageId").asText()))throw new IllegalStateException("QA_IMAGE_CHANGED");
            phase(id,"EXECUTING");var result=sandbox.run(tenant,id,attempt,manifest,()->stopped(id));
            JsonNode raw=(JsonNode)result.get("observation");var summary=QaMeasurements.parse(raw);
            tx.executeWithoutResult(transaction->{
                db.queryForMap("select status from scans where id=? for update",id);scope(id);if(stopped(id))return;
                try {
                    String expected=db.queryForObject("select evidence->>'sha256' from scan_files where tenant_id=? and scan_id=? and path='src/main/resources/qa-contract.json'",String.class,tenant,id);
                    if(!raw.path("oracleHash").asText().equals(expected))throw new IllegalStateException("QA_ORACLE_CHANGED");
                    byte[] data=json.writeValueAsBytes(raw);if(data.length>1048576)throw new IllegalArgumentException("ARTIFACT_BUDGET");
                    String hash=FixtureSandbox.hash(data);UUID artifact=UUID.nameUUIDFromBytes((tenant+":"+id+":"+hash).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    db.update("insert into evidence_artifacts(id,tenant_id,scan_id,mime,content_hash,data) values (?,?,?,'application/json',?,?) on conflict do nothing",artifact,tenant,id,hash,data);
                    var stored=new LinkedHashMap<String,Object>(result);stored.put("observation",summary);stored.put("rawArtifactId",artifact);stored.put("rawArtifactHash",hash);stored.put("oracleHash",expected);
                    db.update("insert into runtime_attempts(tenant_id,scan_id,attempt,observation) values (?,?,?,?::jsonb) on conflict do nothing",tenant,id,attempt,json.writeValueAsString(stored));
                }catch(com.fasterxml.jackson.core.JsonProcessingException invalid){throw new IllegalStateException("INVALID_QA_ENCODING");}
            });
        }catch(Exception failed){
            if(failed instanceof FixtureSandbox.ProbeFailure tool)try{db.update("insert into runtime_attempts(tenant_id,scan_id,attempt,observation) select tenant_id,id,?,?::jsonb from scans where id=? and status not in ('COMPLETED','PARTIAL','FAILED','CANCELLED','CANCEL_REQUESTED') on conflict do nothing",attempt,json.writeValueAsString(tool.evidence),id);}catch(com.fasterxml.jackson.core.JsonProcessingException ignored){}
            String safe=failed instanceof java.util.concurrent.CancellationException?"QA_SCOPE_OR_CANCELLED":failed.getMessage()!=null&&Set.of("SCOPE_DENIED","QA_IMAGE_CHANGED","QA_ORACLE_CHANGED","TRUSTED_QA_UNAVAILABLE").contains(failed.getMessage())?failed.getMessage():"QA_TOOL_FAILED";
            db.update("update scans set error_code=? where id=? and status not in ('COMPLETED','PARTIAL','FAILED','CANCELLED')",safe,id);
            throw io.temporal.failure.ApplicationFailure.newNonRetryableFailure("Owned QA attempt incomplete",safe);
        }
    }
    public void qaVerdict(String value){
        UUID id=UUID.fromString(value);phase(id,"VERIFYING");
        try{tx.executeWithoutResult(transaction->{
            db.queryForMap("select status from scans where id=? for update",id);var row=scope(id);if(stopped(id))return;UUID tenant=(UUID)row.get("tenant_id");
            var observations=db.queryForList("select observation::text as evidence from runtime_attempts where tenant_id=? and scan_id=? and attempt in ('QA_1','QA_2') order by attempt",tenant,id);
            if(observations.size()!=2)throw new IllegalStateException("QA_INCOMPLETE");
            try{
                for(var observation:observations)if(!json.readTree((String)observation.get("evidence")).path("observation").path("contractMet").asBoolean())throw new IllegalStateException("QA_CONTRACT_NOT_MET");
                var manifest=policy.authorize((String)row.get("fixture"),((String)row.get("commit_sha")).strip());
                var plan=new TreeMap<String,Object>(Map.of("profile","TRUSTED_QA","commit",manifest.sourceCommit(),"imageId",manifest.imageId(),"proxyImageId",manifest.proxyImageId(),"capability","booking.qa.v1","attempts",2,"scope","Owned synthetic fixture only"));
                String encoded=json.writeValueAsString(plan);UUID regression=UUID.nameUUIDFromBytes((id+":booking.qa.v1").getBytes(java.nio.charset.StandardCharsets.UTF_8));
                db.update("insert into runtime_regressions(id,tenant_id,scan_id,plan,plan_hash) values (?,?,?,?::jsonb,?) on conflict do nothing",regression,tenant,id,encoded,FixtureSandbox.hash(encoded));
                // Passing measurements are observations, not fabricated findings. Failed measurements
                // stay inconclusive for defect verification until a suitable repeat/control oracle exists.
            }catch(com.fasterxml.jackson.core.JsonProcessingException invalid){throw new IllegalStateException("INVALID_QA_ENCODING");}
        });}catch(RuntimeException failed){
            db.update("update scans set error_code='QA_INCONCLUSIVE' where id=? and status not in ('COMPLETED','PARTIAL','FAILED','CANCELLED')",id);
            throw io.temporal.failure.ApplicationFailure.newNonRetryableFailure("Owned QA evidence incomplete or contract not met","QA_INCONCLUSIVE");
        }
    }
    private void phase(UUID id,String phase){tx.executeWithoutResult(transaction->{var changed=db.queryForList("update scans set status=? where id=? and status<>? and status not in ('CANCEL_REQUESTED','CANCELLED','COMPLETED','PARTIAL','FAILED') returning tenant_id",phase,id,phase);if(!changed.isEmpty())db.update("insert into scan_events(tenant_id,scan_id,status) values (?,?,?)",changed.get(0).get("tenant_id"),id,phase);});}
}
