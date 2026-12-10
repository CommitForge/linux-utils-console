package io.linuxutils.dashboard.app.operations;

import io.linuxutils.dashboard.api.*;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** Thin adapters: trusted entrypoints come from properties; callers supply typed values only. */
@Component
public final class ScriptCatalog {
    public record ParameterView(String name,String label,String type,boolean required,List<String> choices,String defaultValue,Long minimum,Long maximum,String pattern,List<String> suggestions) {}
    public record ActionView(String id,String label,String category,String mode,boolean available,String reason,
                             String description,List<String> effects,List<ParameterView> parameters,ScriptDiscovery.View discovery,String section) {}
    public record Definition(OperationSpec spec,String category,String description,List<String> effects,
                             Map<String,String> defaults,Set<Integer> successCodes,String unavailable) {}
    public record Prepared(Definition definition,Map<String,String> values,List<String> argv,Path script,String digest) {}
    private final Map<String,Definition> actions=new LinkedHashMap<>();
    private final Map<String,String> scripts;
    private final ScriptDiscovery discovery;
    private final ActionPresentation presentation;
    private final Map<String,String> scriptKeys=new HashMap<>();
    private final Map<String,ScriptDiscovery.View> discoveries=new HashMap<>();
    private final List<Path> allowedRoots;
    private final String webuiCompose,webuiService,webuiContainer;
    private final boolean explicitApproval;

    public ScriptCatalog(Environment environment) {
        scripts=Binder.get(environment).bind("dashboard.scripts",Bindable.mapOf(String.class,String.class)).orElse(Map.of());
        discovery=new ScriptDiscovery(environment,scripts);
        presentation=new ActionPresentation(discovery);
        allowedRoots=Binder.get(environment).bind("dashboard.operations.allowed-roots",Bindable.listOf(String.class))
            .orElse(List.of()).stream().map(p->Path.of(p).toAbsolutePath().normalize()).toList();
        webuiCompose=environment.getProperty("dashboard.webui.compose-file","");
        webuiService=environment.getProperty("dashboard.webui.service","open-webui");
        webuiContainer=environment.getProperty("dashboard.webui.container","open-webui");
        explicitApproval=environment.getProperty("dashboard.adapters.ai-explicit-approval",Boolean.class,false);
        define();
    }
    private OperationParameter parameter(String name,String label,OperationParameter.Type type,String pattern,Long min,Long max) {
        return new OperationParameter("input."+name,type,true,label,new OperationParameter.Bounds(pattern,1024,List.of(),min,max));
    }
    private OperationParameter path(String name,String label){return parameter(name,label,OperationParameter.Type.PATH,null,null,null);}
    private OperationParameter number(String name,String label,long min,long max){return parameter(name,label,OperationParameter.Type.INTEGER,"[0-9]+",min,max);}
    private OperationParameter text(String name,String label,String pattern){return parameter(name,label,OperationParameter.Type.STRING,pattern,null,null);}
    private void add(String id,String label,String category,String scriptKey,boolean mutation,List<OperationParameter> parameters,
                     List<String> arguments,Map<String,String> defaults,List<String> effects,int timeout,Set<Integer> success,String blocked) {
        var found=discovery.find(scriptKey);
        discoveries.put(id,found);scriptKeys.put(id,scriptKey);
        String entry=found.selectedPath()==null?"/unconfigured/"+scriptKey:found.selectedPath();
        var leading=new ArrayList<String>();leading.add(entry);leading.addAll(arguments);
        var spec=new OperationSpec(id,label,"scripts.adapter",parameters,new ArgvTemplate(scriptKey.equals("photo-discovery")||scriptKey.equals("webui-manager")||scriptKey.equals("ai-monitor")||scriptKey.equals("ai-operations")?"/usr/bin/python3":"/bin/bash",leading,List.of(),-1),
            OperationSpec.Privilege.USER_FILESYSTEM,mutation?OperationSpec.Mode.MUTATION:OperationSpec.Mode.READ_ONLY,timeout,64*1024,true,null);
        actions.put(id,new Definition(spec,category,label,effects,Map.copyOf(defaults),success,
            found.selectedPath()==null?found.reason():blocked));
    }
    private void ai(String id,String label,boolean mutation,List<OperationParameter> params,List<String> args,Map<String,String> defaults,String effect) {
        add("ai."+id,label,"AI","ai-manager",mutation,params,args,defaults,List.of(effect),600,Set.of(0),null);
    }
    /** Trusted fixed key resolution for internal read-only collectors, never supplied by requests. */
    public Path resolveScript(String key){
        var found=discovery.find(key);
        if(found.selectedPath()==null)throw new IllegalStateException(found.reason());
        return Path.of(found.selectedPath());
    }
    public ScriptDiscovery.View scriptDiscovery(String key){return discovery.find(key);}
    private void define(){
        var component=new OperationParameter("input.component",OperationParameter.Type.ENUM,true,"Component",new OperationParameter.Bounds(null,20,List.of("ollama","openclaw","opencode"),null,null));
        add("ai.latest-release","Check latest component release","Updates","ai-operations",false,List.of(component),List.of("latest-release","{input.component}"),Map.of("input.component","ollama"),List.of("Compare the installed component version with its official latest release metadata. This does not install or activate an image; compatibility remains unverified."),90,Set.of(0),null);
        add("ai.check-update","Check configured component image","Updates","ai-operations",false,List.of(component),List.of("check-update","{input.component}"),Map.of("input.component","ollama"),List.of("Compare the locally configured pinned image tag against its registry digest. Does not discover new version tags, install or activate an update."),90,Set.of(0),null);
        add("ai.readings","AI performance readings","AI","ai-monitor",false,List.of(),List.of("snapshot"),Map.of(),List.of("Read bounded numeric inference and resource observations; no prompts or model changes."),15,Set.of(0),null);
        add("ai.setup","Install local AI services","AI setup","ai-installer",true,List.of(),List.of(),Map.of(),List.of("Run the selected installer from a local terminal; setup prompts require a human."),600,Set.of(0),"Interactive terminal required. Open the selected install-agent.sh locally; the dashboard never supplies setup consent.");
        add("workspace.create","Create restricted AI workspace","Workspace","ai-restrict",true,List.of(),List.of("configure"),Map.of(),List.of("Choose the project, access mode and resource settings in the native restriction wizard."),600,Set.of(0),"Interactive terminal required. Run the selected restrict-agent.sh configure locally; project WRITE consent stays explicit.");
        for(boolean write:List.of(false,true))for(boolean ram:List.of(false,true)){
            var params=new ArrayList<OperationParameter>();params.add(path("project","Project folder"));
            var arguments=new ArrayList<String>(List.of("--approve","WORKSPACE","open","{input.project}"));
            if(write)arguments.add("--write");
            if(ram){params.add(number("size","RAM workspace capacity GiB",1,64));arguments.addAll(List.of("--ram","{input.size}"));}
            String suffix=(write?"write":"readonly")+(ram?"-ram":"-direct");
            add("workspace.open-"+suffix,"Start "+(write?"writable":"read-only")+" project · "+(ram?"RAM":"direct"),"Workspace","ai-restrict",true,params,arguments,ram?Map.of("input.size","2"):Map.of(),
                List.of("Create or start the matching verified single-project workspace; refuse mismatched existing resources. Native project, credential, network, resource and ownership checks remain active.",
                    ram?(write?"Changes stay in the RAM copy. Finish and sync is the only action that copies changes back to the real project. RAM edits are lost on power failure.":"Read-only project copy in RAM; no write permission or automatic sync-back."):(write?"Grant WRITE access: the agent can change real files in this project immediately.":"Grant read-only access to the selected real project; no WRITE permission."),
                    "This starts containers without opening a desktop editor or submitting an AI task. Connect the restricted editor separately."),600,Set.of(0),null);
        }
        add("workspace.finish","Finish and sync RAM workspace","Workspace","ai-restrict",true,List.of(path("project","Expected original project folder")),List.of("finish","--expect-source","{input.project}"),Map.of(),List.of("Save editor files first. The original project must still match this reviewed path. Stop the RAM editor and sync approved RAM edits to the real project using native ownership, manifest and conflict checks. Recovery copies are retained. This can change real host project files; it never runs automatically after a task."),600,Set.of(0),null);
        add("workspace.editor","Connect restricted editor","Workspace","ai-restrict",true,List.of(),List.of("editor"),Map.of(),List.of("Open the verified existing restricted editor on a local graphical desktop."),120,Set.of(0),"Run the provided terminal command on your local graphical desktop; the dashboard never launches a host desktop process.");
        add("workspace.status","Restricted workspace status","Workspace","ai-restrict",false,List.of(),List.of("status"),Map.of(),List.of("Read the saved workspace profile and active host-session warning."),60,Set.of(0),null);
        add("workspace.check","Verify workspace isolation","Workspace","ai-restrict",false,List.of(),List.of("check"),Map.of(),List.of("Check existing workspace mounts, network and inference boundary."),120,Set.of(0),null);
        add("workspace.stop","Stop restricted workspace","Workspace","ai-restrict",true,List.of(),List.of("stop"),Map.of(),List.of("Stop the managed editor and relay; active tasks can be interrupted. Project files remain intact."),120,Set.of(0),null);
        add("workspace.context","Apply context to restricted clients","Workspace","ai-restrict",true,List.of(),List.of("context","--saved"),Map.of(),List.of("Apply the saved context using native boundary and restart checks. Finish active tasks first."),600,Set.of(0),null);
        var cache=new OperationParameter("input.cache",OperationParameter.Type.ENUM,true,"KV cache precision",new OperationParameter.Bounds(null,20,List.of("f16","q8_0","q4_0"),null,null));
        ai("cache-status","Saved KV cache setting",false,List.of(),List.of("cache"),Map.of(),"Read the native manager's saved cache type.");
        ai("cache","Set KV cache precision",true,List.of(cache),List.of("cache","{input.cache}"),Map.of("input.cache","q8_0"),"Save the KV cache type while AI services are stopped. Apply via the native upgrade workflow before restarting.");
        var model=text("model","Model","[A-Za-z0-9][A-Za-z0-9._:/-]{0,119}");
        ai("status","AI status",false,List.of(),List.of("status"),Map.of(),"Read service state, model residency and effective limits.");
        ai("resources","AI resource report",false,List.of(),List.of("resources"),Map.of(),"Read the existing manager's resource report.");
        ai("models","Installed models",true,List.of(),List.of("models"),Map.of(),"List installed models; the native manager restores previous service mode.");
        ai("catalog","Model recommendations",false,List.of(),List.of("catalog"),Map.of(),"Read the manager's model catalog and resource requirements.");
        ai("protection","Memory protection",false,List.of(),List.of("protection"),Map.of(),"Read current safeguards and the last protection event.");
        ai("start","Start AI",true,List.of(),List.of("ai","on"),Map.of(),"Start AI through its existing protection checks; model loads on demand.");
        ai("stop","Stop AI / gaming mode",true,List.of(),List.of("gaming","on"),Map.of(),"Stop AI services and release model GPU memory. Active AI work can be interrupted.");
        ai("load","Load model",true,List.of(model),List.of("load","{input.model}"),Map.of(),"Load the selected catalog model through the existing memory safeguards.");
        ai("select","Select default model",true,List.of(model),List.of("select","{input.model}"),Map.of(),"Save the model selected for the next resume; native compatibility checks remain active.");
        ai("cpu","Set AI CPU limit",true,List.of(number("cpus","Logical CPU limit",1,10)),List.of("cpu","{input.cpus}"),Map.of("input.cpus","8"),"Apply the native manager's persistent logical CPU quota.");
        var decimal="(?:[0-9]|[12][0-9]|3[0-2])(?:\\.0|\\.25|\\.5|\\.75)?";
        ai("memory","Set free VRAM safeguards",true,List.of(text("target","Target free GiB",decimal),text("sustained","Sustained stop GiB",decimal),text("critical","Critical stop GiB",decimal)),
            List.of("memory","{input.target}","{input.sustained}","{input.critical}"),Map.of("input.target","2","input.sustained","1.5","input.critical","1"),"Save target > sustained > critical free VRAM thresholds. Native manager requires AI stopped.");
        ai("context","Set model context",true,List.of(model,number("context","Context tokens",1024,1048576)),
            List.of("context","{input.context}","--model","{input.model}"),Map.of("input.context","65536"),"Save validated model context. This command can start AI; applying to a running client remains explicit.");
        String approvalReason=explicitApproval?null:"The configured manager needs the reviewed --approve interface before GUI automation.";
        add("ai.install","Install catalog model","AI","ai-manager",true,List.of(model),List.of("--approve","DOWNLOAD","install","{input.model}"),Map.of(),List.of("Download a catalog model through native disk/RAM/digest checks. AI pauses during installation and its previous mode is restored."),3600,Set.of(0),approvalReason);
        add("ai.remove","Remove optional model","AI","ai-manager",true,List.of(model),List.of("--approve","REMOVE","uninstall","{input.model}"),Map.of(),List.of("Remove only a model allowed by the native manager. Native ownership and selected-model safeguards remain active."),300,Set.of(0),approvalReason);
        add("ai.budget","Set AI RAM budget","AI","ai-manager",true,List.of(text("budget","RAM cap GiB or auto","auto|[0-9]{1,3}"),number("reserve","Host available-RAM target GiB",8,24)),List.of("--approve","APPLY","budget","{input.budget}","{input.reserve}"),Map.of("input.budget","32","input.reserve","16"),List.of("Apply the existing manager's memory cap and RAM reserve checks. Service restart or mode restoration may interrupt AI work."),300,Set.of(0),approvalReason);
        add("ai.benchmark","Benchmark selected model","AI","ai-manager",true,List.of(),List.of("--approve","BENCHMARK","benchmark"),Map.of(),List.of("Run the native benchmark and report measured tokens/sec. It can pause services; finish active work first."),600,Set.of(0),approvalReason);
        ai("apply-cache","Apply saved KV cache",true,List.of(),List.of("upgrade"),Map.of(),"Recreate only the managed inference container with saved cache/memory protection, preserving model volumes and caps. Active clients must be closed; services remain stopped afterward.");
        ai("apply-context","Apply saved context",true,List.of(),List.of("context-default"),Map.of(),"Apply saved context through native restart checks. Finish active client tasks and reconnect managed clients afterward.");
        add("ai.cleanup","Clean interrupted model download","AI","ai-manager",true,List.of(),List.of("--approve","CLEANUP","download-cleanup"),Map.of(),List.of("Remove only the manager-owned interrupted downloader after native ownership checks. Existing models are preserved."),120,Set.of(0),approvalReason);
        add("files.compare","Compare folders","Files","file-compare",false,List.of(path("left","First folder"),path("right","Second folder")),List.of("{input.left}","{input.right}"),Map.of(),List.of("Read and compare folder contents. Exit 1 means differences, not an execution failure."),120,Set.of(0,1),null);
        add("files.round","Read files in rounds","Files","file-round",false,List.of(path("folder","Folder"),number("round","Round",1,999999999),number("size","Files per round",1,100)),List.of("{input.folder}","{input.round}","{input.size}"),Map.of("input.round","1","input.size","12"),List.of("Read one bounded round of regular files. Output can contain private file contents."),60,Set.of(0),null);
        add("photos.discover","Find unsynced photo candidates","Photos","photo-discovery",true,List.of(path("library","Existing photo library"),path("search","Search folder"),path("report","Private report folder")),List.of("--library","{input.library}","--search","{input.search}","--out-dir","{input.report}","--same-fs","--time-budget","120","--max-files","10000","--max-report","500"),Map.of(),List.of("Read the explicit library/search folders; write a private report. No photos are copied, moved or deleted."),150,Set.of(0),null);
        add("security.review","Review error-response IPs","Security","security-ips",false,List.of(path("log","Stable access-log file"),path("output","IP list / output path")),List.of("--log","{input.log}","--output","{input.output}","--json"),Map.of(),List.of("Preview only. Read log/IP data; do not save or change firewall rules."),60,Set.of(0),null);
        add("security.save","Save reviewed IP list","Security","security-ips",true,List.of(path("log","Stable access-log file"),path("output","IP list output")),List.of("--log","{input.log}","--output","{input.output}","--apply"),Map.of(),List.of("Write the script's private IP list. Existing native validation and locking apply; no firewall changes."),60,Set.of(0),null);
        add("system.firmware","Check firmware package update","System","firmware",false,List.of(),List.of("--json"),Map.of(),List.of("Read local APT package metadata and simulate an update; do not install or refresh indexes."),90,Set.of(0),null);
        add("system.cores","Sample CPU cores","System","cpu-core",false,List.of(number("duration","Seconds",1,60)),List.of("{input.duration}","0.5","summary"),Map.of("input.duration","5"),List.of("Sample CPU activity with the existing script. No tuning or affinity changes."),70,Set.of(0),null);
        var photoPaths=List.of(path("source","Source photo folder"),path("target","Existing archive folder"));
        add("photos.organize-preview","Preview photo archive copies","Photos","photo-organizer",false,photoPaths,List.of("--source","{input.source}","--target","{input.target}","--max-files","10000","--json"),Map.of(),List.of("Read photo metadata and hashes within the explicitly selected folders. Preview does not create folders, copy, move or delete photos."),300,Set.of(0),null);
        add("photos.organize","Copy photos into date archive","Photos","photo-organizer",true,photoPaths,List.of("--source","{input.source}","--target","{input.target}","--max-files","10000","--json","--apply"),Map.of(),List.of("Copy selected photo types into EXIF date folders in the explicit archive, verify content, and preserve source photos. Existing archive files are not overwritten. Review the separate photo preview before approving this action."),300,Set.of(0),null);
        add("system.ramdisk","Manage RAM disk","System","ramdisk",true,List.of(),List.of(),Map.of(),List.of("Mount/unmount changes require a narrowly scoped privileged helper."),60,Set.of(0),"Root/interactive interface is not exposed by this ordinary-user dashboard.");
        for(var item:Map.of("status","WebUI status","start","Start WebUI","stop","Stop WebUI","check-update","Check WebUI update","update","Update WebUI").entrySet())
            add("webui."+item.getKey(),item.getValue(),"WebUI","webui-manager",Set.of("start","stop","update").contains(item.getKey()),List.of(),List.of("--compose-file",webuiCompose.isBlank()?"/unconfigured/compose.yml":webuiCompose,"--service",webuiService,"--container",webuiContainer,item.getKey()),Map.of(),List.of(item.getKey().equals("update")?"Check free disk space, pull the configured image and recreate only WebUI; retain its data and inference relay.":"Run the configured WebUI adapter: "+item.getKey()+"."),900,Set.of(0),webuiCompose.isBlank()?"Set dashboard.webui.compose-file":null);
    }
    public List<ActionView> views(){return actions.values().stream().sorted(Comparator.comparingInt(d->presentation.order(d.spec.id()))).map(d->{String reason=unavailable(d);return new ActionView(d.spec.id(),d.spec.label(),presentation.place(d.spec.id(),scriptKeys.get(d.spec.id()),d.category).group(),d.spec.mode().name(),reason==null,reason,d.description,d.effects,
        d.spec.parameters().stream().map(p->new ParameterView(p.name(),p.help(),p.type()==OperationParameter.Type.STRING?"TEXT":p.type().name(),p.required(),p.bounds().allowed(),d.defaults.get(p.name()),p.bounds().minimum(),p.bounds().maximum(),p.bounds().pattern(),p.type()==OperationParameter.Type.PATH?allowedRoots.stream().map(Path::toString).toList():presentation.suggestions(p.name()))).toList(),discoveries.get(d.spec.id()),presentation.place(d.spec.id(),scriptKeys.get(d.spec.id()),d.category).section());}).toList();}
    private String unavailable(Definition d){
        if(d.unavailable!=null)return d.unavailable;
        try{script(d);return null;}catch(RuntimeException e){return "Configured script is unavailable or not a regular trusted entrypoint.";}
    }
    private Path script(Definition d){
        Path p=Path.of(d.spec.argv().leadingArguments().getFirst());
        if(!p.isAbsolute())throw new IllegalArgumentException("Script path must be absolute");
        rejectLinks(p);if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)||!Files.isReadable(p))throw new IllegalArgumentException("Script unavailable");
        try{if(Files.size(p)>2*1024*1024)throw new IllegalArgumentException("Entrypoint too large");}catch(IOException e){throw new UncheckedIOException(e);}
        return p.normalize();
    }
    public Prepared prepare(String id,Map<String,String> input){
        var d=Optional.ofNullable(actions.get(id)).orElseThrow(()->new IllegalArgumentException("Unknown operation"));
        if(unavailable(d)!=null)throw new IllegalStateException("Operation unavailable");
        Set<String> names=new HashSet<>();d.spec.parameters().forEach(p->names.add(p.name()));
        if(input==null||input.size()>20||!names.containsAll(input.keySet()))throw new IllegalArgumentException("Unknown parameter");
        Map<String,String> values=new LinkedHashMap<>();
        for(var parameter:d.spec.parameters()){
            String value=parameter.validate(input.getOrDefault(parameter.name(),d.defaults.get(parameter.name())));
            if(parameter.type()==OperationParameter.Type.PATH)value=pathValue(value);
            values.put(parameter.name(),value);
        }
        Path entry=script(d);return new Prepared(d,Map.copyOf(values),d.spec.argv().render(values),entry,digest(entry));
    }
    private String pathValue(String raw){
        Path path=Path.of(raw);if(!path.isAbsolute())throw new IllegalArgumentException("Absolute path required");
        path=path.normalize();rejectLinks(path);
        if(allowedRoots.stream().noneMatch(path::startsWith))throw new IllegalArgumentException("Path outside configured roots");
        return path.toString();
    }
    static void rejectLinks(Path p){for(Path current=p;current!=null;current=current.getParent())if(Files.isSymbolicLink(current))throw new IllegalArgumentException("Links are not accepted");}
    static String digest(Path p){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bounded(p)));}catch(Exception e){throw new IllegalStateException("Entrypoint unavailable");}}
    private static byte[] bounded(Path path) throws IOException {try(var input=Files.newInputStream(path,LinkOption.NOFOLLOW_LINKS)){byte[] bytes=input.readNBytes(2*1024*1024+1);if(bytes.length>2*1024*1024)throw new IOException("Entrypoint too large");return bytes;}}
    public void revalidate(Prepared p){rejectLinks(p.script);if(!digest(p.script).equals(p.digest))throw new IllegalStateException("Script changed; review a new plan");for(var value:p.values.entrySet())if(p.definition.spec.parameters().stream().anyMatch(a->a.name().equals(value.getKey())&&a.type()==OperationParameter.Type.PATH))pathValue(value.getValue());}
}
