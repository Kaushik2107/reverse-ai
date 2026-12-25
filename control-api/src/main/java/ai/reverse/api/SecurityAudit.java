package ai.reverse.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Application-append-only metadata. Not a tamper-proof external audit service. */
@Component
class SecurityAudit {
    private final JdbcTemplate db;private final ObjectMapper json;
    SecurityAudit(JdbcTemplate db,ObjectMapper json){this.db=db;this.json=json;}
    void record(UUID tenant,String actor,String action,UUID resource,Map<String,Object> metadata){
        if(!Set.of("SCAN_ADMITTED","SCAN_CANCELLED","SCOPE_REVOKED","SCAN_DEADLINE","SCAN_DELETE_REQUESTED","SCAN_DELETED").contains(action))throw new IllegalArgumentException("AUDIT_ACTION_DENIED");
        try{String encoded=json.writeValueAsString(metadata);if(encoded.length()>4096)throw new IllegalArgumentException("AUDIT_METADATA_BUDGET");db.update("insert into security_audit(tenant_id,actor_hash,action,resource_id,metadata) values (?,?,?,?,?::jsonb)",tenant,FixtureSandbox.hash(tenant+":"+actor),action,resource,encoded);}catch(com.fasterxml.jackson.core.JsonProcessingException invalid){throw new IllegalArgumentException("AUDIT_ENCODING");}
    }
}
