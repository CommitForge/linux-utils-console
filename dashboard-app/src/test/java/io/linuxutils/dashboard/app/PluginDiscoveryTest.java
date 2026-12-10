package io.linuxutils.dashboard.app;

import static org.junit.jupiter.api.Assertions.*;
import io.linuxutils.dashboard.api.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class PluginDiscoveryTest {
    static final AtomicInteger constructions=new AtomicInteger();
    @DashboardExtension("example.status")
    public static class Example implements DashboardPlugin {
        Example(){constructions.incrementAndGet();}
        public Descriptor descriptor(){return new Descriptor("example.status","Example","1.0",API_MAJOR);}
        public PluginContributions contributions(){return PluginContributions.empty();}
    }
    public static class Unidentified extends Example {}
    private static ServiceLoader.Provider<DashboardPlugin> provider(Class<? extends DashboardPlugin> type){
        return new ServiceLoader.Provider<>(){
            public Class<? extends DashboardPlugin> type(){return type;}
            public DashboardPlugin get(){return type==Example.class?new Example():new Unidentified();}
        };
    }
    @Test void discoveryDoesNotConstructUnapprovedProvider(){
        constructions.set(0);var registry=new PluginRegistry(DashboardPlugin.API_MAJOR);
        PluginDiscovery.register(List.of(provider(Example.class)),registry,new PluginActivation(List.of()));
        assertEquals(0,constructions.get());assertEquals(0,registry.size());
        assertTrue(registry.activationDecisions().get("example.status").contains("not allowlisted"));
    }
    @Test void approvedProviderIsConstructedAndRegisteredOnce(){
        constructions.set(0);var registry=new PluginRegistry(DashboardPlugin.API_MAJOR);
        PluginDiscovery.register(List.of(provider(Example.class)),registry,new PluginActivation(List.of("example.status")));
        assertEquals(1,constructions.get());assertEquals(1,registry.size());
    }
    @Test void missingMetadataIsRefusedWithoutConstructing(){
        constructions.set(0);var registry=new PluginRegistry(DashboardPlugin.API_MAJOR);
        var activation=new PluginActivation(List.of("example.status"));
        PluginDiscovery.register(List.of(provider(Unidentified.class)),registry,activation);
        assertEquals(0,constructions.get());assertEquals(0,registry.size());
        assertTrue(activation.allowlistedButMissing().contains("example.status"));
    }
}
