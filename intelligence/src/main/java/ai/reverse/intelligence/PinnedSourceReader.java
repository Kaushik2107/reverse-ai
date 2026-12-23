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
    public record FileEvidence(String path, String sha256, long bytes, String status, List<Symbol> symbols) {}
    public record Snapshot(String commit, String manifestHash, List<FileEvidence> files) {}

    public Snapshot inspect(Path approvedGitDirectory, String commit, Limits limits, BooleanSupplier cancelled) throws IOException {
        if (!commit.matches("[0-9a-f]{40}")) throw new IllegalArgumentException("Exact SHA-1 commit required");
        var files = new ArrayList<FileEvidence>();
        long bytes = 0;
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
                    files.add(new FileEvidence(path, tree.getObjectId(0).name(), 0,"UNSUPPORTED_GIT_MODE",List.of())); continue;
                }
                ObjectLoader object = repo.open(tree.getObjectId(0),Constants.OBJ_BLOB);
                long size = object.getSize();
                if(size > limits.fileBytes() || bytes > limits.totalBytes()-size) throw new IOException("BYTE_QUOTA");
                bytes += size;
                byte[] content = object.getBytes(limits.fileBytes());
                var symbols = new ArrayList<Symbol>();
                String status = "UNSUPPORTED_LANGUAGE";
                if(path.endsWith(".java")) {
                    try {
                        String source = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(content)).toString();
                        var result = parser.parse(source);
                        status = result.isSuccessful() ? "PARSED" : "PARSE_FAILED";
                        if(result.isSuccessful()) result.getResult().ifPresent(unit -> {
                            unit.findAll(TypeDeclaration.class).forEach(node -> node.getRange().ifPresent(r -> symbols.add(new Symbol(node.getNameAsString(),"TYPE",r.begin.line,r.end.line))));
                            unit.findAll(CallableDeclaration.class).forEach(node -> node.getRange().ifPresent(r -> symbols.add(new Symbol(node.getSignature().asString(),"CALLABLE",r.begin.line,r.end.line))));
                        });
                    } catch(CharacterCodingException e) { status="INVALID_UTF8"; }
                }
                files.add(new FileEvidence(path,hash(content),size,status,List.copyOf(symbols)));
            }
        }
        StringBuilder manifest = new StringBuilder();
        files.forEach(f -> manifest.append(f.path()).append('\0').append(f.sha256()).append('\0').append(f.bytes()).append('\0').append(f.status()).append('\n'));
        return new Snapshot(commit,hash(manifest.toString().getBytes(StandardCharsets.UTF_8)),List.copyOf(files));
    }
    private static String hash(byte[] content) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content)); }
        catch(NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
