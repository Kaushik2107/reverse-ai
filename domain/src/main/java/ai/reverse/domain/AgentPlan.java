package ai.reverse.domain;

import java.util.*;

public record AgentPlan(String hypothesis,List<Task> tasks) {
    public record Task(String id,String role,String capability,List<String> dependencies,String query,List<UUID> evidenceIds,int maxTokens,int wallSeconds) {}
    public List<Task> validateAndOrder(Set<UUID> permittedEvidence) {
        if(hypothesis==null || hypothesis.isBlank() || hypothesis.length()>2000 || tasks==null || tasks.isEmpty() || tasks.size()>8)throw new IllegalArgumentException("PLAN_BUDGET");
        var byId=new LinkedHashMap<String,Task>();int tokens=0,seconds=0;
        for(var task:tasks) {
            if(task==null || task.id()==null || !task.id().matches("[a-zA-Z0-9_-]{1,64}") || byId.putIfAbsent(task.id(),task)!=null)throw new IllegalArgumentException("TASK_ID");
            if(task.role()==null || task.capability()==null || !Set.of("INVESTIGATION","VERIFICATION").contains(task.role()) || !Set.of("retrieval.lexical.v1","java.static.literal.v1").contains(task.capability()))throw new IllegalArgumentException("CAPABILITY_DENIED");
            if(task.dependencies()==null || task.dependencies().size()>8 || new HashSet<>(task.dependencies()).size()!=task.dependencies().size() || task.query()==null || task.query().length()>1000)throw new IllegalArgumentException("TASK_SCHEMA");
            if(task.evidenceIds()==null || task.evidenceIds().isEmpty() || task.evidenceIds().size()>20 || !permittedEvidence.containsAll(task.evidenceIds()))throw new IllegalArgumentException("EVIDENCE_SCOPE_DENIED");
            if(task.maxTokens()<1 || task.maxTokens()>2000 || task.wallSeconds()<1 || task.wallSeconds()>60)throw new IllegalArgumentException("TASK_BUDGET");
            tokens+=task.maxTokens();seconds+=task.wallSeconds();
        }
        if(tokens>6000 || seconds>180)throw new IllegalArgumentException("PLAN_BUDGET");
        for(var task:tasks)if(!byId.keySet().containsAll(task.dependencies()))throw new IllegalArgumentException("UNKNOWN_DEPENDENCY");
        var ordered=new ArrayList<Task>();var visited=new HashSet<String>();
        while(ordered.size()<tasks.size()) {
            int before=ordered.size();
            for(var task:tasks)if(!visited.contains(task.id()) && visited.containsAll(task.dependencies())){ordered.add(task);visited.add(task.id());}
            if(before==ordered.size())throw new IllegalArgumentException("CYCLIC_PLAN");
        }
        return List.copyOf(ordered);
    }
}
