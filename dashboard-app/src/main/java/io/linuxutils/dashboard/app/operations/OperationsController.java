package io.linuxutils.dashboard.app.operations;
import java.security.Principal;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/operations")
public final class OperationsController {
    public record PlanRequest(String operationId,Map<String,String> values) { @Override public String toString(){return "Operation preview request";} }
    public record ExecuteRequest(String planId) {}
    private final ScriptCatalog catalog;private final OperationJobs jobs;
    public OperationsController(ScriptCatalog catalog,OperationJobs jobs){this.catalog=catalog;this.jobs=jobs;}
    @PostMapping("/drain") public Map<String,Boolean> drain(){jobs.drain();return Map.of("ready",true);}
    @GetMapping("/catalog") public List<ScriptCatalog.ActionView> catalog(){return catalog.views();}
    @PostMapping("/plan") public OperationJobs.Plan plan(Principal user,@RequestBody PlanRequest request){return jobs.plan(user.getName(),request.operationId(),request.values());}
    @PostMapping("/execute") public OperationJobs.JobView execute(Principal user,@RequestBody ExecuteRequest request){return jobs.execute(user.getName(),request.planId());}
    @GetMapping("/jobs/{id}") public OperationJobs.JobView job(Principal user,@PathVariable("id") String id){return jobs.job(user.getName(),id);}
    @GetMapping("/jobs") public List<OperationJobs.JobView> history(Principal user){return jobs.history(user.getName());}
    @PostMapping("/jobs/{id}/cancel") public OperationJobs.JobView cancel(Principal user,@PathVariable("id") String id){return jobs.cancel(user.getName(),id);}
}
