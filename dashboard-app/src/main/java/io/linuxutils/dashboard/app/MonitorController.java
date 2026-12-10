package io.linuxutils.dashboard.app;

import io.linuxutils.dashboard.api.MetricSample;
import io.linuxutils.dashboard.app.metrics.AiMetrics;
import java.time.Instant;
import java.util.*;
import org.springframework.web.bind.annotation.*;

/** One bounded read for current instruments; retained history is explicitly requested. */
@RestController
@RequestMapping("/api/metrics")
public final class MonitorController {
    private final TelemetryService telemetry;
    private final AiMetrics ai;
    public MonitorController(TelemetryService telemetry,AiMetrics ai){this.telemetry=telemetry;this.ai=ai;}
    @GetMapping("/ai") public Map<String,Object> ai(){return ai.facts();}
    @GetMapping("/snapshot") public Map<String,Object> snapshot(@RequestParam(name="history",defaultValue="false") boolean history){
        var samples=new LinkedHashMap<String,List<MetricSample>>();
        telemetry.retentionCounts().keySet().stream().sorted().limit(256).forEach(id->{
            var values=telemetry.samples(id);
            samples.put(id,history?values:values.isEmpty()?List.of():List.of(values.getLast()));
        });
        return Map.of("observedAt",Instant.now().toString(),"samples",samples,"ai",ai.facts());
    }
}
