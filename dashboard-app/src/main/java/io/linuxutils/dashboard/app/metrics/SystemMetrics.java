package io.linuxutils.dashboard.app.metrics;

import io.linuxutils.dashboard.api.MetricSample;
import io.linuxutils.dashboard.app.TelemetryService;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Bounded read-only Linux observations. Scope is never inferred to mean host. */
@Component
public final class SystemMetrics {
    private static final int MAX_SOURCES=240;
    private final TelemetryService telemetry;
    private final Path proc,sys,filesystem;
    private final MetricSample.Scope scope;
    private final boolean nvidia;
    private final GpuNames gpuNames;
    private final LinuxProcfsParser parser=new LinuxProcfsParser();
    private final Map<String,MetricSample> known=new LinkedHashMap<>();
    private Map<String,Counter> counters=new HashMap<>(),nextCounters;
    private LinuxProcfsParser.CpuObservation previousCpu;
    private long previousCpuAt;
    private record Counter(String identity,long value,long at) {}

    @Autowired
    public SystemMetrics(TelemetryService telemetry,Environment environment){
        this(telemetry,Path.of("/proc"),Path.of("/sys"),Path.of("/"),configuredScope(environment),true);
    }
    SystemMetrics(TelemetryService telemetry,Path proc,Path sys,Path filesystem,MetricSample.Scope scope,boolean nvidia){
        this.telemetry=telemetry;this.proc=proc;this.sys=sys;this.filesystem=filesystem;this.scope=scope;this.nvidia=nvidia;
        this.gpuNames=new GpuNames(sys.equals(Path.of("/sys"))?Path.of("/usr/share/libdrm/amdgpu.ids"):sys.resolve("amdgpu.ids"),nvidia);
    }
    static MetricSample.Scope configuredScope(Environment environment){
        String value=environment.getProperty("dashboard.telemetry.scope","UNKNOWN");
        if(!Set.of("HOST","UNKNOWN").contains(value))throw new IllegalArgumentException("Telemetry scope must be HOST or UNKNOWN");
        return MetricSample.Scope.valueOf(value);
    }
    @Scheduled(fixedDelayString="${dashboard.telemetry.poll-ms:5000}")
    public synchronized void collect(){
        for(var sample:observations(Instant.now(),System.nanoTime())){
            telemetry.registerSource(sample.id(),sample.label(),sample.unit());telemetry.record(sample.id(),sample);
        }
    }
    synchronized List<MetricSample> observations(Instant at,long monotonic){
        var out=new LinkedHashMap<String,MetricSample>();nextCounters=new HashMap<>();
        cpu(out,at,monotonic);memory(out,at);diskCapacity(out,at);io(out,at,monotonic);gpu(out,at);sensors(out,at);
        counters=nextCounters;
        // Missing devices and fields explicitly end their previous live value.
        for(var old:known.values())out.putIfAbsent(old.id(),sample(old.id(),old.label(),old.unit(),null,at,"Source unavailable"));
        var accepted=new ArrayList<MetricSample>();
        for(var sample:out.values())if(known.containsKey(sample.id())||known.size()<MAX_SOURCES){known.put(sample.id(),sample);accepted.add(sample);}
        return List.copyOf(accepted);
    }
    private MetricSample sample(String id,String label,MetricSample.Unit unit,Double value,Instant at,String source){
        return new MetricSample(id,label,unit,value,value==null?MetricSample.State.UNAVAILABLE:MetricSample.State.AVAILABLE,scope,at,source);
    }
    private void put(Map<String,MetricSample> out,String id,String label,MetricSample.Unit unit,Double value,Instant at,String source){out.put(id,sample(id,label,unit,value,at,source));}
    private void cpu(Map<String,MetricSample> out,Instant at,long clock){
        Double busy=null;LinuxProcfsParser.CpuObservation current=null;
        try{
            String line=firstLine(proc.resolve("stat"),4096);
            String[] fields=line.trim().split("\\s+");if(fields.length<9||!fields[0].equals("cpu"))throw new IOException();
            long[] values=new long[8];for(int i=0;i<8;i++)values[i]=unsigned(fields[i+1]);
            current=new LinuxProcfsParser.CpuObservation(values);
            if(previousCpu!=null&&elapsed(previousCpuAt,clock)){
                long sum=0;long[] old=previousCpu.firstEightCounters();
                for(int i=0;i<8;i++){long delta=Math.subtractExact(values[i],old[i]);if(delta<0)throw new ArithmeticException();sum=Math.addExact(sum,delta);}
                busy=parser.cpuBusyPercentBetween(previousCpu,current).orElse(null);
            }
        }catch(Exception ignored){}
        previousCpu=current;previousCpuAt=clock;
        put(out,"system.cpu.load","System CPU busy",MetricSample.Unit.PERCENT,busy,at,"/proc/stat first eight counters; guest excluded");
    }
    private void memory(Map<String,MetricSample> out,Instant at){
        var memory=LinuxProcfsParser.MemoryUsage.empty();try{memory=parser.parseDocument(read(proc.resolve("meminfo"),65536)).memory();}catch(Exception ignored){}
        Double total=bytes(memory.memTotalKb()),available=bytes(memory.memAvailableKb()),swap=bytes(memory.swapTotalKb()),swapFree=bytes(memory.swapFreeKb());
        put(out,"system.memory.total","System RAM total",MetricSample.Unit.BYTES,total,at,"/proc/meminfo MemTotal");
        put(out,"system.memory.available","System RAM available",MetricSample.Unit.BYTES,available,at,"/proc/meminfo MemAvailable; not MemFree");
        put(out,"system.memory.used","System RAM used",MetricSample.Unit.BYTES,difference(total,available),at,"MemTotal minus MemAvailable");
        put(out,"system.swap.total","Swap total",MetricSample.Unit.BYTES,swap,at,"/proc/meminfo SwapTotal");
        put(out,"system.swap.used","Swap used",MetricSample.Unit.BYTES,difference(swap,swapFree),at,"SwapTotal minus SwapFree");
    }
    private static Double bytes(Optional<Long> kb){try{return kb.isPresent()?(double)Math.multiplyExact(kb.get(),1024):null;}catch(ArithmeticException e){return null;}}
    private static Double difference(Double total,Double available){return total==null||available==null||available>total?null:total-available;}
    private void diskCapacity(Map<String,MetricSample> out,Instant at){
        Double total=null,available=null;try{var store=Files.getFileStore(filesystem);long t=store.getTotalSpace(),a=store.getUsableSpace();if(t>=0&&a>=0&&a<=t){total=(double)t;available=(double)a;}}catch(Exception ignored){}
        put(out,"filesystem.root.total","Root filesystem total",MetricSample.Unit.BYTES,total,at,"FileStore total bytes; application filesystem view");
        put(out,"filesystem.root.available","Root filesystem available",MetricSample.Unit.BYTES,available,at,"FileStore usable bytes; application filesystem view");
    }
    private void io(Map<String,MetricSample> out,Instant at,long clock){
        for(Path device:directories(sys.resolve("class/net"),16)){
            String name=device.getFileName().toString();Long index=number(device.resolve("ifindex"));if(index==null||index<=0)continue;
            String id="network.if"+index,key=identity(device),identity=key==null?null:key+":"+index;
            counter(out,id+".receive",name+" receive",number(device.resolve("statistics/rx_bytes")),identity,clock,at,"Linux interface byte counter");
            counter(out,id+".transmit",name+" transmit",number(device.resolve("statistics/tx_bytes")),identity,clock,at,"Linux interface byte counter");
        }
        int disks=0;for(Path device:directories(sys.resolve("block"),128)){
            String name=device.getFileName().toString();if(name.startsWith("loop")||name.startsWith("ram"))continue;if(++disks>16)break;
            String id="disk."+identifier(name),key=identity(device),dev=optionalRead(device.resolve("dev"),40),identity=key==null||!dev.matches("[0-9]{1,10}:[0-9]{1,10}")?null:key+":"+dev;
            Long[] sectors=diskSectors(optionalRead(device.resolve("stat"),2048));
            counter(out,id+".read",name+" read",sectors[0],identity,clock,at,"Linux block sector counter; sector = 512 bytes");
            counter(out,id+".write",name+" write",sectors[1],identity,clock,at,"Linux block sector counter; sector = 512 bytes");
        }
    }
    static Long[] diskSectors(String line){
        try{String[] fields=line.trim().split("\\s+");if(fields.length<11||fields.length>20)throw new IllegalArgumentException();long[] n=new long[fields.length];for(int i=0;i<n.length;i++)n[i]=unsigned(fields[i]);return new Long[]{Math.multiplyExact(n[2],512),Math.multiplyExact(n[6],512)};}catch(Exception e){return new Long[]{null,null};}
    }
    private void counter(Map<String,MetricSample> out,String id,String label,Long value,String identity,long clock,Instant at,String source){
        Double rate=null;if(value!=null&&identity!=null){var prior=counters.get(id);if(prior!=null&&prior.identity.equals(identity)&&elapsed(prior.at,clock)&&value>=prior.value)rate=(value-prior.value)/((clock-prior.at)/1e9);nextCounters.put(id,new Counter(identity,value,clock));}
        put(out,id+".total",label+" total",MetricSample.Unit.BYTES,value==null?null:value.doubleValue(),at,source);
        put(out,id+".rate",label+" rate",MetricSample.Unit.BYTES_PER_SECOND,rate,at,source+"; elapsed monotonic time");
    }
    static boolean elapsed(long before,long after){long delta=after-before;return delta>0&&delta<=15_000_000_000L;}
    private void gpu(Map<String,MetricSample> out,Instant at){
        boolean detected=false;int cards=0;
        for(Path card:directories(sys.resolve("class/drm"),32)){
            String name=card.getFileName().toString();if(!name.matches("card[0-9]{1,2}"))continue;Path device=card.resolve("device");
            if(!Files.exists(device.resolve("mem_info_vram_total")))continue;if(++cards>4)break;detected=true;String id="gpu."+name;
            String detectedName=gpuNames.name(device);String label=name+(detectedName.isEmpty()?"":" · "+detectedName);
            gauge(out,id+".load",label+" GPU busy",MetricSample.Unit.PERCENT,device.resolve("gpu_busy_percent"),1,0,100,at);
            gauge(out,id+".memory.total",label+" VRAM total",MetricSample.Unit.BYTES,device.resolve("mem_info_vram_total"),1,0,Long.MAX_VALUE,at);
            gauge(out,id+".memory.used",label+" VRAM used",MetricSample.Unit.BYTES,device.resolve("mem_info_vram_used"),1,0,Long.MAX_VALUE,at);
            coherentMemory(out,id,at);
            for(Path hw:directories(device.resolve("hwmon"),1)){
                gauge(out,id+".temperature",label+" GPU temperature",MetricSample.Unit.CELSIUS,hw.resolve("temp1_input"),1000,-100,250,at);
                gauge(out,id+".power",label+" GPU power",MetricSample.Unit.WATTS,hw.resolve("power1_average"),1e6,0,100000,at);
                gauge(out,id+".fan",label+" GPU fan",MetricSample.Unit.RPM,hw.resolve("fan1_input"),1,0,100000,at);
            }
        }
        if(nvidia)detected=nvidia(out,at)||detected;
        put(out,"gpu.telemetry.status","GPU telemetry sources",MetricSample.Unit.COUNT,detected?1d:null,at,detected?"Supported GPU telemetry detected":"No readable supported GPU telemetry");
    }
    // NVIDIA indices use card100..199, avoiding DRM card0..99 collisions on mixed-vendor hosts.
    private boolean nvidia(Map<String,MetricSample> out,Instant at){
        Path executable=Path.of("/usr/bin/nvidia-smi");if(!Files.isExecutable(executable))return false;
        try{
            String result=BoundedCommand.run(List.of(executable.toString(),"--query-gpu=index,utilization.gpu,memory.total,memory.used,temperature.gpu,power.draw,fan.speed,name","--format=csv,noheader,nounits"),Duration.ofSeconds(2),8192);
            return nvidiaRows(out,result,at);
        }catch(Exception ignored){return false;}
    }

    boolean nvidiaRows(Map<String,MetricSample> out,String text,Instant at){
        int found=0;for(String line:text.lines().limit(4).toList()){
            String[] v=line.split(",",-1);if(v.length!=8||!v[0].trim().matches("[0-9]{1,2}"))continue;String id="gpu.card"+(100+Integer.parseInt(v[0].trim()));found++;
            String label="NVIDIA "+v[0].trim()+" · "+GpuNames.clean(v[7]);
            nvidiaValue(out,id+".load",label+" GPU busy",MetricSample.Unit.PERCENT,v[1],1,100,at);
            nvidiaValue(out,id+".memory.total",label+" GPU VRAM total",MetricSample.Unit.BYTES,v[2],1048576,Long.MAX_VALUE,at);
            nvidiaValue(out,id+".memory.used",label+" GPU VRAM used",MetricSample.Unit.BYTES,v[3],1048576,Long.MAX_VALUE,at);
            coherentMemory(out,id,at);
            nvidiaValue(out,id+".temperature",label+" GPU temperature",MetricSample.Unit.CELSIUS,v[4],1,250,at);
            nvidiaValue(out,id+".power",label+" GPU power",MetricSample.Unit.WATTS,v[5],1,100000,at);
            // nvidia-smi reports fan percentage, not RPM.
            nvidiaValue(out,id+".fan",label+" GPU fan speed",MetricSample.Unit.PERCENT,v[6],1,100,at);
        }return found>0;
    }
    private void coherentMemory(Map<String,MetricSample> out,String id,Instant at){
        var total=out.get(id+".memory.total");var used=out.get(id+".memory.used");
        if(total.value()!=null&&used.value()!=null&&used.value()>total.value())out.put(used.id(),sample(used.id(),used.label(),used.unit(),null,at,"Driver reports VRAM use above capacity"));
    }
    private void nvidiaValue(Map<String,MetricSample> out,String id,String label,MetricSample.Unit unit,String raw,double factor,double maximum,Instant at){
        Double value=null;try{double n=Double.parseDouble(raw.trim())*factor;if(Double.isFinite(n)&&n>=0&&n<=maximum)value=n;}catch(Exception ignored){}
        put(out,id,label,unit,value,at,"nvidia-smi fixed read-only query");
    }
    private void sensors(Map<String,MetricSample> out,Instant at){
        int found=0;for(Path hw:directories(sys.resolve("class/hwmon"),8)){
            String name=hw.getFileName().toString();if(!name.matches("hwmon[0-9]{1,3}"))continue;
            String chip=sensorLabel(optionalRead(hw.resolve("name"),64),name);
            for(int i=1;i<=4;i++){
                Path temp=hw.resolve("temp"+i+"_input"),fan=hw.resolve("fan"+i+"_input");
                if(Files.exists(temp)){found++;gauge(out,"sensor."+name+".temp"+i,chip+" "+sensorLabel(optionalRead(hw.resolve("temp"+i+"_label"),32),"temperature "+i),MetricSample.Unit.CELSIUS,temp,1000,-100,250,at);}
                if(Files.exists(fan)){found++;gauge(out,"sensor."+name+".fan"+i,chip+" fan "+i,MetricSample.Unit.RPM,fan,1,0,100000,at);}
            }
            for(int i=1;i<=2;i++){
                Path power=hw.resolve("power"+i+"_average");
                if(Files.exists(power)){found++;gauge(out,"sensor."+name+".power"+i,chip+" power "+i,MetricSample.Unit.WATTS,power,1e6,0,100000,at);}
            }
        }
        put(out,"sensor.telemetry.status","Hardware sensor sources",MetricSample.Unit.COUNT,found>0?(double)found:null,at,found>0?"Linux hwmon sensors":"No readable Linux hwmon sensor inputs");
    }
    private void gauge(Map<String,MetricSample> out,String id,String label,MetricSample.Unit unit,Path path,double divisor,double min,double max,Instant at){
        Long raw=numberSigned(path);Double value=raw==null?null:raw/divisor;if(value!=null&&(value<min||value>max))value=null;
        put(out,id,label,unit,value,at,"Linux sysfs read-only sensor");
    }
    private static List<Path> directories(Path root,int limit){
        var found=new ArrayList<Path>();try(var entries=Files.newDirectoryStream(root)){int inspected=0;for(Path entry:entries){if(++inspected>128)break;String name=entry.getFileName().toString();if(name.matches("[A-Za-z0-9_.:-]{1,40}")&&Files.isDirectory(entry))found.add(entry);}}catch(Exception ignored){}
        return found.stream().sorted(Comparator.comparing(p->p.getFileName().toString())).limit(limit).toList();
    }
    private static String sensorLabel(String value,String fallback){return !value.isBlank()&&value.length()<=40&&value.codePoints().noneMatch(Character::isISOControl)?value:fallback;}
    private static String identifier(String name){return name.matches("[a-z][a-z0-9]*")?name:"d"+HexFormat.of().formatHex(name.getBytes(StandardCharsets.UTF_8));}
    private static String identity(Path path){try{return path.toRealPath()+":"+Files.readAttributes(path,java.nio.file.attribute.BasicFileAttributes.class).fileKey();}catch(Exception e){return null;}}
    private static Long number(Path path){try{return unsigned(read(path,64).trim());}catch(Exception e){return null;}}
    private static Long numberSigned(Path path){try{String s=read(path,64).trim();if(!s.matches("-?[0-9]{1,19}"))return null;return Long.parseLong(s);}catch(Exception e){return null;}}
    private static long unsigned(String value){if(!value.matches("[0-9]{1,19}"))throw new IllegalArgumentException();return Long.parseLong(value);}
    private static String optionalRead(Path path,int max){try{return read(path,max).trim();}catch(Exception e){return "";}}
    private static String firstLine(Path path,int max)throws IOException{
        try(var input=new BufferedInputStream(Files.newInputStream(path))){var bytes=new ByteArrayOutputStream();int value;while((value=input.read())!=-1&&value!='\n'){if(bytes.size()>=max)throw new IOException("Line exceeds bound");bytes.write(value);}return bytes.toString(StandardCharsets.UTF_8);}
    }
    private static String read(Path path,int max)throws IOException{try(var input=Files.newInputStream(path)){byte[] bytes=input.readNBytes(max+1);if(bytes.length>max)throw new IOException("Observation exceeds bound");return new String(bytes,StandardCharsets.UTF_8);}}
}
