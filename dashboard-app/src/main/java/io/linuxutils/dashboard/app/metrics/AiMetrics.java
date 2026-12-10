package io.linuxutils.dashboard.app.metrics;

import io.linuxutils.dashboard.api.MetricSample;
import io.linuxutils.dashboard.app.TelemetryService;
import io.linuxutils.dashboard.app.operations.ScriptCatalog;
import java.time.*;
import java.util.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Numeric read-only AI facts from the same portable LinuxUtils probe used by the CLI. */
@Component
public final class AiMetrics {
    private final ScriptCatalog scripts;
    private final TelemetryService telemetry;
    private final JsonMapper json=JsonMapper.builder().build();
    private volatile Map<String,Object> facts=unavailable("Waiting for the AI telemetry probe");
    public AiMetrics(ScriptCatalog scripts, TelemetryService telemetry){this.scripts=scripts;this.telemetry=telemetry;}
    public Map<String,Object> facts(){return facts;}
    @Scheduled(fixedDelayString="${dashboard.ai.poll-ms:5000}")
    public void collect(){
        try {
            var script=scripts.resolveScript("ai-monitor");
            String result=BoundedCommand.run(List.of("python3",script.toString(),"snapshot"),Duration.ofSeconds(14),65536);
            Map<?,?> raw=json.readValue(result,Map.class);
            facts=sanitize(raw);
        } catch(Exception failure) {
            if(failure instanceof InterruptedException)Thread.currentThread().interrupt();
            facts=unavailable("AI telemetry unavailable; inspect the discovered LinuxUtils probe and runtime state");
        }
        var f=facts;Instant at=instant(f.get("observedAt"),Instant.now());
        record(f,"inputTokensPerSecond","ai.input.rate","Prompt evaluation",MetricSample.Unit.TOKENS_PER_SECOND,
                instant(f.get("throughputObservedAt"),at));
        record(f,"outputTokensPerSecond","ai.output.rate","Generation speed",MetricSample.Unit.TOKENS_PER_SECOND,
                instant(f.get("throughputObservedAt"),at));
        record(f,"occupiedContext","ai.context.used","Observed context occupancy",MetricSample.Unit.TOKENS,
                instant(f.get("occupiedContextObservedAt"),at));
        record(f,"modelBytes","ai.model.memory","Loaded model allocation",MetricSample.Unit.BYTES,at);
        record(f,"vramBytes","ai.model.vram","Model GPU allocation",MetricSample.Unit.BYTES,at);
    }
    private void record(Map<String,Object> f,String key,String id,String label,MetricSample.Unit unit,Instant at){
        Double value=number(f.get(key));
        MetricSample.State state=value==null?MetricSample.State.UNAVAILABLE:
            (at.isBefore(Instant.now().minusSeconds(30))?MetricSample.State.STALE:MetricSample.State.AVAILABLE);
        var sample=new MetricSample(id,label,unit,value,state,MetricSample.Scope.PROCESS,at,
            value==null?"Ollama probe: measurement unavailable":"Ollama numeric runner/status evidence");
        telemetry.registerSource(id,label,unit);
        var previous=telemetry.samples(id);
        // Request timings keep their actual completion time; polling cannot fabricate new observations.
        if(previous.isEmpty() || !previous.getLast().observedAt().equals(sample.observedAt())
                || previous.getLast().state()!=state)telemetry.record(id,sample);
    }
    static Map<String,Object> sanitize(Map<?,?> input){
        var out=new LinkedHashMap<String,Object>();
        for(String key:List.of("model","runtime","version","cacheType","state","reason","source","quantization","residency")){
            Object v=input.get(key);
            if(v instanceof String s && !s.isBlank() && s.length()<=160 && s.codePoints().noneMatch(Character::isISOControl))out.put(key,s);
        }
        for(String key:List.of("configuredContext","loadedContext","occupiedContext","inputTokensPerSecond","outputTokensPerSecond",
                "inputTokens","outputTokens","promptMillis","generationMillis","modelBytes","vramBytes","ramLimitBytes","cpuLimit")){
            Double value=number(input.get(key));if(value!=null)out.put(key,value);
        }
        for(String key:List.of("running","flashAttention"))if(input.get(key) instanceof Boolean b)out.put(key,b);
        for(String key:List.of("observedAt","throughputObservedAt","requestObservedAt","occupiedContextObservedAt")){
            Instant value=instant(input.get(key),null);
            if(value!=null && !value.isAfter(Instant.now().plusSeconds(5)))out.put(key,value.toString());
        }
        if(input.get("models") instanceof List<?> models){
            var safe=new ArrayList<Map<String,Object>>();
            for(Object entry:models.stream().limit(32).toList())if(entry instanceof Map<?,?> m){
                Object name=m.get("model");if(!(name instanceof String s) || s.isBlank() || s.length()>120 || s.codePoints().anyMatch(Character::isISOControl))continue;
                var item=new LinkedHashMap<String,Object>();item.put("model",s);
                Double size=number(m.get("sizeBytes"));if(size!=null)item.put("sizeBytes",size);
                safe.add(Map.copyOf(item));
            }
            out.put("models",List.copyOf(safe));
        }
        if(input.get("memoryLimits") instanceof Map<?,?> limits){
            var safe=new LinkedHashMap<String,Double>();
            for(String key:List.of("targetGiB","stopGiB","criticalGiB")){Double n=number(limits.get(key));if(n!=null && n>0 && n<=16)safe.put(key,n);}
            if(safe.size()==3 && safe.get("targetGiB")>safe.get("stopGiB") && safe.get("stopGiB")>safe.get("criticalGiB"))out.put("memoryLimits",Map.copyOf(safe));
        }
        if(!out.containsKey("observedAt"))out.put("observedAt",Instant.now().toString());
        if(!Set.of("AVAILABLE","STALE","UNAVAILABLE","ERROR").contains(out.getOrDefault("state","")))out.put("state","UNAVAILABLE");
        return Collections.unmodifiableMap(out);
    }
    private static Double number(Object value){
        if(!(value instanceof Number n))return null;
        double d=n.doubleValue();return Double.isFinite(d)&&d>=0&&d<=9007199254740991d?d:null;
    }
    private static Instant instant(Object raw,Instant fallback){try{return raw instanceof String s?Instant.parse(s):fallback;}catch(DateTimeException e){return fallback;}}
    private static Map<String,Object> unavailable(String reason){return Map.of("state","UNAVAILABLE","reason",reason,"observedAt",Instant.now().toString(),"models",List.of());}
}
