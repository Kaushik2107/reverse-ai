package ai.reverse.intelligence;

import com.github.javaparser.*;
import com.github.javaparser.ast.body.*;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.nio.file.Path;
import java.security.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.eclipse.jgit.lib.*;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.treewalk.TreeWalk;

/** Reads an explicitly approved local Git object database. Never checks out or executes source. */
public final class PinnedSourceReader {
    public record Limits(int files, long totalBytes, int fileBytes) {
        public Limits { if(files<1 || totalBytes<1 || fileBytes<1) throw new IllegalArgumentException("Positive limits required"); }
    }
    public record Symbol(String name, String kind, int startLine, int endLine) {}
    public record Chunk(String symbol,int startLine,int endLine,String text,boolean truncated) {}
    public record FileEvidence(String path, String sha256, String gitObjectId,long bytes, String status, List<Symbol> symbols, List<JavaStaticAnalyzer.Issue> issues,List<Chunk> chunks,List<String> dependencies,String toolVersion) {}
    public record Snapshot(String commit, String manifestHash, List<FileEvidence> files,int analyzedFiles,int reusedFiles) {}
    public record Analysis(String status,List<Symbol> symbols,List<JavaStaticAnalyzer.Issue> issues,List<Chunk> chunks,List<String> dependencies,String version) {}
    public interface Languages {String version();Analysis analyze(String path,String source)throws IOException;}
    public interface Cache {
        Optional<FileEvidence> get(String object,String extension,String version);
        void put(FileEvidence evidence);
    }
    public static final String JAVA_VERSION="javaparser/3.29.0;reverse-java-ast/1;mask/1";
    public static String extension(String path){int index=path.lastIndexOf('.');return index<=path.lastIndexOf('/')+1?"":path.substring(index).toLowerCase(Locale.ROOT);}
    private final Languages languages;private final Cache cache;
    public PinnedSourceReader(){this(null,null);}
    public PinnedSourceReader(Languages languages,Cache cache){this.languages=languages;this.cache=cache;}

    public Snapshot inspect(Path approvedGitDirectory, String commit, Limits limits, BooleanSupplier cancelled) throws IOException {
        if (!commit.matches("[0-9a-f]{40}")) throw new IllegalArgumentException("Exact SHA-1 commit required");
        var files = new ArrayList<FileEvidence>();
        long bytes = 0,chunkCharacters=0;int chunkCount=0,analyzed=0,reused=0;
        var parser = new JavaParser(new ParserConfiguration().setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_21));
        try (Repository repo = new FileRepositoryBuilder().setGitDir(approvedGitDirectory.toFile()).setMustExist(true).build();
             RevWalk revisions = new RevWalk(repo); TreeWalk tree = new TreeWalk(repo)) {
            tree.addTree(revisions.parseCommit(ObjectId.fromString(commit)).getTree()); tree.setRecursive(true);
            while(tree.next()) {
                if(cancelled.getAsBoolean()) throw new java.util.concurrent.CancellationException();
                if(files.size() >= limits.files()) throw new IOException("FILE_QUOTA");
                String path = tree.getPathString();
                if(path.startsWith("/") || path.contains("\\") || Arrays.asList(path.split("/")).contains("..")) throw new IOException("UNSAFE_PATH");
                FileMode mode = tree.getFileMode(0);
                if(!mode.equals(FileMode.REGULAR_FILE) && !mode.equals(FileMode.EXECUTABLE_FILE)) {
                    files.add(new FileEvidence(path, null,tree.getObjectId(0).name(), 0,"UNSUPPORTED_GIT_MODE",List.of(),List.of(),List.of(),List.of(),"git-mode/1")); continue;
                }
                ObjectLoader object = repo.open(tree.getObjectId(0),Constants.OBJ_BLOB);
                long size = object.getSize();
                if(size > limits.fileBytes() || bytes > limits.totalBytes()-size) throw new IOException("BYTE_QUOTA");
                bytes += size;
                String extension=extension(path);boolean foreign=Set.of(".js",".jsx",".mjs",".cjs",".ts",".tsx",".py").contains(extension);
                String version=extension.equals(".java")?JAVA_VERSION:foreign&&languages!=null?languages.version():"opaque/1";
                var cached=cache==null?Optional.<FileEvidence>empty():cache.get(tree.getObjectId(0).name(),extension,version);
                if(cached.isPresent()){
                    var value=cached.get();
                    if(value.bytes()!=size || !tree.getObjectId(0).name().equals(value.gitObjectId()) || !version.equals(value.toolVersion()))throw new IOException("CACHE_PROVENANCE_INVALID");
                    chunkCharacters+=value.chunks().stream().mapToLong(chunk->chunk.text().length()).sum();if(chunkCharacters>67108864)throw new IOException("CHUNK_QUOTA");
                    chunkCount+=value.chunks().size();if(chunkCount>100000)throw new IOException("CHUNK_QUOTA");
                    files.add(new FileEvidence(path,value.sha256(),value.gitObjectId(),size,value.status(),value.symbols(),value.issues(),value.chunks(),value.dependencies(),value.toolVersion()));reused++;continue;
                }
                byte[] content = object.getBytes(limits.fileBytes());
                var symbols = new ArrayList<Symbol>();
                var issues = new ArrayList<JavaStaticAnalyzer.Issue>();
                var chunks = new ArrayList<Chunk>();
                var dependencies=new ArrayList<String>();
                String status = "UNSUPPORTED_LANGUAGE";
                if(path.endsWith(".java")) {
                    try {
                        String source = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(content)).toString();
                        var result = parser.parse(source);
                        status = result.isSuccessful() ? "PARSED" : "PARSE_FAILED";
                        if(result.isSuccessful()) result.getResult().ifPresent(unit -> {
                            unit.getImports().stream().limit(256).forEach(imported->dependencies.add(imported.getNameAsString()));
                            issues.addAll(new JavaStaticAnalyzer().analyze(unit));
                            unit.findAll(TypeDeclaration.class).forEach(node -> node.getRange().ifPresent(r -> symbols.add(new Symbol(node.getNameAsString(),"TYPE",r.begin.line,r.end.line))));
                            unit.findAll(CallableDeclaration.class).forEach(node -> node.getRange().ifPresent(r -> symbols.add(new Symbol(node.getSignature().asString(),"CALLABLE",r.begin.line,r.end.line))));
                            String masked=maskLiteralsAndComments(source);
                            String[] lines=masked.split("\\R",-1);
                            int remaining=131072;
                            for(var symbol:symbols) {
                                if(!symbol.kind().equals("CALLABLE") || chunks.size()>=256 || remaining<=0) continue;
                                String text=String.join("\n",Arrays.copyOfRange(lines,symbol.startLine()-1,Math.min(symbol.endLine(),lines.length)));
                                int cap=Math.min(16384,remaining);
                                chunks.add(new Chunk(symbol.name(),symbol.startLine(),symbol.endLine(),text.substring(0,Math.min(text.length(),cap)),text.length()>cap));
                                remaining-=Math.min(text.length(),cap);
                            }
                        });
                    } catch(CharacterCodingException e) { status="INVALID_UTF8"; }
                }else if(foreign && languages!=null){
                    try{
                        String source=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(content)).toString();
                        var value=languages.analyze(path,source);status=value.status();symbols.addAll(value.symbols());issues.addAll(value.issues());chunks.addAll(value.chunks());dependencies.addAll(value.dependencies());
                    }catch(CharacterCodingException invalid){status="INVALID_UTF8";}
                }
                chunkCharacters+=chunks.stream().mapToLong(chunk->chunk.text().length()).sum();if(chunkCharacters>67108864)throw new IOException("CHUNK_QUOTA");
                chunkCount+=chunks.size();if(chunkCount>100000)throw new IOException("CHUNK_QUOTA");
                var evidence=new FileEvidence(path,hash(content),tree.getObjectId(0).name(),size,status,List.copyOf(symbols),List.copyOf(issues),List.copyOf(chunks),List.copyOf(dependencies),version);
                files.add(evidence);analyzed++;if(cache!=null)cache.put(evidence);
            }
        }
        StringBuilder manifest = new StringBuilder();
        files.forEach(f -> manifest.append(f.path()).append('\0').append(f.gitObjectId()).append('\0').append(f.sha256()).append('\0').append(f.bytes()).append('\0').append(f.status()).append('\n'));
        return new Snapshot(commit,hash(manifest.toString().getBytes(StandardCharsets.UTF_8)),List.copyOf(files),analyzed,reused);
    }
    private static String hash(byte[] content) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content)); }
        catch(NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    private static String maskLiteralsAndComments(String source) {
        var matcher=java.util.regex.Pattern.compile("(?s)\"\"\".*?\"\"\"|\"(?:\\\\.|[^\"\\\\])*\"|//[^\\r\\n]*|/\\*.*?\\*/").matcher(source);
        var text=new StringBuilder(source);
        while(matcher.find()) for(int i=matcher.start();i<matcher.end();i++)
            if(text.charAt(i)!='\n' && text.charAt(i)!='\r') text.setCharAt(i,' ');
        return text.toString();
    }
}
