package ai.reverse.api;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
class ModelQuota {
    private final JdbcTemplate db; private final TransactionTemplate tx;
    ModelQuota(JdbcTemplate db,org.springframework.transaction.PlatformTransactionManager manager){this.db=db;tx=new TransactionTemplate(manager);}
    boolean reserve(String provider,int tokens,int rpm,int rpd,int tpm) {
        if(!Set.of("gemini","groq").contains(provider)||tokens<1||rpm<1||rpd<1||tpm<tokens)return false;
        if(db.queryForObject("select count(*) from model_provider_state where provider=? and unavailable_until>now()",Integer.class,provider)>0)return false;
        Instant now=Instant.now();
        return Boolean.TRUE.equals(tx.execute(status->{
            for(String kind:List.of("day","minute")) {
                Instant bucket=kind.equals("minute")?now.truncatedTo(ChronoUnit.MINUTES):now.truncatedTo(ChronoUnit.DAYS);
                long maxRequests=kind.equals("minute")?rpm:rpd,maxTokens=kind.equals("minute")?tpm:Long.MAX_VALUE;
                db.update("insert into model_quota(provider,bucket_kind,bucket_start,requests,tokens) values (?,?,?,0,0) on conflict do nothing",provider,kind,java.sql.Timestamp.from(bucket));
                int changed=db.update("update model_quota set requests=requests+1,tokens=tokens+? where provider=? and bucket_kind=? and bucket_start=? and requests<? and tokens<=?",tokens,provider,kind,java.sql.Timestamp.from(bucket),maxRequests,maxTokens-tokens);
                if(changed!=1){status.setRollbackOnly();return false;}
            }
            return true;
        }));
    }
    void failed(String provider,String safeCode) {
        if(!Set.of("gemini","groq").contains(provider) || !Set.of("PROVIDER_HTTP_429","PROVIDER_HTTP_502","PROVIDER_HTTP_503","PROVIDER_HTTP_504").contains(safeCode))return;
        db.update("insert into model_provider_state(provider,unavailable_until,error_code) values (?,now()+interval '60 seconds',?) on conflict(provider) do update set unavailable_until=excluded.unavailable_until,error_code=excluded.error_code",provider,safeCode);
    }
}
