package ai.reverse.api;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
class CodeRetrieval {
    private final JdbcTemplate db;private final LocalBgeM3 embeddings;
    CodeRetrieval(JdbcTemplate db,LocalBgeM3 embeddings){this.db=db;this.embeddings=embeddings;}
    Map<String,Object> retrieve(UUID tenant,UUID scan,String query,int topK,int maxChars,boolean hybrid) {
        return retrieve(tenant,scan,query,topK,maxChars,hybrid?"HYBRID":"LEXICAL",true);
    }
    Map<String,Object> retrieve(UUID tenant,UUID scan,String query,int topK,int maxChars,String requestedMode,boolean graph) {
        if(requestedMode==null || !Set.of("LEXICAL","VECTOR","HYBRID").contains(requestedMode))throw new IllegalArgumentException("RETRIEVAL_MODE");
        boolean hybrid=!requestedMode.equals("LEXICAL"),vectorOnly=requestedMode.equals("VECTOR");
        if(query==null || query.isBlank() || query.length()>2000 || topK<1 || topK>20 || maxChars<100 || maxChars>12000)throw new IllegalArgumentException("RETRIEVAL_BUDGET");
        List<Map<String,Object>> lexical=vectorOnly?List.of():db.queryForList("select id,path,symbol,start_line,end_line,content,truncated from code_chunks where tenant_id=? and scan_id=? and lexical@@plainto_tsquery('simple',?) order by ts_rank_cd(lexical,plainto_tsquery('simple',?)) desc,id limit 40",tenant,scan,query,query);
        long chunks=db.queryForObject("select count(*) from code_chunks where tenant_id=? and scan_id=?",Long.class,tenant,scan),indexed=0;
        List<Map<String,Object>> vector=List.of();String mode="LEXICAL",gap="Vector retrieval not requested",activeDigest="";
        if(hybrid) {
            if(!Boolean.TRUE.equals(db.queryForObject("select to_regclass('chunk_vectors') is not null",Boolean.class)))throw new IllegalStateException("VECTOR_SCHEMA_UNAVAILABLE");
            var embedding=embeddings.embed(query);
            activeDigest=embedding.modelDigest();
            indexed=db.queryForObject("select count(*) from chunk_vectors v join code_chunks c on c.tenant_id=v.tenant_id and c.id=v.chunk_id where c.tenant_id=? and c.scan_id=? and v.model_digest=?",Long.class,tenant,scan,embedding.modelDigest());
            vector=db.queryForList("select c.id,c.path,c.symbol,c.start_line,c.end_line,c.content,c.truncated from chunk_vectors v join code_chunks c on c.tenant_id=v.tenant_id and c.id=v.chunk_id where c.tenant_id=? and c.scan_id=? and v.model_digest=? order by v.embedding <=> ?::vector,c.id limit 40",tenant,scan,embedding.modelDigest(),encode(embedding.values()));
            mode=vector.isEmpty()?(vectorOnly?"VECTOR_EMPTY":"LEXICAL_DEGRADED"):(vectorOnly?"VECTOR":"HYBRID_RRF");gap=vector.isEmpty()?"No vectors indexed for the active BGE-M3 digest":"";
            if(!vector.isEmpty() && indexed<chunks){mode+="_PARTIAL";gap="Only "+indexed+" of "+chunks+" chunks indexed for the active BGE-M3 digest";}
        }
        var scores=new HashMap<UUID,Double>();var rows=new HashMap<UUID,Map<String,Object>>();
        for(var candidates:List.of(lexical,vector))for(int i=0;i<candidates.size();i++) {
            var row=candidates.get(i);UUID id=(UUID)row.get("id");rows.put(id,row);scores.merge(id,1.0/(60+i+1),Double::sum);
        }
        var ranked=scores.keySet().stream().sorted(Comparator.<UUID>comparingDouble(scores::get).reversed().thenComparing(UUID::toString)).toList();
        var result=new ArrayList<Map<String,Object>>();int remaining=maxChars;
        for(UUID id:ranked) {
            if(result.size()>=topK || remaining<=0)break;
            var row=new LinkedHashMap<>(rows.get(id));String content=(String)row.get("content");
            row.put("content",content.substring(0,Math.min(content.length(),remaining)));row.put("retrievalTruncated",content.length()>remaining);row.put("score",scores.get(id));
            remaining-=Math.min(content.length(),remaining);result.add(row);
        }
        String commit=db.queryForObject("select g.commit_sha from scans s join scope_grants g on g.id=s.scope_grant_id and g.tenant_id=s.tenant_id where s.tenant_id=? and s.id=?",String.class,tenant,scan);
        List<Map<String,Object>> neighborhood=List.of();
        if(graph && !result.isEmpty()) {
            String seeds="{"+String.join(",",result.stream().limit(5).map(row->row.get("id").toString()).toList())+"}";
            neighborhood=db.queryForList("""
                with recursive walk(id,depth) as (
                    select id,0 from code_graph_nodes where tenant_id=? and scan_id=? and id=any(?::uuid[])
                    union
                    select edge.next_id,w.depth+1 from walk w cross join lateral (
                        select case when e.source_id=w.id then e.target_id else e.source_id end as next_id
                        from code_graph_edges e where e.tenant_id=? and e.scan_id=? and (e.source_id=w.id or e.target_id=w.id)
                        order by e.source_id,e.target_id limit 8
                    ) edge where w.depth<2
                )
                select distinct g.id,g.kind,left(g.label,256) as label,g.path,g.start_line from walk w
                join code_graph_nodes g on g.id=w.id and g.tenant_id=? and g.scan_id=? order by g.id limit 20
                """,tenant,scan,seeds,tenant,scan,tenant,scan);
        }
        var sourceCoverage=db.queryForMap("select count(*) as discovered,count(*) filter(where evidence->>'status'='PARSED') as parsed,count(*) filter(where evidence->>'status' in ('PARSE_FAILED','INVALID_UTF8')) as parse_failed from scan_files where tenant_id=? and scan_id=?",tenant,scan);
        sourceCoverage.put("totalChunks",chunks);sourceCoverage.put("vectorRequested",hybrid);if(hybrid){sourceCoverage.put("vectorChunksForActiveModel",indexed);sourceCoverage.put("modelDigest",activeDigest);}
        return Map.of("mode",mode,"results",result,"graphNeighborhood",neighborhood,"graphScope",graph?"DECLARATIONS_ONLY_DEPTH_2_MAX_20_NODES":"NONE_REQUESTED","sourceCoverage",sourceCoverage,"gap",gap,"commit",commit.strip(),"scanId",scan,"maxCharacters",maxChars,"returnedCharacters",maxChars-remaining);
    }
    int indexVectors(UUID tenant,UUID scan,int limit) {
        if(limit<1 || limit>100)throw new IllegalArgumentException("INDEX_BUDGET");
        if(!Boolean.TRUE.equals(db.queryForObject("select to_regclass('chunk_vectors') is not null",Boolean.class)))throw new IllegalStateException("VECTOR_SCHEMA_UNAVAILABLE");
        int count=0;String digest=embeddings.digest();long deadline=System.nanoTime()+java.time.Duration.ofMinutes(2).toNanos();
        for(var chunk:db.queryForList("select c.id,c.content,c.content_hash from code_chunks c where c.tenant_id=? and c.scan_id=? and not exists(select 1 from chunk_vectors v where v.tenant_id=c.tenant_id and v.chunk_id=c.id and v.model_digest=?) order by c.id limit ?",tenant,scan,digest,limit)) {
            if(System.nanoTime()>deadline)break;
            int reused=db.update("insert into chunk_vectors(tenant_id,chunk_id,model_digest,embedding) select ?,?,?,v.embedding from chunk_vectors v join code_chunks c on c.tenant_id=v.tenant_id and c.id=v.chunk_id where c.tenant_id=? and c.content_hash=? and v.model_digest=? limit 1 on conflict do nothing",tenant,chunk.get("id"),digest,tenant,chunk.get("content_hash"),digest);
            if(reused>0){count++;continue;}
            String text=(String)chunk.get("content");
            var vector=embeddings.embed(text.substring(0,Math.min(text.length(),12000)));
            db.update("insert into chunk_vectors(tenant_id,chunk_id,model_digest,embedding) values (?,?,?,?::vector) on conflict do nothing",tenant,chunk.get("id"),vector.modelDigest(),encode(vector.values()));count++;
        }
        return count;
    }
    private String encode(List<Double> vector){return vector.toString();}
    Map<String,Object> vectorStatus(UUID tenant,UUID scan) {
        String digest=embeddings.digest();
        long total=db.queryForObject("select count(*) from code_chunks where tenant_id=? and scan_id=?",Long.class,tenant,scan);
        long indexed=db.queryForObject("select count(*) from code_chunks c join chunk_vectors v on v.tenant_id=c.tenant_id and v.chunk_id=c.id where c.tenant_id=? and c.scan_id=? and v.model_digest=?",Long.class,tenant,scan,digest);
        return Map.of("totalChunks",total,"indexedForModel",indexed,"remaining",total-indexed,"modelDigest",digest);
    }
}
