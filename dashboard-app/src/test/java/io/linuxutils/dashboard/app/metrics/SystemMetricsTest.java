package io.linuxutils.dashboard.app.metrics;

import static org.junit.jupiter.api.Assertions.*;
import io.linuxutils.dashboard.api.MetricSample;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;

class SystemMetricsTest {
    @TempDir Path temp;
    final Instant now=Instant.parse("2026-12-10T00:00:00Z");
    void file(String path,String contents)throws Exception{Path target=temp.resolve(path);Files.createDirectories(target.getParent());Files.writeString(target,contents);}
    SystemMetrics collector(){return new SystemMetrics(null,temp.resolve("proc"),temp.resolve("sys"),temp,MetricSample.Scope.UNKNOWN,false);}
    Map<String,MetricSample> sample(SystemMetrics collector,long seconds){var values=new LinkedHashMap<String,MetricSample>();collector.observations(now.plusSeconds(seconds),seconds*1_000_000_000L).forEach(s->values.put(s.id(),s));return values;}
    @Test void cpuUsesFirstEightCountersIgnoresGuestAndReadsOnlyAggregateLine()throws Exception{
        file("proc/stat","cpu 10 0 0 90 0 0 0 0 999 999\n"+"cpu0 0 0 0 0\n".repeat(1000));var c=collector();assertNull(sample(c,1).get("system.cpu.load").value());
        file("proc/stat","cpu 15 0 0 95 0 0 0 0 999999 999999\n");assertEquals(50d,sample(c,6).get("system.cpu.load").value());
        file("proc/stat","cpu 1 0 0 1 0 0 0 0\n");assertNull(sample(c,11).get("system.cpu.load").value());
    }
    @Test void missingCpuAndLongGapsNeverBridgeObservations()throws Exception{
        file("proc/stat","cpu 10 0 0 10 0 0 0 0\n");var c=collector();sample(c,1);Files.delete(temp.resolve("proc/stat"));sample(c,6);
        file("proc/stat","cpu 20 0 0 10 0 0 0 0\n");assertNull(sample(c,11).get("system.cpu.load").value());
        file("proc/stat","cpu 30 0 0 10 0 0 0 0\n");assertNull(sample(c,40).get("system.cpu.load").value());
    }
    @Test void ramAvailableIsNotFreeAndZeroSwapIsMeasured()throws Exception{
        file("proc/meminfo","MemTotal: 1000 kB\nMemAvailable: 400 kB\nMemFree: 1 kB\nSwapTotal: 0 kB\nSwapFree: 0 kB\n");var values=sample(collector(),1);
        assertEquals(400*1024d,values.get("system.memory.available").value());assertEquals(600*1024d,values.get("system.memory.used").value());assertEquals(0d,values.get("system.swap.used").value());
        assertEquals(MetricSample.Scope.UNKNOWN,values.get("system.memory.available").scope());
    }
    @Test void missingAvailableNeverFallsBackToFree()throws Exception{
        file("proc/meminfo","MemTotal: 1000 kB\nMemFree: 400 kB\n");var values=sample(collector(),1);assertNull(values.get("system.memory.available").value());assertNull(values.get("system.memory.used").value());
        assertEquals(1000*1024d,values.get("system.memory.total").value());
    }
    void network(long received,long sent)throws Exception{file("sys/class/net/eth0/ifindex","2\n");file("sys/class/net/eth0/statistics/rx_bytes",received+"\n");file("sys/class/net/eth0/statistics/tx_bytes",sent+"\n");}
    @Test void interfaceRatesAreRealElapsedDeltasAndRawTotalsRemainCounters()throws Exception{
        network(1000,2000);var c=collector();assertNull(sample(c,1).get("network.if2.receive.rate").value());network(1500,3000);var values=sample(c,6);
        assertEquals(100d,values.get("network.if2.receive.rate").value());assertEquals(200d,values.get("network.if2.transmit.rate").value());assertEquals(1500d,values.get("network.if2.receive.total").value());assertEquals(MetricSample.Unit.BYTES_PER_SECOND,values.get("network.if2.receive.rate").unit());
        network(1500,3000);assertEquals(0d,sample(c,11).get("network.if2.receive.rate").value());
    }
    @Test void resetMissingAndLongGapInvalidateRateRatherThanInventSpike()throws Exception{
        network(1000,1000);var c=collector();sample(c,1);network(5,5);assertNull(sample(c,6).get("network.if2.receive.rate").value());
        Files.delete(temp.resolve("sys/class/net/eth0/statistics/rx_bytes"));var missing=sample(c,11).get("network.if2.receive.total");assertNull(missing.value());assertEquals(MetricSample.State.UNAVAILABLE,missing.state());
        network(2000,2000);assertNull(sample(c,16).get("network.if2.receive.rate").value());network(3000,3000);assertNull(sample(c,40).get("network.if2.receive.rate").value());
    }
    @Test void changedDeviceIdentityCannotJoinTwoInterfaces()throws Exception{
        file("sys/devices/net-one/ifindex","2");file("sys/devices/net-one/statistics/rx_bytes","10");file("sys/devices/net-one/statistics/tx_bytes","10");Files.createDirectories(temp.resolve("sys/class/net"));Path link=temp.resolve("sys/class/net/eth0");Files.createSymbolicLink(link,temp.resolve("sys/devices/net-one"));var c=collector();sample(c,1);
        file("sys/devices/net-two/ifindex","2");file("sys/devices/net-two/statistics/rx_bytes","999999");file("sys/devices/net-two/statistics/tx_bytes","999999");Files.delete(link);Files.createSymbolicLink(link,temp.resolve("sys/devices/net-two"));assertNull(sample(c,6).get("network.if2.receive.rate").value());
    }
    @Test void diskSectorsUse512BytesAndEveryNumericFieldIsValidated()throws Exception{
        assertArrayEquals(new Long[]{1536L,3584L},SystemMetrics.diskSectors("1 2 3 4 5 6 7 8 9 10 11"));
        assertArrayEquals(new Long[]{null,null},SystemMetrics.diskSectors("1 bad 3 4 5 6 7 8 9 10 11"));
        assertArrayEquals(new Long[]{null,null},SystemMetrics.diskSectors("1 2 9223372036854775807 4 5 6 7 8 9 10 11"));
        file("sys/block/sda/dev","8:0");file("sys/block/sda/stat","1 2 3 4 5 6 7 8 9 10 11");var c=collector();sample(c,1);file("sys/block/sda/stat","1 2 13 4 5 6 27 8 9 10 11");var values=sample(c,6);
        assertEquals(1024d,values.get("disk.sda.read.rate").value());assertEquals(2048d,values.get("disk.sda.write.rate").value());
    }
    @Test void missingDevicesAreExplicitlyUnavailableAndRamLoopDevicesExcluded()throws Exception{
        network(5,10);file("sys/block/loop0/stat","1 2 3 4 5 6 7 8 9 10 11");file("sys/block/ram0/stat","1 2 3 4 5 6 7 8 9 10 11");var c=collector();var values=sample(c,1);assertTrue(values.keySet().stream().noneMatch(id->id.startsWith("disk.")));
        Files.move(temp.resolve("sys/class/net/eth0"),temp.resolve("removed"));values=sample(c,6);assertEquals(MetricSample.State.UNAVAILABLE,values.get("network.if2.receive.total").state());
        assertEquals(MetricSample.State.UNAVAILABLE,values.get("gpu.telemetry.status").state());assertEquals(MetricSample.State.UNAVAILABLE,values.get("sensor.telemetry.status").state());
    }
    @Test void gpuAndSensorsConvertUnitsAndDoNotClampMissingOrInvalidValues()throws Exception{
        file("sys/class/drm/card0/device/mem_info_vram_total","10000");file("sys/class/drm/card0/device/mem_info_vram_used","4000");file("sys/class/drm/card0/device/gpu_busy_percent","0");file("sys/class/drm/card0/device/hwmon/hwmon0/temp1_input","55000");file("sys/class/drm/card0/device/hwmon/hwmon0/power1_average","123000000");file("sys/class/drm/card0/device/hwmon/hwmon0/fan1_input","1200");
        file("sys/class/hwmon/hwmon0/temp1_input","-5000");file("sys/class/hwmon/hwmon0/fan1_input","0");file("sys/class/hwmon/hwmon0/power1_average","1000000");var c=collector();var values=sample(c,1);
        assertEquals(0d,values.get("gpu.card0.load").value());assertEquals(55d,values.get("gpu.card0.temperature").value());assertEquals(123d,values.get("gpu.card0.power").value());assertEquals(-5d,values.get("sensor.hwmon0.temp1").value());assertEquals(0d,values.get("sensor.hwmon0.fan1").value());assertEquals(1d,values.get("sensor.hwmon0.power1").value());
        file("sys/class/drm/card0/device/gpu_busy_percent","101");file("sys/class/drm/card0/device/mem_info_vram_used","20000");values=sample(c,6);assertNull(values.get("gpu.card0.load").value());assertNull(values.get("gpu.card0.memory.used").value());
    }
    @Test void nvidiaCsvUsesMiBAndFanPercentRatherThanRpm(){
        var c=collector();var values=new HashMap<String,MetricSample>();assertTrue(c.nvidiaRows(values,"0, 25, 100, 50, 60, 120.5, 40, Example GPU\n",now));
        assertTrue(values.get("gpu.card100.load").label().contains("Example GPU"));
        assertEquals(100*1048576d,values.get("gpu.card100.memory.total").value());assertEquals(MetricSample.Unit.PERCENT,values.get("gpu.card100.fan").unit());assertEquals(40d,values.get("gpu.card100.fan").value());
        values.clear();c.nvidiaRows(values,"0, N/A, 100, 50, 60, [Not Supported], N/A, Example GPU\n",now);assertNull(values.get("gpu.card100.load").value());assertNull(values.get("gpu.card100.power").value());
    }
    @Test void sourcesStayBoundedAcrossDeviceChurn()throws Exception{
        var c=collector();int maximum=0;for(int i=1;i<=100;i++){network(i,i);file("sys/class/net/eth0/ifindex",Integer.toString(i));maximum=Math.max(maximum,sample(c,i*5L).size());}assertTrue(maximum<=240);
    }
    @Test void scopeRequiresExplicitHostDeclaration(){assertEquals(MetricSample.Scope.UNKNOWN,SystemMetrics.configuredScope(new MockEnvironment()));assertEquals(MetricSample.Scope.HOST,SystemMetrics.configuredScope(new MockEnvironment().withProperty("dashboard.telemetry.scope","HOST")));assertThrows(IllegalArgumentException.class,()->SystemMetrics.configuredScope(new MockEnvironment().withProperty("dashboard.telemetry.scope","CONTAINER")));}
    @Test void elapsedRequiresMonotonicPositiveBoundedInterval(){assertFalse(SystemMetrics.elapsed(1,1));assertFalse(SystemMetrics.elapsed(2,1));assertFalse(SystemMetrics.elapsed(0,15_000_000_001L));assertTrue(SystemMetrics.elapsed(0,15_000_000_000L));}
}
