package io.linuxutils.dashboard.app;

import io.linuxutils.dashboard.api.*;
import java.util.*;

/** Inspect provider metadata before running any provider constructor. Plugins remain trusted code. */
final class PluginDiscovery {
    private PluginDiscovery() {}
    static void register(Iterable<ServiceLoader.Provider<DashboardPlugin>> providers,
                         PluginRegistry registry,PluginActivation activation){
        var discovered=new ArrayList<String>();int count=0;
        for(var provider:providers){
            if(++count>128)throw new IllegalStateException("Plugin discovery bound exceeded");
            var annotation=provider.type().getAnnotation(DashboardExtension.class);
            if(annotation==null){registry.recordRefused("provider.unidentified"+count,"missing discovery identity");continue;}
            String id=MetricSample.identifier(annotation.value());discovered.add(id);
            if(!activation.allows(id)){registry.recordRefused(id,"not allowlisted at host");continue;}
            DashboardPlugin plugin=provider.get();
            if(!id.equals(plugin.descriptor().id()))throw new IllegalStateException("Plugin discovery identity mismatch");
            if(activation.decide(plugin,true))registry.register(plugin);
        }
        activation.reconcileMissing(discovered);
    }
}
