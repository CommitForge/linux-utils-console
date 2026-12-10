package io.linuxutils.dashboard.app.operations;

import java.nio.file.*;
import java.util.*;
import org.springframework.core.env.Environment;

/** Deterministic local lookup only: no scanning, requests or executable discovery. */
public final class ScriptDiscovery {
    public record View(String property,String source,String selectedPath,List<String> searchedPaths,String reason) {}
    private static final String AI="scripts/ai/local-agent/";
    private static final Map<String,String> ENTRIES=Map.ofEntries(
        Map.entry("action-catalog","scripts/dashboard-actions.json"),
        Map.entry("ai-operations",AI+"agent-operations.py"),Map.entry("ai-monitor",AI+"agent-monitor.py"),Map.entry("ai-manager",AI+"manage-agent.sh"),Map.entry("ai-installer",AI+"install-agent.sh"),
        Map.entry("ai-restrict",AI+"restrict-agent.sh"),Map.entry("webui-manager",AI+"webui-api.py"),
        Map.entry("file-compare","scripts/system/filesystem/files_compare_meaningful_diff/files_compare_meaningful_diff.sh"),
        Map.entry("file-round","scripts/system/filesystem/files_cat_by_round/files_cat_by_round.sh"),
        Map.entry("photo-discovery","scripts/organize/multimedia/discover_unsynced_photos/discover_unsynced_photos.py"),
        Map.entry("security-ips","scripts/server/security/security_ips_collect_suspicious/security_ips_collect_suspicious.sh"),
        Map.entry("firmware","scripts/server/hardware/hardware_amdgpu_firmware_update/hardware_amdgpu_firmware_update.sh"),
        Map.entry("cpu-core","scripts/server/hardware/hardware_cpu_find_best_core/hardware_cpu_find_best_core.sh"),
        Map.entry("photo-organizer","scripts/organize/multimedia/organize_photos_by_date/organize_photos_by_date.sh"),
        Map.entry("ramdisk","scripts/system/memory/memory_ramdisk_mount/memory_ramdisk_mount.sh"));
    private final Path base;
    private final List<Path> roots;
    private final Map<String,String> overrides;
    public ScriptDiscovery(Environment environment,Map<String,String> overrides){
        this.overrides=Map.copyOf(overrides);
        base=Path.of(environment.getProperty("dashboard.scripts.base-dir",System.getProperty("user.dir"))).toAbsolutePath().normalize();
        var candidates=new LinkedHashSet<Path>();
        String configured=environment.getProperty("dashboard.scripts.linux-utils-root","");
        if(!configured.isBlank())candidates.add(resolve(configured));
        for(String relative:List.of("../linux-utils","../LinuxUtils","../linux-utils/LinuxUtils","linux-utils","LinuxUtils","linux-utils/LinuxUtils"))candidates.add(base.resolve(relative).normalize());
        roots=List.copyOf(candidates);
    }
    private Path resolve(String value){Path path=Path.of(value);return (path.isAbsolute()?path:base.resolve(path)).normalize();}
    public View find(String key){
        String property="dashboard.scripts."+key;
        if(!ENTRIES.containsKey(key))throw new IllegalArgumentException("Unregistered script key");
        String override=overrides.getOrDefault(key,"");
        if(!override.isBlank()){
            Path path=resolve(override);String reason=problem(path);
            return new View(property,"explicit override",reason==null?path.toString():null,List.of(path.toString()),reason);
        }
        var searched=new ArrayList<String>();
        for(Path root:roots){Path path=root.resolve(ENTRIES.get(key));searched.add(path.toString());}
        for(String candidate:searched){Path path=Path.of(candidate);if(problem(path)==null)return new View(property,"LinuxUtils discovery",path.toString(),List.copyOf(searched),null);}
        return new View(property,"not found",null,List.copyOf(searched),"No readable regular entrypoint found. Set "+property+" or dashboard.scripts.linux-utils-root.");
    }
    static String problem(Path path){
        try{
            ScriptCatalog.rejectLinks(path);
            if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)||!Files.isReadable(path))return "Entrypoint is missing or unreadable.";
            if(Files.size(path)>2*1024*1024)return "Entrypoint exceeds the size limit.";
            return null;
        }catch(Exception e){return "Entrypoint or a parent is a symbolic link, inaccessible or invalid.";}
    }
}
