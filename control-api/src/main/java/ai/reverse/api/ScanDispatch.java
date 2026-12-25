package ai.reverse.api;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;

/** Atomic leased outbox; least-recently-dispatched tenant first. Temporal schedules actual work. */
final class ScanDispatch {
    private final JdbcTemplate db;private final TransactionTemplate tx;private final int maxActive;
    ScanDispatch(JdbcTemplate db,int maxActive){if(maxActive<1||maxActive>16)throw new IllegalArgumentException("DISPATCH_LIMIT");this.db=db;this.maxActive=maxActive;tx=new TransactionTemplate(new JdbcTransactionManager(db.getDataSource()));}
    void reconcileIntents(){
        db.update("insert into scan_dispatch_outbox(tenant_id,scan_id) select tenant_id,id from scans where status in ('QUEUED','CANCEL_REQUESTED') on conflict do nothing");
        db.update("insert into tenant_dispatch_state(tenant_id) select distinct tenant_id from scans where status in ('QUEUED','CANCEL_REQUESTED') on conflict do nothing");
    }
    UUID claim(){return tx.execute(transaction->{
        // One global admission lock across application replicas; held only for a short DB transaction.
        db.queryForObject("select pg_advisory_xact_lock(76281340)",Object.class);
        long running=db.queryForObject("select count(*) from scans s left join scan_dispatch_outbox o on o.scan_id=s.id where s.status not in ('COMPLETED','PARTIAL','FAILED','CANCELLED') and (s.status not in ('QUEUED','CANCEL_REQUESTED') or o.state in ('DISPATCHING','SENT'))",Long.class);
        var rows=db.queryForList("""
            select o.scan_id,o.tenant_id,s.status from scan_dispatch_outbox o join scans s on s.id=o.scan_id and s.tenant_id=o.tenant_id
            join tenant_dispatch_state t on t.tenant_id=s.tenant_id
            where o.state<>'SENT' and o.next_attempt_at<=now()
            and (o.state='PENDING' or o.lease_until<now()) and (? or s.status<>'QUEUED' or o.state='DISPATCHING' and o.lease_until<now())
            order by case when s.status='CANCEL_REQUESTED' then 0 else 1 end,greatest(t.last_dispatch_at,s.created_at),s.id
            for update of o skip locked limit 1
            """,running<maxActive);
        if(rows.isEmpty())return null;UUID id=(UUID)rows.getFirst().get("scan_id"),tenant=(UUID)rows.getFirst().get("tenant_id");
        db.update("update scan_dispatch_outbox set state='DISPATCHING',attempts=attempts+1,lease_until=now()+interval '30 seconds' where scan_id=?",id);
        db.update("update tenant_dispatch_state set last_dispatch_at=clock_timestamp() where tenant_id=?",tenant);return id;
    });}
    void sent(UUID scan){db.update("update scan_dispatch_outbox set state='SENT',delivered_at=now(),lease_until=null where scan_id=?",scan);}
    void retry(UUID scan){db.update("update scan_dispatch_outbox set state='PENDING',lease_until=null,next_attempt_at=now()+interval '5 seconds' where scan_id=? and state='DISPATCHING'",scan);}
}
