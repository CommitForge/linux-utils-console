package io.linuxutils.dashboard.app;

import static org.junit.jupiter.api.Assertions.*;
import io.linuxutils.dashboard.api.MetricSample;
import io.linuxutils.dashboard.app.metrics.AiMetrics;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class MonitorControllerTest {
    @Test void snapshotBindsHistoryThroughHttp() throws Exception {
        var telemetry=new TelemetryService(new PluginRegistry(1),null);
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(
            new MonitorController(telemetry,new AiMetrics(null,telemetry))).build();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/metrics/snapshot"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.samples").isMap());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/metrics/snapshot").param("history","true"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
    }

    @Test void defaultIsCurrentOnlyAndHistoryRequiresExplicitRequest(){
        var telemetry=new TelemetryService(new PluginRegistry(1),null);
        for(int i=0;i<3;i++)telemetry.record("system.cpu.load",new MetricSample("system.cpu.load","CPU",MetricSample.Unit.PERCENT,(double)i,MetricSample.State.AVAILABLE,MetricSample.Scope.HOST,Instant.now().minusSeconds(10-i),"Fixture"));
        var controller=new MonitorController(telemetry,new AiMetrics(null,telemetry));
        assertEquals(1,((List<?>)((Map<?,?>)controller.snapshot(false).get("samples")).get("system.cpu.load")).size());
        assertEquals(3,((List<?>)((Map<?,?>)controller.snapshot(true).get("samples")).get("system.cpu.load")).size());
        assertEquals("UNAVAILABLE",controller.ai().get("state"));
    }
}
