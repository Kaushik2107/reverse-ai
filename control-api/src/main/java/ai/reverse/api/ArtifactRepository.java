package ai.reverse.api;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Bounded immutable artifacts, with a durable journal for optional filesystem writes. */
@Component
class ArtifactRepository {
    private final JdbcTemplate db;private final boolean files;private final Path root;private final String fileIdentity;private final TransactionTemplate journal;
    ArtifactRepository(JdbcTemplate db,@Value("${app.artifacts.mode:DATABASE}")String mode,@Value("${app.artifacts.root:var/artifacts}")String root,org.springframework.transaction.PlatformTransactionManager manager){
        if(!Set.of("DATABASE","FILESYSTEM").contains(mode))throw new IllegalArgumentException("ARTIFACT_MODE_UNSUPPORTED");
        this.db=db;files=mode.equals("FILESYSTEM");this.root=Path.of(root).toAbsolutePath().normalize();fileIdentity="FILESYSTEM:"+FixtureSandbox.hash(this.root.toString());
        journal=new TransactionTemplate(manager);journal.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);journal.setTimeout(10);
    }
    String identity(){return files?fileIdentity:"DATABASE";}
    private String key(UUID tenant,UUID scan,UUID artifact){return tenant+"/"+scan+"/"+artifact+".bin";}
    private Path path(String key){
        if(!key.matches("[0-9a-f-]{36}/[0-9a-f-]{36}/[0-9a-f-]{36}\\.bin"))throw new IllegalStateException("ARTIFACT_KEY_INVALID");
        Path result=root.resolve(key).normalize();if(!result.startsWith(root))throw new IllegalStateException("ARTIFACT_KEY_INVALID");return result;
    }
    private void directory(Path path,boolean create)throws IOException {
        if(path==null)return;
        if(path.getParent()!=null)directory(path.getParent(),create);
        if(!Files.exists(path,LinkOption.NOFOLLOW_LINKS)){
            if(!create)throw new IOException("ARTIFACT_DIRECTORY_MISSING");
            try{Files.createDirectory(path);}catch(FileAlreadyExistsException raced){}
        }
        var attributes=Files.readAttributes(path,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
        if(!attributes.isDirectory()||attributes.isSymbolicLink()||attributes.isOther())throw new IOException("ARTIFACT_DIRECTORY_DENIED");
    }
    private byte[] readFile(String key)throws IOException {
        Path file=path(key);directory(file.getParent(),false);
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))throw new IOException("ARTIFACT_FILE_DENIED");
        try(var stream=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)){byte[] bytes=stream.readNBytes(1048577);if(bytes.length==0||bytes.length>1048576)throw new IOException("ARTIFACT_BYTE_BUDGET");return bytes;}
    }
    private void writeFile(String key,byte[] bytes)throws IOException {
        Path file=path(key);directory(file.getParent(),true);
        if(Files.exists(file,LinkOption.NOFOLLOW_LINKS)){if(!Arrays.equals(readFile(key),bytes))throw new IOException("ARTIFACT_IMMUTABILITY_FAILED");return;}
        Path temporary=Files.createTempFile(file.getParent(),file.getFileName()+"-",".pending");
        try{Files.write(temporary,bytes,StandardOpenOption.TRUNCATE_EXISTING);Files.move(temporary,file,StandardCopyOption.ATOMIC_MOVE);}finally{Files.deleteIfExists(temporary);}
    }
    UUID save(UUID tenant,UUID scan,String mime,byte[] bytes){
        if(bytes==null||bytes.length==0||bytes.length>1048576||!Set.of("application/json","image/png").contains(mime))throw new IllegalArgumentException("ARTIFACT_BUDGET_OR_MIME");
        String hash=FixtureSandbox.hash(bytes);UUID artifact=UUID.nameUUIDFromBytes((tenant+":"+scan+":"+hash).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var scanRow=db.queryForMap("select status,configuration->>'artifactStorageId' as storage from scans where tenant_id=? and id=?",tenant,scan);
        if(Set.of("CANCEL_REQUESTED","CANCELLED","COMPLETED","PARTIAL","FAILED").contains(scanRow.get("status")))throw new IllegalStateException("ARTIFACT_SCAN_CLOSED");
        String selected=(String)scanRow.get("storage");
        if(selected!=null&&!selected.equals(identity()))throw new IllegalStateException("ARTIFACT_STORAGE_CHANGED");
        if(selected==null){db.update("update scans set configuration=jsonb_set(configuration,'{artifactStorageId}',to_jsonb(?::text)),configuration_fingerprint=null where tenant_id=? and id=?",identity(),tenant,scan);db.update("update scans set configuration_fingerprint=encode(sha256(convert_to(configuration::text,'UTF8')),'hex') where tenant_id=? and id=?",tenant,scan);}
        if(files){
            String key=key(tenant,scan,artifact);
            journal.executeWithoutResult(transaction->{
                db.update("insert into artifact_write_intents(tenant_id,scan_id,artifact_id,storage_id,storage_key) values (?,?,?,?,?) on conflict do nothing",tenant,scan,artifact,fileIdentity,key);
                String recorded=db.queryForObject("select storage_id from artifact_write_intents where tenant_id=? and artifact_id=?",String.class,tenant,artifact);
                if(!fileIdentity.equals(recorded))throw new IllegalStateException("ARTIFACT_STORAGE_CHANGED");
            });
            try{writeFile(key,bytes);}catch(IOException failed){throw new IllegalStateException("ARTIFACT_STORAGE_WRITE_FAILED");}
            db.update("insert into evidence_artifacts(id,tenant_id,scan_id,mime,content_hash,storage_id,storage_key,external_size) values (?,?,?,?,?,?,?,?) on conflict do nothing",artifact,tenant,scan,mime,hash,fileIdentity,key,bytes.length);
            db.update("update artifact_write_intents set state='COMMITTED' where tenant_id=? and artifact_id=?",tenant,artifact);
        }else db.update("insert into evidence_artifacts(id,tenant_id,scan_id,mime,content_hash,data) values (?,?,?,?,?,?) on conflict do nothing",artifact,tenant,scan,mime,hash,bytes);
        return artifact;
    }
    byte[] bytes(Map<String,Object> row,UUID tenant,UUID scan,UUID artifact){
        byte[] bytes;
        if("DATABASE".equals(row.get("storage_id")))bytes=(byte[])row.get("data");
        else{
            if(!fileIdentity.equals(row.get("storage_id"))||!key(tenant,scan,artifact).equals(row.get("storage_key")))throw new IllegalStateException("ARTIFACT_STORAGE_CHANGED");
            try{bytes=readFile((String)row.get("storage_key"));}catch(IOException unavailable){throw new IllegalStateException("ARTIFACT_STORAGE_READ_FAILED");}
        }
        if(bytes==null||bytes.length>1048576||!FixtureSandbox.hash(bytes).equals(row.get("content_hash")))throw new IllegalStateException("ARTIFACT_INTEGRITY_FAILED");return bytes;
    }
    void deleteFiles(UUID tenant,UUID scan,Collection<String> identities){
        for(String identity:identities)if(!identity.equals("DATABASE")&&!identity.equals(fileIdentity))throw new IllegalStateException("ARTIFACT_STORAGE_CHANGED");
        if(!identities.contains(fileIdentity))return;
        Path directory=root.resolve(tenant.toString()).resolve(scan.toString()).normalize();if(!directory.startsWith(root))throw new IllegalStateException("ARTIFACT_KEY_INVALID");
        if(!Files.exists(directory,LinkOption.NOFOLLOW_LINKS))return;
        try{
            directory(directory,false);
            try(var entries=Files.newDirectoryStream(directory)){
                int count=0;for(Path file:entries){
                    if(++count>1000)throw new IOException("ARTIFACT_DELETE_BUDGET");
                    String name=file.getFileName().toString();if(!name.matches("[0-9a-f-]{36}\\.bin(?:-[0-9]+\\.pending)?"))throw new IOException("ARTIFACT_DELETE_UNKNOWN_FILE");
                    if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))throw new IOException("ARTIFACT_FILE_DENIED");Files.delete(file);
                }
            }
        }catch(IOException failed){throw new IllegalStateException("ARTIFACT_STORAGE_DELETE_PENDING");}
    }
}
