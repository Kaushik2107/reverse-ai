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
    private final JdbcTemplate db; private final ObjectMapper json; private final FixturePolicy fixtures; private final TransactionTemplate tx;private final SourceIndexService indexer;private final SourceParsers parsers;
    StaticScanActivities(JdbcTemplate db,ObjectMapper json,FixturePolicy fixtures,org.springframework.transaction.PlatformTransactionManager manager,SourceIndexService indexer,SourceParsers parsers) {
        this.db=db;this.json=json;this.fixtures=fixtures;this.tx=new TransactionTemplate(manager);this.indexer=indexer;this.parsers=parsers;
    }
    public void inspect(String value) {
        UUID id=UUID.fromString(value);
        var row=db.queryForMap("select s.tenant_id,s.status,s.deadline_at,g.fixture,g.commit_sha,g.state,g.expires_at from scans s join scope_grants g on g.tenant_id=s.tenant_id and g.id=s.scope_grant_id where s.id=?",id);
        if(Set.of("COMPLETED","PARTIAL","CANCELLED","FAILED").contains(row.get("status"))) return;
        if("CANCEL_REQUESTED".equals(row.get("status")))return;
        if(!((java.sql.Timestamp)row.get("deadline_at")).toInstant().isAfter(java.time.Instant.now())){db.update("update scans set status='CANCEL_REQUESTED',error_code='DEADLINE_EXCEEDED' where id=?",id);return;}
        if(!"APPROVED".equals(row.get("state")) || !((java.sql.Timestamp)row.get("expires_at")).toInstant().isAfter(java.time.Instant.now())) {
            db.update("update scans set error_code='SCOPE_DENIED' where id=?",id);
            throw io.temporal.failure.ApplicationFailure.newNonRetryableFailure("Scope denied","SCOPE_DENIED");
        }
        UUID tenant=(UUID)row.get("tenant_id");
        state(tenant,id,"DISCOVERING");
        try {
            indexer.index(id,row);
        } catch(java.util.concurrent.CancellationException cancelled) {
            if(Boolean.TRUE.equals(db.queryForObject("select deadline_at<=now() from scans where id=?",Boolean.class,id))){
                db.update("update scans set status='CANCEL_REQUESTED',error_code='DEADLINE_EXCEEDED' where id=? and status not in ('COMPLETED','PARTIAL','FAILED','CANCELLED')",id);return;
            }
            if(!"CANCEL_REQUESTED".equals(db.queryForObject("select status from scans where id=?",String.class,id))){
                db.update("update scans set error_code='SCOPE_DENIED' where id=?",id);
                throw io.temporal.failure.ApplicationFailure.newNonRetryableFailure("Scope expired during indexing","SCOPE_DENIED");
            }
        }
        catch(Exception failure) {
            if(failure instanceof org.springframework.dao.TransientDataAccessException){
                db.update("update scans set error_code='SOURCE_STORAGE_UNAVAILABLE' where id=?",id);
                throw io.temporal.failure.ApplicationFailure.newFailure("Source storage temporarily unavailable","SOURCE_STORAGE_UNAVAILABLE");
            }
            String safe="SOURCE_INSPECTION_FAILED";
            if(failure instanceof org.eclipse.jgit.errors.MissingObjectException)safe="COMMIT_NOT_AVAILABLE";
            else if(failure.getMessage()!=null && Set.of("FILE_QUOTA","BYTE_QUOTA","CHUNK_QUOTA","UNSAFE_PATH","FIXTURE_NOT_APPROVED","SCOPE_DENIED","PARSER_UNAVAILABLE","PARSER_TOOL_FAILED","PARSER_CLEANUP_PENDING","SOURCE_ANALYZER_CHANGED").contains(failure.getMessage()))safe=failure.getMessage();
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
    public void cleanupSource(String value){
        UUID scan=UUID.fromString(value);UUID tenant=db.queryForObject("select tenant_id from scans where id=?",UUID.class,scan);state(tenant,scan,"CLEANING");
        try{parsers.cleanup(scan);}catch(Exception pending){throw io.temporal.failure.ApplicationFailure.newFailure("Source parser cleanup pending","PARSER_CLEANUP_PENDING");}
    }
    private void state(UUID tenant,UUID id,String state) {
        int updated=db.update("update scans set status=? where tenant_id=? and id=? and status not in ('COMPLETED','PARTIAL','CANCELLED','FAILED','CANCEL_REQUESTED')",state,tenant,id);
        if("CANCELLED".equals(state)) updated+=db.update("update scans set status='CANCELLED' where tenant_id=? and id=? and status='CANCEL_REQUESTED'",tenant,id);
        if(updated>0) db.update("insert into scan_events(tenant_id,scan_id,status) values (?,?,?) on conflict do nothing",tenant,id,state);
    }
    private String encode(Object value) { try{return json.writeValueAsString(value);}catch(Exception e){throw new IllegalStateException(e);} }
    private String hash(String value) {try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);} }
}
