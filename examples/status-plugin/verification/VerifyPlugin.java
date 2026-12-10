import io.linuxutils.dashboard.api.DashboardPlugin;
import io.linuxutils.dashboard.api.MetricSample;
import java.time.Instant;
import java.util.ServiceLoader;

/** Verifies the independently packaged extension, without putting its class on a host source path. */
public class VerifyPlugin {
    public static void main(String[] args) throws Exception {
        var plugins = ServiceLoader.load(DashboardPlugin.class).stream().map(ServiceLoader.Provider::get).toList();
        if (plugins.size() != 1) throw new AssertionError("Expected exactly one synthetic extension");
        var plugin = plugins.getFirst();
        plugin.descriptor().requireCompatible();
        if (!plugin.descriptor().id().equals("example.status")) throw new AssertionError("Wrong provider");
        var sample = plugin.metricSources().getFirst().collect(Instant.EPOCH).getFirst();
        if (!sample.source().startsWith("Synthetic") || sample.state() != MetricSample.State.AVAILABLE
                || sample.unit() != MetricSample.Unit.COUNT || sample.value() != 1.0)
            throw new AssertionError("Invalid fixture sample");
        System.out.println("PASS: separate synthetic plugin JAR discovered through the public API");
    }
}
