package io.linuxutils.dashboard.app.metrics;

import static org.junit.jupiter.api.Assertions.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class AiMetricsTest {
    @Test void factsOnlyExposeExplicitFieldsAndNeverUnrelatedProviderSecrets(){
        var raw=new HashMap<String,Object>();raw.put("model","sample:local");raw.put("password","private");
        raw.put("prompt","private");raw.put("state","AVAILABLE");raw.put("loadedContext",131072);
        raw.put("outputTokensPerSecond",33.3);raw.put("cacheType","q4_0");raw.put("observedAt",Instant.now().toString());
        var out=AiMetrics.sanitize(raw);
        assertEquals(131072d,out.get("loadedContext"));assertEquals(33.3d,out.get("outputTokensPerSecond"));
        assertFalse(out.containsKey("password"));assertFalse(out.containsKey("prompt"));
        assertThrows(UnsupportedOperationException.class,()->out.put("oops",1));
    }
    @Test void malformedNumericAndTimeValuesCannotBecomeCurrentObservations(){
        var raw=new HashMap<String,Object>();raw.put("configuredContext",-1);raw.put("loadedContext",Double.NaN);
        raw.put("occupiedContext",Double.POSITIVE_INFINITY);raw.put("outputTokensPerSecond","33");
        raw.put("throughputObservedAt",Instant.now().plusSeconds(120).toString());raw.put("state","invented");
        raw.put("model","control\nname");var out=AiMetrics.sanitize(raw);
        for(String key:List.of("configuredContext","loadedContext","occupiedContext","outputTokensPerSecond","throughputObservedAt","model"))assertFalse(out.containsKey(key),key);
        assertEquals("UNAVAILABLE",out.get("state"));
    }
    @Test void inventoryIsBoundedAndMemoryPolicyOrderingValidated(){
        var raw=Map.of("models",List.of(Map.of("model","sample:local","sizeBytes",100L,"secret","never")),
            "memoryLimits",Map.of("targetGiB",2,"stopGiB",1.5,"criticalGiB",1));
        var out=AiMetrics.sanitize(raw);
        assertEquals(1,((List<?>)out.get("models")).size());assertFalse(out.toString().contains("never"));
        assertTrue(out.containsKey("memoryLimits"));
        assertFalse(AiMetrics.sanitize(Map.of("memoryLimits",Map.of("targetGiB",1,"stopGiB",2,"criticalGiB",1))).containsKey("memoryLimits"));
    }
    @Test void boundedProbeCannotHangOrFillMemory() throws Exception {
        assertEquals("ok\n",BoundedCommand.run(List.of("/bin/sh","-c","printf 'ok\\n'"),Duration.ofSeconds(1),100));
        assertThrows(Exception.class,()->BoundedCommand.run(List.of("/bin/sh","-c","sleep 5"),Duration.ofMillis(50),100));
        assertThrows(Exception.class,()->BoundedCommand.run(List.of("/bin/sh","-c","head -c 1024 /dev/zero"),Duration.ofSeconds(1),100));
    }
}
