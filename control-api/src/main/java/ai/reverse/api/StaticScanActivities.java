package ai.reverse.api;
import ai.reverse.intelligence.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
class StaticScanActivities implements ScanWorkflow.Activities {
    private final JdbcTemplate db; private final ObjectMapper json; private final FixturePolicy fixtures; private final TransactionTemplate tx;
    StaticScanActivities(JdbcTemplate db,ObjectMapper json,FixturePolicy fixtures,org.springframework.transaction.PlatformTransactionManager manager) {
        this.db=db;this.json=json;this.fixtures=fixtures;this.tx=new TransactionTemplate(manager);
    }
    public void inspect(String value) {
        UUID id=UUID.fromString(value);
        var row=db.queryForMap("select s.tenant_id,s.status,g.fixture,g.commit_sha,g.state,g.expires_at from scans s join scope_grants g on g.tenant_id=s.tenant_id and g.id=s.scope_grant_id where s.id=?",id);
        if(Set.of("COMPLETED","PARTIAL","CANCELLED","FAILED").contains(row.get("status"))) return;
        if(!"APPROVED".equals(row.get("state")) || !((java.sql.Timestamp)row.get("expires_at")).toInstant().isAfter(java.time.Instant.now())) {
            db.update("update scans set error_code='SCOPE_DENIED' where id=?",id);
            throw io.temporal.failure.ApplicationFailure.newNonRetryableFailure("Scope denied","SCOPE_DENIED");
        }
        UUID tenant=(UUID)row.get("tenant_id");
        state(tenant,id,"DISCOVERING");
        try {
            var snapshot=new PinnedSourceReader().inspect(fixtures.gitDirectory((String)row.get("fixture")),((String)row.get("commit_sha")).strip(),
                new PinnedSourceReader.Limits(10000,268435456,2097152),()->"CANCEL_REQUESTED".equals(db.queryForObject("select status from scans where id=?",String.class,id)));
            tx.executeWithoutResult(transaction -> {
                var current=db.queryForMap("select s.status,g.state,g.expires_at from scans s join scope_grants g on g.id=s.scope_grant_id and g.tenant_id=s.tenant_id where s.id=? for update of s,g",id);
                if("CANCEL_REQUESTED".equals(current.get("status"))) return;
                if(!"APPROVED".equals(current.get("state")) || !((java.sql.Timestamp)current.get("expires_at")).toInstant().isAfter(java.time.Instant.now()))
                    throw new IllegalStateException("SCOPE_DENIED");
                for(var file:snapshot.files()) {
                    db.update("insert into scan_files(tenant_id,scan_id,path,evidence) values (?,?,?,?::jsonb) on conflict do nothing",tenant,id,file.path(),encode(file));
                    UUID fileNode=UUID.nameUUIDFromBytes((tenant+":"+id+":"+file.path()).getBytes(StandardCharsets.UTF_8));
                    db.update("insert into code_graph_nodes(id,tenant_id,scan_id,kind,label,path) values (?,?,?,'FILE',?,?) on conflict do nothing",fileNode,tenant,id,file.path(),file.path());
                    for(var chunk:file.chunks()) {
                        UUID chunkId=UUID.nameUUIDFromBytes((tenant+":"+id+":"+file.path()+":"+chunk.symbol()+":"+chunk.startLine()).getBytes(StandardCharsets.UTF_8));
                        db.update("insert into code_chunks(id,tenant_id,scan_id,path,symbol,start_line,end_line,content_hash,content,truncated) values (?,?,?,?,?,?,?,?,?,?) on conflict do nothing",
                            chunkId,tenant,id,file.path(),chunk.symbol(),chunk.startLine(),chunk.endLine(),hash(chunk.text()),chunk.text(),chunk.truncated());
                        db.update("insert into code_graph_nodes(id,tenant_id,scan_id,kind,label,path,start_line) values (?,?,?,'SYMBOL',?,?,?) on conflict do nothing",chunkId,tenant,id,chunk.symbol(),file.path(),chunk.startLine());
                        db.update("insert into code_graph_edges(tenant_id,scan_id,source_id,target_id,kind) values (?,?,?,?,'DEFINES') on conflict do nothing",tenant,id,fileNode,chunkId);
                    }
                    for(var issue:file.issues()) {
                        String fingerprint=hash(snapshot.commit()+"\0"+file.path()+"\0"+issue.rule()+"\0"+issue.startLine());
                        var evidence=Map.of("commit",snapshot.commit(),"path",file.path(),"sha256",file.sha256(),"toolVersion",JavaStaticAnalyzer.VERSION,"issue",issue,
                            "scope","STATIC_LITERAL_RULE_ONLY","severity","MEDIUM","limitations","No runtime execution; reachability and business impact unknown");
                        db.update("insert into findings(id,tenant_id,scan_id,fingerprint,evidence) values (?,?,?,?,?::jsonb) on conflict do nothing",UUID.randomUUID(),tenant,id,fingerprint,encode(evidence));
                    }
                }
                db.update("update scans set manifest_hash=? where id=?",snapshot.manifestHash(),id);
            });
        } catch(java.util.concurrent.CancellationException cancelled) { /* terminal state set by workflow */ }
        catch(Exception failure) {
            String safe="SOURCE_INSPECTION_FAILED";
            if(failure instanceof org.eclipse.jgit.errors.MissingObjectException)safe="COMMIT_NOT_AVAILABLE";
            else if(failure.getMessage()!=null && Set.of("FILE_QUOTA","BYTE_QUOTA","UNSAFE_PATH","FIXTURE_NOT_APPROVED","SCOPE_DENIED").contains(failure.getMessage()))safe=failure.getMessage();
            db.update("update scans set error_code=? where id=?",safe,id);
            throw io.temporal.failure.ApplicationFailure.newNonRetryableFailure("Source inspection failed",safe);
        }
    }
    public String finish(String value,String desired) {
        if(!Set.of("FAILED","COMPLETED","PARTIAL","CANCELLED").contains(desired)) throw new IllegalArgumentException();
        UUID id=UUID.fromString(value);
        return tx.execute(transaction -> {
            var row=db.queryForMap("select tenant_id,status from scans where id=? for update",id);
            if(Set.of("FAILED","COMPLETED","PARTIAL","CANCELLED").contains(row.get("status"))) return (String)row.get("status");
            String actual="CANCEL_REQUESTED".equals(row.get("status"))?"CANCELLED":desired;
            if("COMPLETED".equals(actual) && db.queryForObject("select count(*) from scan_files where tenant_id=? and scan_id=? and evidence->>'status' in ('PARSE_FAILED','INVALID_UTF8')",Integer.class,row.get("tenant_id"),id)>0)actual="PARTIAL";
            state((UUID)row.get("tenant_id"),id,actual);
            return db.queryForObject("select status from scans where id=?",String.class,id);
        });
    }
    private void state(UUID tenant,UUID id,String state) {
        int updated=db.update("update scans set status=? where tenant_id=? and id=? and status not in ('COMPLETED','PARTIAL','CANCELLED','FAILED','CANCEL_REQUESTED')",state,tenant,id);
        if("CANCELLED".equals(state)) updated+=db.update("update scans set status='CANCELLED' where tenant_id=? and id=? and status='CANCEL_REQUESTED'",tenant,id);
        if(updated>0) db.update("insert into scan_events(tenant_id,scan_id,status) values (?,?,?) on conflict do nothing",tenant,id,state);
    }
    private String encode(Object value) { try{return json.writeValueAsString(value);}catch(Exception e){throw new IllegalStateException(e);} }
    private String hash(String value) {try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);} }
}
