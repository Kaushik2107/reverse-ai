package ai.reverse.api;

import ai.reverse.intelligence.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Versioned per-project cache plus idempotent batches; only a complete snapshot is published. */
@Component
class SourceIndexService {
    private final JdbcTemplate db;private final ObjectMapper json;private final FixturePolicy fixtures;private final SourceParsers parsers;private final TransactionTemplate tx;
    private final java.util.concurrent.Semaphore heavyIndex=new java.util.concurrent.Semaphore(1,true);
    SourceIndexService(JdbcTemplate db,ObjectMapper json,FixturePolicy fixtures,SourceParsers parsers,org.springframework.transaction.PlatformTransactionManager manager){this.db=db;this.json=json;this.fixtures=fixtures;this.parsers=parsers;tx=new TransactionTemplate(manager);}
    private boolean allowed(UUID scan){return db.queryForObject("select count(*) from scans s join scope_grants g on g.tenant_id=s.tenant_id and g.id=s.scope_grant_id where s.id=? and s.status not in ('CANCEL_REQUESTED','CANCELLED','COMPLETED','PARTIAL','FAILED') and g.state='APPROVED' and g.expires_at>now() and s.deadline_at>now()",Integer.class,scan)==1;}
    private void guard(UUID scan){if(!allowed(scan))throw new java.util.concurrent.CancellationException();}
    private String encode(Object value){try{return json.writeValueAsString(value);}catch(Exception failed){throw new IllegalStateException("SOURCE_ENCODING_FAILED");}}
    private void batch(String sql,List<Object[]> values){if(!values.isEmpty())db.batchUpdate(sql,values,200,(statement,row)->{for(int index=0;index<row.length;index++)statement.setObject(index+1,row[index]);});}
    private static UUID node(UUID tenant,UUID scan,String path){return UUID.nameUUIDFromBytes((tenant+":"+scan+":"+path).getBytes(java.nio.charset.StandardCharsets.UTF_8));}
    void index(UUID scan,Map<String,Object> row)throws Exception {
        while(!heavyIndex.tryAcquire(200,TimeUnit.MILLISECONDS))guard(scan);
        try{indexSnapshot(scan,row);}finally{heavyIndex.release();}
    }
    private void indexSnapshot(UUID scan,Map<String,Object> row)throws Exception {
        UUID tenant=(UUID)row.get("tenant_id"),project=db.queryForObject("select project_id from scans where id=?",UUID.class,scan);
        String fixture=(String)row.get("fixture"),commit=((String)row.get("commit_sha")).strip();long started=System.nanoTime();
        var prior=db.queryForList("select s.id from scans s join scope_grants g on g.id=s.scope_grant_id and g.tenant_id=s.tenant_id where s.tenant_id=? and s.project_id=? and g.fixture=? and s.id<>? and s.status in ('COMPLETED','PARTIAL') and s.manifest_hash is not null order by s.created_at desc limit 1",tenant,project,fixture,scan);
        UUID candidate=prior.isEmpty()?null:(UUID)prior.getFirst().get("id");
        db.update("insert into scan_index_state(tenant_id,scan_id,base_scan_id) values (?,?,?) on conflict do nothing",tenant,scan,candidate);
        UUID base=db.queryForObject("select base_scan_id from scan_index_state where scan_id=?",UUID.class,scan);
        var old=new HashMap<String,String>();if(base!=null)db.query("select path,evidence->>'gitObjectId' as object from scan_files where tenant_id=? and scan_id=?",(org.springframework.jdbc.core.RowCallbackHandler)rs->old.put(rs.getString(1),rs.getString(2)),tenant,base);
        var configuration=tx.execute(transaction->{
            String encoded=db.queryForObject("select configuration::text from scans where id=? for update",String.class,scan);
            try{
                var value=json.readTree(encoded);
                // Existing durable intents predate source-tool pinning: record the selection explicitly once.
                if(!value.has("sourceParserImageId")||!value.has("sourceCacheByteLimit")){
                    var addition=new LinkedHashMap<String,Object>();parsers.configuration().forEach((key,entry)->{if(!value.has(key))addition.put(key,entry);});
                    db.update("update scans set configuration=configuration || ?::jsonb where id=?",encode(addition),scan);
                    db.update("update scans set configuration_fingerprint=encode(sha256(convert_to(configuration::text,'UTF8')),'hex') where id=?",scan);
                    return json.readTree(db.queryForObject("select configuration::text from scans where id=?",String.class,scan));
                }
                return value;
            }catch(com.fasterxml.jackson.core.JsonProcessingException invalid){throw new IllegalStateException("SOURCE_CONFIGURATION_INVALID");}
        });
        try(var languages=parsers.open(tenant,scan)){
            if(!languages.imageId().equals(configuration.path("sourceParserImageId").asText()) || !PinnedSourceReader.JAVA_VERSION.equals(configuration.path("sourceJavaParserVersion").asText())
                || configuration.path("sourceFileLimit").asInt()!=50000 || configuration.path("sourceByteLimit").asInt()!=268435456 || configuration.path("sourceChunkCharacterLimit").asInt()!=67108864 || configuration.path("sourceChunkCountLimit").asInt()!=100000 || configuration.path("sourceCacheByteLimit").asInt()!=67108864)throw new java.io.IOException("SOURCE_ANALYZER_CHANGED");
            var cache=new Cache(tenant,project,scan,languages.version());
            final long[] lastCheck={0};final boolean[] cancelled={false};
            var snapshot=new PinnedSourceReader(languages.enabled()?languages:null,cache).inspect(fixtures.gitDirectory(fixture),commit,new PinnedSourceReader.Limits(50000,268435456,2097152),()->{
                long now=System.nanoTime();if(now-lastCheck[0]>TimeUnit.MILLISECONDS.toNanos(200)){cancelled[0]=!allowed(scan);lastCheck[0]=now;}return cancelled[0];
            });
            cache.flush();guard(scan);
            for(int offset=0;offset<snapshot.files().size();offset+=200){
                int end=Math.min(offset+200,snapshot.files().size());var files=snapshot.files().subList(offset,end);
                tx.executeWithoutResult(transaction->{
                    db.queryForMap("select status from scans where id=? for update",scan);guard(scan);
                    int persisted=db.queryForObject("select persisted_files from scan_index_state where scan_id=?",Integer.class,scan);
                    if(persisted>=end)return;
                    var fileRows=new ArrayList<Object[]>();var nodes=new ArrayList<Object[]>();var chunks=new ArrayList<Object[]>();var edges=new ArrayList<Object[]>();var findings=new ArrayList<Object[]>();
                    for(var file:files){
                        fileRows.add(new Object[]{tenant,scan,file.path(),encode(file)});UUID fileNode=node(tenant,scan,file.path());nodes.add(new Object[]{fileNode,tenant,scan,"FILE",file.path(),file.path(),null});
                        for(var chunk:file.chunks()){
                            UUID chunkId=node(tenant,scan,file.path()+":"+chunk.symbol()+":"+chunk.startLine());
                            chunks.add(new Object[]{chunkId,tenant,scan,file.path(),chunk.symbol(),chunk.startLine(),chunk.endLine(),FixtureSandbox.hash(chunk.text()),chunk.text(),chunk.truncated()});
                            nodes.add(new Object[]{chunkId,tenant,scan,"SYMBOL",chunk.symbol(),file.path(),chunk.startLine()});edges.add(new Object[]{tenant,scan,fileNode,chunkId,"DEFINES"});
                        }
                        for(var issue:file.issues()){
                            String fingerprint=FixtureSandbox.hash(snapshot.commit()+"\0"+file.path()+"\0"+issue.rule()+"\0"+issue.startLine());
                            var evidence=Map.of("commit",snapshot.commit(),"path",file.path(),"sha256",file.sha256(),"toolVersion",file.toolVersion(),"issue",issue,"scope","STATIC_LITERAL_RULE_ONLY","severity","MEDIUM","limitations","AST literal semantics only; execution reachability and business impact unknown");
                            findings.add(new Object[]{UUID.randomUUID(),tenant,scan,fingerprint,encode(evidence)});
                        }
                    }
                    batch("insert into scan_files(tenant_id,scan_id,path,evidence) values (?,?,?,?::jsonb) on conflict do nothing",fileRows);
                    batch("insert into code_graph_nodes(id,tenant_id,scan_id,kind,label,path,start_line) values (?,?,?,?,?,?,?) on conflict do nothing",nodes);
                    batch("insert into code_chunks(id,tenant_id,scan_id,path,symbol,start_line,end_line,content_hash,content,truncated) values (?,?,?,?,?,?,?,?,?,?) on conflict do nothing",chunks);
                    batch("insert into code_graph_edges(tenant_id,scan_id,source_id,target_id,kind) values (?,?,?,?,?) on conflict do nothing",edges);
                    batch("insert into findings(id,tenant_id,scan_id,fingerprint,evidence) values (?,?,?,?,?::jsonb) on conflict do nothing",findings);
                    db.update("update scan_index_state set persisted_files=?,total_files=?,analyzed_files=?,reused_files=? where scan_id=?",end,snapshot.files().size(),snapshot.analyzedFiles(),snapshot.reusedFiles(),scan);
                });
            }
            var dependencies=SourceImpact.dependencies(snapshot.files());var changed=new TreeSet<String>();var added=new TreeSet<String>();var currentPaths=new HashSet<String>();
            for(var file:snapshot.files()){currentPaths.add(file.path());if(!old.containsKey(file.path()))added.add(file.path());else if(!Objects.equals(old.get(file.path()),file.gitObjectId()))changed.add(file.path());}
            var deleted=new TreeSet<>(old.keySet());deleted.removeAll(currentPaths);var seeds=new TreeSet<>(changed);seeds.addAll(added);seeds.addAll(deleted);
            var affected=SourceImpact.affected(dependencies,seeds,4,50000);
            var metrics=Map.of("baseScanAvailable",base!=null,"added",sample(added),"changed",sample(changed),"deleted",sample(deleted),"affected",sample(affected),"dependencyScope","Unique resolved explicit imports only; aliases, wildcard/dynamic imports and Python relative imports remain unresolved","milliseconds",TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started),"peakHeapBytes",java.lang.management.ManagementFactory.getMemoryPoolMXBeans().stream().filter(pool->pool.getType()==java.lang.management.MemoryType.HEAP).mapToLong(pool->pool.getPeakUsage().getUsed()).sum());
            var edgeRows=new ArrayList<Object[]>();dependencies.forEach((source,targets)->targets.forEach(target->edgeRows.add(new Object[]{tenant,scan,node(tenant,scan,source),node(tenant,scan,target),"DEPENDS_ON"})));
            for(int offset=0;offset<edgeRows.size();offset+=200){var part=edgeRows.subList(offset,Math.min(offset+200,edgeRows.size()));tx.executeWithoutResult(transaction->{guard(scan);batch("insert into code_graph_edges(tenant_id,scan_id,source_id,target_id,kind) values (?,?,?,?,?) on conflict do nothing",part);});}
            tx.executeWithoutResult(transaction->{db.queryForMap("select status from scans where id=? for update",scan);guard(scan);db.update("update scans set manifest_hash=?,error_code=null where id=?",snapshot.manifestHash(),scan);db.update("update scan_index_state set completed=true,metrics=?::jsonb where scan_id=?",encode(metrics),scan);});
        }
    }
    private Map<String,Object> sample(Collection<String> paths){return Map.of("count",paths.size(),"paths",paths.stream().sorted().limit(1000).toList(),"truncated",paths.size()>1000);}
    private final class Cache implements PinnedSourceReader.Cache {
        private final UUID tenant,project,scan;private final Map<String,PinnedSourceReader.FileEvidence> values=new HashMap<>();private final List<Object[]> pending=new ArrayList<>();
        Cache(UUID tenant,UUID project,UUID scan,String foreignVersion){
            this.tenant=tenant;this.project=project;this.scan=scan;
            db.query("with candidates as(select evidence,updated_at,object_id,extension,parser_version from source_analysis_cache where tenant_id=? and project_id=? and parser_version in (?,?,?) order by updated_at desc,object_id,extension,parser_version limit 100000), bounded as(select evidence,sum(octet_length(evidence::text)) over(order by updated_at desc,object_id,extension,parser_version) as bytes from candidates) select evidence::text from bounded where bytes<=67108864",(org.springframework.jdbc.core.RowCallbackHandler)rs->{
                try{var file=json.readValue(rs.getString(1),PinnedSourceReader.FileEvidence.class);values.putIfAbsent(key(file.gitObjectId(),PinnedSourceReader.extension(file.path()),file.toolVersion()),file);}catch(Exception invalid){throw new IllegalStateException("CACHE_INVALID");}
            },tenant,project,PinnedSourceReader.JAVA_VERSION,foreignVersion,"opaque/1");
        }
        private String key(String object,String extension,String version){return object+":"+extension+":"+version;}
        public Optional<PinnedSourceReader.FileEvidence> get(String object,String extension,String version){return Optional.ofNullable(values.get(key(object,extension,version)));}
        public void put(PinnedSourceReader.FileEvidence file){
            if(PinnedSourceReader.extension(file.path()).length()>20)return;
            pending.add(new Object[]{tenant,project,file.gitObjectId(),PinnedSourceReader.extension(file.path()),file.toolVersion(),encode(file)});
            if(pending.size()>=200)flush();
        }
        void flush(){if(pending.isEmpty())return;tx.executeWithoutResult(transaction->{guard(scan);batch("insert into source_analysis_cache(tenant_id,project_id,object_id,extension,parser_version,evidence) values (?,?,?,?,?,?::jsonb) on conflict do nothing",pending);});pending.clear();}
    }
}
