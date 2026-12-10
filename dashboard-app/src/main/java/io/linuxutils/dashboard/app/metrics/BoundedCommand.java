package io.linuxutils.dashboard.app.metrics;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;

/** Fixed, host-registered probes only; bounded output, lifetime and inherited environment. */
final class BoundedCommand {
    private BoundedCommand() {}
    static String run(List<String> argv, Duration timeout, int limit) throws Exception {
        if(argv.isEmpty() || timeout.isNegative() || timeout.isZero() || limit<1 || limit>1048576)
            throw new IllegalArgumentException("Invalid probe bounds");
        var builder=new ProcessBuilder(argv).redirectErrorStream(true);
        var inherited=new HashMap<String,String>();
        for(String key:List.of("HOME","USER","LOGNAME","XDG_RUNTIME_DIR","DBUS_SESSION_BUS_ADDRESS"))
            if(builder.environment().containsKey(key))inherited.put(key,builder.environment().get(key));
        builder.environment().clear();builder.environment().putAll(inherited);
        builder.environment().put("PATH","/usr/local/bin:/usr/bin:/bin");
        builder.environment().put("LANG","C.UTF-8");
        Process process=builder.start();process.getOutputStream().close();
        var reader=new FutureTask<byte[]>(()->process.getInputStream().readNBytes(limit+1));
        Thread.ofVirtual().name("bounded-metric-probe").start(reader);
        try {
            byte[] output=reader.get(timeout.toMillis(),TimeUnit.MILLISECONDS);
            if(output.length>limit)throw new IOException("Probe output limit exceeded");
            if(!process.waitFor(1000,TimeUnit.MILLISECONDS))throw new TimeoutException("Probe timed out");
            if(process.exitValue()!=0)throw new IOException("Probe unavailable");
            return new String(output,StandardCharsets.UTF_8);
        } finally {
            process.descendants().forEach(p->{if(p.isAlive())p.destroyForcibly();});
            if(process.isAlive())process.destroyForcibly();
            process.getInputStream().close();reader.cancel(true);
        }
    }
}
