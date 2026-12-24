package ai.reverse.intelligence;

import java.util.*;

/** Resolves only explicit source imports to known paths. Unknown imports are not invented edges. */
public final class SourceImpact {
    private SourceImpact(){}
    public static Map<String,Set<String>> dependencies(List<PinnedSourceReader.FileEvidence> files){
        var paths=new HashSet<String>();files.forEach(file->paths.add(file.path()));var result=new TreeMap<String,Set<String>>();
        var suffixes=new HashMap<String,List<String>>();
        for(String path:paths){String[] parts=path.split("/");for(int start=0;start<Math.min(parts.length,20);start++)suffixes.computeIfAbsent(String.join("/",Arrays.copyOfRange(parts,start,parts.length)),key->new ArrayList<>()).add(path);}
        for(var file:files){
            var resolved=new TreeSet<String>();
            for(String imported:file.dependencies()){
                String extension=PinnedSourceReader.extension(file.path());String candidate=null;
                if(extension.equals(".java"))candidate=imported.replace('.','/')+".java";
                else if(extension.equals(".py")&&!imported.startsWith("."))candidate=imported.replace('.','/')+".py";
                else if(imported.startsWith(".")&&!extension.equals(".py")){
                    String base=file.path().contains("/")?file.path().substring(0,file.path().lastIndexOf('/')+1):"";
                    String normalized=java.nio.file.Path.of(base+imported).normalize().toString().replace('\\','/');
                    for(String ending:List.of("",".ts",".tsx",".js",".jsx",".mjs","/index.ts","/index.js"))if(paths.contains(normalized+ending)){resolved.add(normalized+ending);break;}
                }
                if(candidate!=null){var matches=suffixes.get(candidate);if(matches!=null&&matches.size()==1)resolved.add(matches.getFirst());}
                if(resolved.size()>=256)break;
            }
            result.put(file.path(),Set.copyOf(resolved));
        }
        return Map.copyOf(result);
    }
    public static Set<String> affected(Map<String,Set<String>> dependencies,Set<String> changed,int maxDepth,int maxFiles){
        if(maxDepth<0||maxDepth>8||maxFiles<1||maxFiles>50000)throw new IllegalArgumentException("IMPACT_BUDGET");
        var reverse=new HashMap<String,Set<String>>();dependencies.forEach((source,targets)->targets.forEach(target->reverse.computeIfAbsent(target,key->new TreeSet<>()).add(source)));
        var result=new TreeSet<String>();var frontier=new TreeSet<>(changed);
        for(int depth=0;depth<=maxDepth&&!frontier.isEmpty();depth++){
            var next=new TreeSet<String>();
            for(String path:frontier){if(result.size()>=maxFiles)return Set.copyOf(result);if(result.add(path))next.addAll(reverse.getOrDefault(path,Set.of()));}
            next.removeAll(result);frontier=next;
        }
        return Set.copyOf(result);
    }
}
