package ai.reverse.api;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
class WebActivities implements WebScanWorkflow.Activities {
    private final JdbcTemplate db;private final ObjectMapper json;private final RuntimeFixturePolicy policy;private final WebFixtureSandbox sandbox;private final TransactionTemplate tx;
    WebActivities(JdbcTemplate db,ObjectMapper json,RuntimeFixturePolicy policy,WebFixtureSandbox sandbox,org.springframework.transaction.PlatformTransactionManager manager){this.db=db;this.json=json;this.policy=policy;this.sandbox=sandbox;tx=new TransactionTemplate(manager);}
    private Map<String,Object> scope(UUID id){
        var row=db.queryForMap("select s.tenant_id,s.status,s.configuration::text as configuration,g.fixture,g.commit_sha,g.state,g.expires_at,g.execution_profile from scans s join scope_grants g on g.id=s.scope_grant_id and g.tenant_id=s.tenant_id where s.id=?",id);
        if(!"TRUSTED_WEB".equals(row.get("execution_profile")) || !"APPROVED".equals(row.get("state")) || !((java.sql.Timestamp)row.get("expires_at")).toInstant().isAfter(java.time.Instant.now()))throw new IllegalStateException("SCOPE_DENIED");
        return row;
    }
    private boolean stopped(UUID id){return db.queryForObject("select count(*) from scans s join scope_grants g on g.id=s.scope_grant_id and g.tenant_id=s.tenant_id where s.id=? and s.status not in ('CANCEL_REQUESTED','CANCELLED','COMPLETED','PARTIAL','FAILED') and g.state='APPROVED' and g.expires_at>now()",Integer.class,id)!=1;}
    public void webAttempt(String value,String attempt){
        UUID id=UUID.fromString(value);
        try{
            if(!WebFixtureSandbox.ATTEMPTS.contains(attempt))throw new IllegalArgumentException("CAPABILITY_DENIED");
            var row=scope(id);UUID tenant=(UUID)row.get("tenant_id");if(stopped(id))throw new java.util.concurrent.CancellationException();
            if(db.queryForObject("select count(*) from runtime_attempts where tenant_id=? and scan_id=? and attempt=?",Integer.class,tenant,id,attempt)>0)return;
            var manifest=policy.authorizeWeb((String)row.get("fixture"),((String)row.get("commit_sha")).strip());
            var config=json.readTree((String)row.get("configuration"));
            if(!"TRUSTED_WEB".equals(config.path("profile").asText()) || !manifest.imageId().equals(config.path("imageId").asText()) || !manifest.browserImageId().equals(config.path("browserImageId").asText()) || !manifest.advisoryImageId().equals(config.path("advisoryImageId").asText()))throw new IllegalStateException("FIXTURE_IMAGE_CHANGED");
            phase(id,"EXECUTING");var result=sandbox.run(tenant,id,attempt,manifest,()->stopped(id));
            tx.executeWithoutResult(transaction->{
                db.queryForMap("select status from scans where id=? for update",id);scope(id);if(stopped(id))return;
                try{
                    JsonNode observed=(JsonNode)result.get("observation");
                    if(attempt.startsWith("WEB_")){
                        var screenshot=(ObjectNode)observed.path("screenshot");
                        if(screenshot.has("base64")){
                            byte[] bytes=Base64.getDecoder().decode(screenshot.path("base64").asText());
                            if(bytes.length>24576 || bytes.length<8 || !Arrays.equals(Arrays.copyOf(bytes,8),new byte[]{(byte)137,80,78,71,13,10,26,10}) || !FixtureSandbox.hash(bytes).equals(screenshot.path("sha256").asText()))throw new IllegalStateException("INVALID_SCREENSHOT");
                            UUID artifact=artifact(tenant,id,"image/png",bytes);screenshot.remove("base64");screenshot.put("artifactId",artifact.toString());
                        }
                    }
                    if(attempt.startsWith("SCHEMA_")){
                        String expected=db.queryForObject("select evidence->>'sha256' from scan_files where tenant_id=? and scan_id=? and path='src/main/resources/state-schema.json'",String.class,tenant,id);
                        if(!observed.path("schemaHash").asText().equals(expected))throw new IllegalStateException("SCHEMA_ORACLE_CHANGED");
                    }
                    if(attempt.equals("DEPENDENCIES")){
                        var node=(ObjectNode)observed;
                        node.put("reportArtifactId",artifact(tenant,id,"application/json",json.writeValueAsBytes(node.path("report"))).toString());
                        node.put("sbomArtifactId",artifact(tenant,id,"application/json",json.writeValueAsBytes(node.path("sbom"))).toString());
                        var matches=json.createArrayNode();int total=0;
                        for(var section:node.path("report").path("Results"))for(var vulnerability:section.path("Vulnerabilities")){
                            total++;if(matches.size()<100)matches.add(vulnerability);
                        }
                        node.set("vulnerabilities",matches);node.put("totalAdvisoryMatches",total);node.put("truncated",total>100);node.remove(List.of("report","sbom"));
                    }
                    db.update("insert into runtime_attempts(tenant_id,scan_id,attempt,observation) values (?,?,?,?::jsonb) on conflict do nothing",tenant,id,attempt,json.writeValueAsString(result));
                }catch(com.fasterxml.jackson.core.JsonProcessingException invalid){throw new IllegalStateException("INVALID_TOOL_ENCODING");}
            });
        }catch(Exception failure){
            if(failure instanceof FixtureSandbox.ProbeFailure tool)try{db.update("insert into runtime_attempts(tenant_id,scan_id,attempt,observation) select tenant_id,id,?,?::jsonb from scans where id=? and status not in ('COMPLETED','PARTIAL','FAILED','CANCELLED','CANCEL_REQUESTED') on conflict do nothing",attempt,json.writeValueAsString(tool.evidence),id);}catch(com.fasterxml.jackson.core.JsonProcessingException ignored){}
            String safe=failure instanceof java.util.concurrent.CancellationException?"WEB_SCOPE_OR_CANCELLED":failure.getMessage()!=null&&Set.of("SCOPE_DENIED","FIXTURE_IMAGE_CHANGED","SCHEMA_ORACLE_CHANGED","TRUSTED_WEB_UNAVAILABLE").contains(failure.getMessage())?failure.getMessage():"WEB_TOOL_FAILED";
            db.update("update scans set error_code=? where id=? and status not in ('COMPLETED','PARTIAL','FAILED','CANCELLED')",safe,id);
            throw io.temporal.failure.ApplicationFailure.newNonRetryableFailure("Owned web QA could not complete",safe);
        }
    }
    private UUID artifact(UUID tenant,UUID scan,String mime,byte[] bytes){
        if(bytes.length>1048576)throw new IllegalArgumentException("ARTIFACT_BUDGET");String hash=FixtureSandbox.hash(bytes);UUID id=UUID.nameUUIDFromBytes((tenant+":"+scan+":"+hash).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        db.update("insert into evidence_artifacts(id,tenant_id,scan_id,mime,content_hash,data) values (?,?,?,?,?,?) on conflict do nothing",id,tenant,scan,mime,hash,bytes);return id;
    }
    public void webVerdict(String value){
        UUID id=UUID.fromString(value);phase(id,"VERIFYING");
        try{tx.executeWithoutResult(transaction->{
            db.queryForMap("select status from scans where id=? for update",id);var row=scope(id);if(stopped(id))return;UUID tenant=(UUID)row.get("tenant_id");
            try{
                var rows=db.queryForList("select attempt,observation::text as observation from runtime_attempts where tenant_id=? and scan_id=?",tenant,id);
                if(rows.size()!=7)throw new IllegalStateException("WEB_ATTEMPTS_INCOMPLETE");
                var observations=new LinkedHashMap<String,JsonNode>();for(var entry:rows)observations.put((String)entry.get("attempt"),json.readTree((String)entry.get("observation")));
                JsonNode first=observations.get("WEB_1").path("observation"),second=observations.get("WEB_2").path("observation"),control=observations.get("WEB_CONTROL").path("observation");
                JsonNode schemaFirst=observations.get("SCHEMA_1").path("observation"),schemaSecond=observations.get("SCHEMA_2").path("observation"),schemaControl=observations.get("SCHEMA_CONTROL").path("observation");
                if(!"PASSED".equals(control.path("navigation").path("verdict").asText()) || control.path("accessibility").path("totalViolations").asInt()!=0 || !"PASSED".equals(schemaControl.path("verdict").asText())
                    || !first.path("navigation").equals(second.path("navigation")) || !schemaFirst.equals(schemaSecond))throw new IllegalStateException("WEB_INCONCLUSIVE");
                var manifest=policy.authorizeWeb((String)row.get("fixture"),((String)row.get("commit_sha")).strip());
                var plan=Map.of("profile","TRUSTED_WEB","commit",manifest.sourceCommit(),"imageId",manifest.imageId(),"browserImageId",manifest.browserImageId(),"advisoryImageId",manifest.advisoryImageId(),"webOracleHash",first.path("contractHash").asText(),"schemaOracleHash",schemaFirst.path("schemaHash").asText(),"capabilities",List.of("ui.workflow.v1","ui.accessibility.v1","api.schema.v1","repo.dependencies.v1","live.passive.owned.v1"));
                String encoded=json.writer().with(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).writeValueAsString(plan);UUID regression=UUID.nameUUIDFromBytes((id+":booking.web.v1").getBytes(java.nio.charset.StandardCharsets.UTF_8));
                db.update("insert into runtime_regressions(id,tenant_id,scan_id,plan,plan_hash) values (?,?,?,?::jsonb,?) on conflict do nothing",regression,tenant,id,encoded,FixtureSandbox.hash(encoded));
                if("VIOLATION".equals(first.path("navigation").path("verdict").asText()))finding(tenant,id,manifest,"UI_NAVIGATION_CONTRACT","RUNTIME","VERIFIED","DOCUMENTED_CONTRACT","MEDIUM",first.path("navigation"),Map.of("first",first,"second",second,"control",control),regression);
                Set<String> repeated=new HashSet<>();for(var rule:second.path("accessibility").path("violations"))repeated.add(rule.path("id").asText());
                for(var rule:first.path("accessibility").path("violations"))if(repeated.contains(rule.path("id").asText()))finding(tenant,id,manifest,"AXE_"+rule.path("id").asText(),"AXE","VERIFIED","AXE_RULE_ON_OBSERVED_DOM","MEDIUM",rule,Map.of("first",first,"second",second,"control",control),regression);
                if("VIOLATION".equals(schemaFirst.path("verdict").asText()))finding(tenant,id,manifest,"API_RESPONSE_SCHEMA","RUNTIME","VERIFIED","DOCUMENTED_JSON_SCHEMA","MEDIUM",schemaFirst,Map.of("first",schemaFirst,"second",schemaSecond,"control",schemaControl),regression);
                JsonNode dependency=observations.get("DEPENDENCIES").path("observation");
                ObjectNode dependencySummary=((ObjectNode)dependency).deepCopy();dependencySummary.remove("vulnerabilities");
                for(var match:dependency.path("vulnerabilities")){
                    String key=match.path("VulnerabilityID").asText()+":"+match.path("PkgName").asText()+":"+match.path("InstalledVersion").asText();
                    if(key.length()>500)throw new IllegalStateException("ADVISORY_BUDGET");String severity=match.path("Severity").asText();if(!Set.of("LOW","MEDIUM","HIGH","CRITICAL").contains(severity))severity="UNKNOWN";
                    finding(tenant,id,manifest,"DEPENDENCY_"+key,"ADVISORY","SUSPECTED","PUBLISHED_ADVISORY_VERSION_MATCH",severity,match,Map.of("dependency",dependencySummary),regression);
                }
            }catch(com.fasterxml.jackson.core.JsonProcessingException invalid){throw new IllegalStateException("INVALID_WEB_EVIDENCE");}
        });}catch(RuntimeException failure){db.update("update scans set error_code='WEB_INCONCLUSIVE' where id=? and status not in ('COMPLETED','PARTIAL','FAILED','CANCELLED')",id);throw io.temporal.failure.ApplicationFailure.newNonRetryableFailure("Owned web QA evidence inconclusive","WEB_INCONCLUSIVE");}
    }
    private void finding(UUID tenant,UUID scan,RuntimeFixturePolicy.Manifest manifest,String rule,String method,String status,String oracle,String severity,JsonNode actual,Map<String,JsonNode> observations,UUID regression) throws com.fasterxml.jackson.core.JsonProcessingException {
        var issue=Map.of("rule",rule,"expected",method.equals("ADVISORY")?"Review the published advisory's affected version range":"Satisfy the versioned fixture contract or identified accessibility rule","actual",actual.toString(),"verificationMethod",method,"status",status,"oracleQuality",oracle);
        var evidence=Map.of("commit",manifest.sourceCommit(),"issue",issue,"observations",observations,"regressionArtifactId",regression,"scope","OWNED_FIXTURE_ONLY","severity",severity,"limitations",method.equals("ADVISORY")?"Database version match only; exploitability and runtime reachability unknown":"Pinned owned fixture only; automated accessibility is not a full compliance assessment; source root cause is not established");
        db.update("insert into findings(id,tenant_id,scan_id,fingerprint,evidence) values (?,?,?,?,?::jsonb) on conflict do nothing",UUID.randomUUID(),tenant,scan,FixtureSandbox.hash(manifest.imageId()+":"+rule),json.writeValueAsString(evidence));
    }
    private void phase(UUID id,String phase){tx.executeWithoutResult(transaction->{var changed=db.queryForList("update scans set status=? where id=? and status<>? and status not in ('CANCEL_REQUESTED','CANCELLED','COMPLETED','PARTIAL','FAILED') returning tenant_id",phase,id,phase);if(!changed.isEmpty())db.update("insert into scan_events(tenant_id,scan_id,status) values (?,?,?)",changed.get(0).get("tenant_id"),id,phase);});}
}
