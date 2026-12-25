package ai.reverse.api;

import ai.reverse.intelligence.PinnedSourceReader;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Owned parser program only. Source goes over stdin as data, with no mounts or network. */
@Component
class SourceParsers {
    private final boolean enabled;private final Path manifest;private final ObjectMapper json;private final FixtureSandbox docker;
    SourceParsers(@Value("${app.languages.enabled:false}")boolean enabled,@Value("${app.languages.manifest:.tools/parser-image.json}")String manifest,ObjectMapper json,FixtureSandbox docker){this.enabled=enabled;this.manifest=Path.of(manifest);this.json=json;this.docker=docker;}
    boolean available(){try{return image()!=null;}catch(Exception failure){return false;}}
    Map<String,Object> configuration(){
        try{return Map.of("sourceParserImageId",enabled?image():"DISABLED","sourceJavaParserVersion",PinnedSourceReader.JAVA_VERSION,"sourceFileLimit",50000,"sourceByteLimit",268435456,"sourceChunkCharacterLimit",67108864,"sourceChunkCountLimit",100000,"sourceCacheByteLimit",67108864);}
        catch(IOException failure){throw new IllegalStateException("PARSER_UNAVAILABLE");}
    }
    private String image()throws IOException {
        if(!enabled)return null;
        if(!Files.isRegularFile(manifest)||Files.size(manifest)>8192)throw new IOException("PARSER_UNAVAILABLE");
        String image=json.readTree(Files.readString(manifest)).path("imageId").asText();
        if(!image.matches("sha256:[0-9a-f]{64}"))throw new IOException("PARSER_IMAGE_INVALID");return image;
    }
    Session open(UUID tenant,UUID scan)throws IOException{return new Session(image(),tenant,scan);}
    void cleanup(UUID scan)throws Exception{if(enabled)docker.removeOwned("container","reverse-parser-"+scan,scan+"-parser");}
    final class Session implements PinnedSourceReader.Languages,AutoCloseable {
        private final String image,name,lease;private final UUID tenant;private Process process;private BufferedWriter input;private BufferedReader output;
        private final ExecutorService io=Executors.newVirtualThreadPerTaskExecutor();
        Session(String image,UUID tenant,UUID scan){this.image=image;this.tenant=tenant;name="reverse-parser-"+scan;lease=scan+"-parser";}
        public String version(){return image==null?"unavailable/1":"source-parsers/1;"+image;}
        boolean enabled(){return image!=null;}
        String imageId(){return image==null?"DISABLED":image;}
        private void start()throws Exception {
            if(process!=null)return;long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
            var inspected=json.readTree(docker.command(List.of("image","inspect",image),deadline,()->false)).get(0);
            if(!image.equals(inspected.path("Id").asText())||!"source-parsers-v1".equals(inspected.path("Config").path("Labels").path("ai.reverse.tool").asText()))throw new IOException("PARSER_IMAGE_INVALID");
            docker.removeOwned("container",name,lease);
            process=new ProcessBuilder("docker","run","--rm","--pull","never","-i","--name",name,"--label","ai.reverse.runtime="+lease,"--label","ai.reverse.tenant="+tenant,"--network","none","--user","10001:10001","--read-only","--cap-drop","ALL","--security-opt","no-new-privileges:true","--memory","384m","--cpus","1","--pids-limit","64",image).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            input=process.outputWriter(StandardCharsets.UTF_8);output=process.inputReader(StandardCharsets.UTF_8);
        }
        public PinnedSourceReader.Analysis analyze(String path,String source)throws IOException {
            if(image==null)return new PinnedSourceReader.Analysis("PARSER_UNAVAILABLE",List.of(),List.of(),List.of(),List.of(),version());
            try {
                start();
                String encoded=json.writeValueAsString(Map.of("path",path,"source",source));if(encoded.length()>12582912)throw new IOException("PARSER_INPUT_BUDGET");
                var task=io.submit(()->{
                    input.write(encoded);input.newLine();input.flush();var line=new StringBuilder();
                    for(int value;(value=output.read())!=-1;){if(value=='\n')return line.toString();if(line.length()>=1048576)throw new IOException("PARSER_OUTPUT_BUDGET");line.append((char)value);}
                    throw new IOException("PARSER_TERMINATED");
                });
                String line=task.get(5,TimeUnit.SECONDS);var value=json.readValue(line,PinnedSourceReader.Analysis.class);
                if(!Set.of("PARSED","PARSE_FAILED").contains(value.status())||value.symbols()==null||value.chunks()==null||value.issues()==null||value.dependencies()==null||value.symbols().size()>256||value.chunks().size()>256||value.issues().size()>256||value.dependencies().size()>256)throw new IOException("PARSER_SCHEMA");
                int lines=(int)source.chars().filter(c->c=='\n').count()+1;
                for(var symbol:value.symbols())if(symbol.name()==null||symbol.name().length()>512||symbol.startLine()<1||symbol.endLine()<symbol.startLine()||symbol.endLine()>lines)throw new IOException("PARSER_PROVENANCE");
                for(var chunk:value.chunks())if(chunk.text()==null||chunk.text().length()>16384||chunk.startLine()<1||chunk.endLine()<chunk.startLine()||chunk.endLine()>lines)throw new IOException("PARSER_PROVENANCE");
                return value;
            }catch(Exception failure){if(failure instanceof InterruptedException)Thread.currentThread().interrupt();throw new IOException("PARSER_TOOL_FAILED");}
        }
        public void close()throws IOException {
            if(process!=null&&process.isAlive())process.destroyForcibly();
            try{if(process!=null)docker.removeOwned("container",name,lease);}catch(Exception failed){throw new IOException("PARSER_CLEANUP_PENDING");}
            finally{io.shutdownNow();io.close();}
        }
    }
}
