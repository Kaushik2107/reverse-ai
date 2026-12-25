package ai.reverse.api;

import java.util.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
class ArtifactController {
    private final JdbcTemplate db;private final ArtifactRepository artifacts;
    ArtifactController(JdbcTemplate db,ArtifactRepository artifacts){this.db=db;this.artifacts=artifacts;}
    @GetMapping("/api/v1/scans/{scan}/artifacts/{artifact}") ResponseEntity<byte[]> read(@AuthenticationPrincipal Security.Identity user,@PathVariable UUID scan,@PathVariable UUID artifact){
        var rows=db.queryForList("select mime,data,content_hash,storage_id,storage_key from evidence_artifacts where tenant_id=? and scan_id=? and id=?",user.tenant,scan,artifact);
        if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var row=rows.get(0);String mime=(String)row.get("mime");
        byte[] bytes=artifacts.bytes(row,user.tenant,scan,artifact);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(mime)).cacheControl(CacheControl.noStore())
            .header("X-Content-Type-Options","nosniff").header("Content-Security-Policy","default-src 'none'; sandbox")
            .header("Content-Disposition",(mime.equals("image/png")?"inline":"attachment")+"; filename=\""+artifact+(mime.equals("image/png")?".png":".json")+"\"")
            .body(bytes);
    }
}
