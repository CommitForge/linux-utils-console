package io.linuxutils.dashboard.app.operations;

import io.linuxutils.dashboard.api.OperationSpec;
import jakarta.annotation.PreDestroy;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.stereotype.Service;

/** Common bounded executor. No caller-supplied command, environment, cwd or executable. */
@Service
public final class OperationJobs {
    public record Plan(String id,String operationId,String label,Instant expiresAt,List<String> effects,String summary,String mode) {}
    public record JobView(String id,String operationId,String state,String output,Integer exitCode,Instant startedAt,Instant finishedAt,Map<String,String> parameters) { @Override public String toString(){return "Operation job "+id+" "+state;} }
    private record Pending(String owner,Plan view,ScriptCatalog.Prepared action) {}
    private static final Set<String> ACTIVE=Set.of("QUEUED","RUNNING");
    private static final int MAX_PLANS=128,MAX_JOBS=64;
    private final ScriptCatalog catalog;
    private final int maximumRuntime;
    private final Clock clock;
    private final Map<String,Pending> plans=new LinkedHashMap<>();
    private final Map<String,Job> jobs=new LinkedHashMap<>();
    private final ThreadPoolExecutor workers=new ThreadPoolExecutor(2,2,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(8));
    private final ScheduledExecutorService deadlines=Executors.newSingleThreadScheduledExecutor();
    private Instant drainUntil=Instant.MIN;
    private final Semaphore mutation=new Semaphore(1);
    private static final class Job {
        final String id=UUID.randomUUID().toString(),owner,operation;final Map<String,String> parameters;
        volatile String state="QUEUED";volatile Process process;volatile Integer exit;
        volatile Instant started,finished;final ByteArrayOutputStream output=new ByteArrayOutputStream();
        Job(String owner,String operation,Map<String,String> parameters){this.owner=owner;this.operation=operation;this.parameters=Map.copyOf(parameters);}
        synchronized JobView view(){return new JobView(id,operation,state,output.toString(StandardCharsets.UTF_8),exit,started,finished,parameters);}
        synchronized void append(byte[] bytes,int count){output.write(bytes,0,count);}
    }
    @org.springframework.beans.factory.annotation.Autowired
    public OperationJobs(ScriptCatalog catalog,@org.springframework.beans.factory.annotation.Value("${dashboard.operations.max-runtime-seconds:3600}") int maximumRuntime){this(catalog,maximumRuntime,Clock.systemUTC());}
    OperationJobs(ScriptCatalog catalog){this(catalog,3600,Clock.systemUTC());}
    OperationJobs(ScriptCatalog catalog,int maximumRuntime,Clock clock){if(maximumRuntime<1||maximumRuntime>3600)throw new IllegalArgumentException("Invalid runtime bound");this.catalog=catalog;this.maximumRuntime=maximumRuntime;this.clock=clock;}
    public synchronized Plan plan(String owner,String operation,Map<String,String> values){
        if(drainUntil.isAfter(Instant.now(clock)))throw new IllegalStateException("Deployment in progress");
        Instant now=Instant.now(clock);plans.values().removeIf(p->p.view.expiresAt().isBefore(now));
        if(plans.size()>=MAX_PLANS)throw new IllegalStateException("Too many pending plans");
        var prepared=catalog.prepare(operation,values);
        var definition=prepared.definition();
        var view=new Plan(UUID.randomUUID().toString(),operation,definition.spec().label(),now.plusSeconds(120),definition.effects(),
            definition.spec().mode()==OperationSpec.Mode.READ_ONLY?"Read-only script execution. Review inputs before running.":"This changes local state. Run only after reviewing the effects.",definition.spec().mode().name());
        plans.put(view.id(),new Pending(owner,view,prepared));return view;
    }
    public synchronized JobView execute(String owner,String planId){
        if(drainUntil.isAfter(Instant.now(clock)))throw new IllegalStateException("Deployment in progress");
        Pending pending=plans.get(planId);
        if(pending==null||!pending.owner.equals(owner)||!pending.view.expiresAt().isAfter(Instant.now(clock)))throw new IllegalStateException("Plan expired or unavailable");
        catalog.revalidate(pending.action);
        boolean writes=pending.action.definition().spec().mode()!=OperationSpec.Mode.READ_ONLY;
        if(writes&&!mutation.tryAcquire())throw new IllegalStateException("Another state-changing operation is active");
        trimJobs();
        if(jobs.size()>=MAX_JOBS){if(writes)mutation.release();throw new IllegalStateException("Job capacity reached");}
        Job job=new Job(owner,pending.view.operationId(),pending.action.values());jobs.put(job.id,job);
        try{workers.execute(()->run(job,pending.action,writes));}
        catch(RejectedExecutionException full){jobs.remove(job.id);if(writes)mutation.release();throw new IllegalStateException("Job queue is full");}
        plans.remove(planId);return job.view();
    }
    public synchronized void drain(){
        if(jobs.values().stream().anyMatch(j->j.finished==null))throw new IllegalStateException("Finish active jobs before deployment");
        drainUntil=Instant.now(clock).plusSeconds(60);
    }
    private void trimJobs(){
        while(jobs.size()>=MAX_JOBS){var old=jobs.values().stream().filter(j->j.finished!=null).findFirst();if(old.isEmpty())return;jobs.remove(old.get().id);}
    }
    public synchronized JobView job(String owner,String id){return owned(owner,id).view();}
    public synchronized List<JobView> history(String owner){return jobs.values().stream().filter(j->j.owner.equals(owner)).map(Job::view).toList().reversed();}
    public synchronized JobView cancel(String owner,String id){Job job=owned(owner,id);synchronized(job){if(ACTIVE.contains(job.state)){job.state="CANCELLED";terminate(job);}}return job.view();}
    private Job owned(String owner,String id){Job job=jobs.get(id);if(job==null||!job.owner.equals(owner))throw new IllegalArgumentException("Unknown job");return job;}
    private void run(Job job,ScriptCatalog.Prepared action,boolean writes){
        ScheduledFuture<?> timeout=null;
        try{
            if(!job.state.equals("QUEUED"))return;
            catalog.revalidate(action);
            ProcessBuilder builder=new ProcessBuilder(action.argv()).redirectErrorStream(true);
            Map<String,String> environment=builder.environment();Map<String,String> keep=new HashMap<>();
            for(String key:List.of("HOME","USER","LOGNAME","XDG_RUNTIME_DIR","DBUS_SESSION_BUS_ADDRESS"))if(environment.containsKey(key))keep.put(key,environment.get(key));
            environment.clear();environment.putAll(keep);environment.put("PATH","/usr/local/bin:/usr/bin:/bin");environment.put("LANG","C.UTF-8");environment.put("NO_COLOR","1");
            synchronized(job){if(!job.state.equals("QUEUED"))return;job.process=builder.start();job.started=Instant.now();job.state="RUNNING";}
            job.process.getOutputStream().close(); // No interactive prompts or silent approval input.
            timeout=deadlines.schedule(()->{synchronized(job){if(job.state.equals("RUNNING")){job.state="TIMED_OUT";terminate(job);}}},Math.min(maximumRuntime,action.definition().spec().timeoutSeconds()),TimeUnit.SECONDS);
            int limit=action.definition().spec().maxOutputBytes();
            try(InputStream input=job.process.getInputStream()){
                byte[] buffer=new byte[4096];int read;
                while((read=input.read(buffer))!=-1){
                    int remaining=limit-job.output.size();
                    if(remaining>0)job.append(buffer,Math.min(read,remaining));
                    if(read>remaining){job.state="OUTPUT_LIMIT";terminate(job);break;}
                }
            }
            job.exit=job.process.waitFor();
            if(job.state.equals("RUNNING"))job.state=action.definition().successCodes().contains(job.exit)?"SUCCEEDED":"FAILED";
        }catch(InterruptedException interrupted){Thread.currentThread().interrupt();job.state="CANCELLED";terminate(job);}
        catch(Exception failed){if(ACTIVE.contains(job.state))job.state="FAILED";byte[] message="\nExecution unavailable; inspect the configured script and its permissions.\n".getBytes(StandardCharsets.UTF_8);if(job.output.size()+message.length<=action.definition().spec().maxOutputBytes())job.append(message,message.length);terminate(job);}
        finally{if(timeout!=null)timeout.cancel(false);job.finished=Instant.now();if(writes)mutation.release();}
    }
    private void terminate(Job job){
        Process process=job.process;if(process==null)return;
        // Stop the command tree; give native cleanup traps a short grace period.
        List<ProcessHandle> children=process.descendants().toList();children.forEach(ProcessHandle::destroy);process.destroy();
        try{deadlines.schedule(()->{children.stream().filter(ProcessHandle::isAlive).forEach(ProcessHandle::destroyForcibly);if(process.isAlive())process.destroyForcibly();},3,TimeUnit.SECONDS);}catch(RejectedExecutionException closing){children.stream().filter(ProcessHandle::isAlive).forEach(ProcessHandle::destroyForcibly);process.destroyForcibly();}
    }
    @PreDestroy public void close(){synchronized(this){jobs.values().stream().filter(j->ACTIVE.contains(j.state)).forEach(this::terminate);}workers.shutdownNow();deadlines.shutdown();}
}
