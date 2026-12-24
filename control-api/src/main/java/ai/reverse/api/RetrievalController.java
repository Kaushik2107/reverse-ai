package ai.reverse.api;
import java.util.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/scans/{id}")
class RetrievalController {
    private final JdbcTemplate db;private final CodeRetrieval retrieval;
    RetrievalController(JdbcTemplate db,CodeRetrieval retrieval){this.db=db;this.retrieval=retrieval;}
    @GetMapping("/retrieve") Map<String,Object> retrieve(@AuthenticationPrincipal Security.Identity user,@PathVariable UUID id,@RequestParam String query,
            @RequestParam(defaultValue="5") int topK,@RequestParam(defaultValue="6000") int maxCharacters,@RequestParam(defaultValue="false") boolean hybrid,@RequestParam(required=false) String mode,@RequestParam(defaultValue="true") boolean graph) {
        authorize(user,id);
        try{return retrieval.retrieve(user.tenant,id,query,topK,maxCharacters,mode==null?(hybrid?"HYBRID":"LEXICAL"):mode,graph);}
        catch(IllegalArgumentException invalid){throw new ResponseStatusException(HttpStatus.BAD_REQUEST);}
        catch(IllegalStateException unavailable){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    @PostMapping("/vectors") Map<String,Object> vectors(@AuthenticationPrincipal Security.Identity user,@PathVariable UUID id,@RequestParam(defaultValue="20") int limit) {
        authorize(user,id);if(user.getAuthorities().stream().noneMatch(a->a.getAuthority().equals("ROLE_ADMIN")))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        try{int indexed=retrieval.indexVectors(user.tenant,id,limit);var result=new LinkedHashMap<String,Object>(retrieval.vectorStatus(user.tenant,id));result.put("indexed",indexed);return result;}
        catch(IllegalArgumentException invalid){throw new ResponseStatusException(HttpStatus.BAD_REQUEST);}
        catch(IllegalStateException unavailable){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    @GetMapping("/graph") Map<String,Object> graph(@AuthenticationPrincipal Security.Identity user,@PathVariable UUID id,@RequestParam(defaultValue="100") int limit) {
        authorize(user,id);if(limit<1 || limit>200)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return Map.of("nodes",db.queryForList("select id,kind,label,path,start_line from code_graph_nodes where tenant_id=? and scan_id=? order by id limit ?",user.tenant,id,limit),
            "edges",db.queryForList("select source_id,target_id,kind from code_graph_edges where tenant_id=? and scan_id=? order by source_id,target_id limit ?",user.tenant,id,limit),"resolution","STATIC_DECLARATIONS_AND_UNIQUE_SOURCE_IMPORTS_ONLY","limit",limit);
    }
    private void authorize(Security.Identity user,UUID id){if(db.queryForObject("select count(*) from scans where tenant_id=? and id=?",Integer.class,user.tenant,id)!=1)throw new ResponseStatusException(HttpStatus.NOT_FOUND);}
}
