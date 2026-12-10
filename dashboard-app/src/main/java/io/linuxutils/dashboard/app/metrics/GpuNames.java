package io.linuxutils.dashboard.app.metrics;

import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;

/** Read hardware names from the installed driver database; no fixed machine identity. */
final class GpuNames {
    private final Path amdIds;
    private final boolean pciLookup;
    private final Map<String,String> cache=new HashMap<>();
    GpuNames(Path amdIds,boolean pciLookup){this.amdIds=amdIds;this.pciLookup=pciLookup;}
    String name(Path device){
        String product=clean(read(device.resolve("product_name"),512));
        if(!product.isEmpty())return product;
        String vendor=read(device.resolve("vendor"),32).trim(),id=read(device.resolve("device"),32).trim(),revision=read(device.resolve("revision"),32).trim();
        String slot=read(device.resolve("uevent"),4096).lines().filter(s->s.startsWith("PCI_SLOT_NAME=")).map(s->s.substring(14)).findFirst().orElse("");
        String key=vendor+":"+id+":"+revision+":"+slot;
        if(cache.containsKey(key))return cache.get(key);
        String name="";
        if(vendor.equalsIgnoreCase("0x1002"))name=amdName(read(amdIds,1024*1024),id,revision);
        if(name.isEmpty()&&pciLookup&&slot.matches("[0-9a-fA-F]{4}:[0-9a-fA-F]{2}:[0-9a-fA-F]{2}\\.[0-7]")&&Files.isExecutable(Path.of("/usr/bin/lspci"))){
            try{String info=BoundedCommand.run(List.of("/usr/bin/lspci","-vmm","-s",slot),Duration.ofSeconds(1),4096);
                name=info.lines().filter(s->s.startsWith("Device:" )).map(s->clean(s.substring(7))).findFirst().orElse("");
            }catch(Exception ignored){}
        }
        if(cache.size()<32)cache.put(key,name);
        return name;
    }
    static String amdName(String database,String device,String revision){
        String d=device.replaceFirst("(?i)^0x", ""),r=revision.replaceFirst("(?i)^0x", "");
        if(!d.matches("[0-9a-fA-F]{4}")||!r.matches("[0-9a-fA-F]{2}"))return "";
        for(String line:database.lines().limit(10000).toList()){
            String[] parts=line.split(",",3);
            if(parts.length==3&&parts[0].trim().equalsIgnoreCase(d)&&parts[1].trim().equalsIgnoreCase(r))return clean(parts[2]);
        }
        return "";
    }
    static String clean(String value){String v=value.strip();return v.length()<=160&&v.codePoints().noneMatch(Character::isISOControl)?v:"";}
    private static String read(Path path,int maximum){try(var in=Files.newInputStream(path)){byte[] b=in.readNBytes(maximum+1);return b.length<=maximum?new String(b,StandardCharsets.UTF_8):"";}catch(Exception e){return "";}}
}
