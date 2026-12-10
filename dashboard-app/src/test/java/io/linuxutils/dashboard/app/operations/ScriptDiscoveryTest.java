package io.linuxutils.dashboard.app.operations;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;

class ScriptDiscoveryTest {
    @TempDir Path temp;
    Path entry(Path root,String file) throws Exception {Path p=root.resolve("scripts/ai/local-agent/"+file);Files.createDirectories(p.getParent());Files.writeString(p,"exit 0");return p;}
    MockEnvironment environment(Path base){return new MockEnvironment().withProperty("dashboard.scripts.base-dir",base.toString());}
    @Test void siblingCheckoutsWorkWithoutMachineSpecificSettings() throws Exception {
        Path app=Files.createDirectory(temp.resolve("dashboard"));Path expected=entry(temp.resolve("LinuxUtils"),"manage-agent.sh");
        var result=new ScriptDiscovery(environment(app),Map.of()).find("ai-manager");
        assertEquals(expected.toString(),result.selectedPath());assertEquals("LinuxUtils discovery",result.source());assertEquals(6,result.searchedPaths().size());
    }
    @Test void lowercaseSiblingCheckoutWorksAndTakesPrecedence() throws Exception {
        Path app=Files.createDirectory(temp.resolve("dashboard"));
        entry(temp.resolve("LinuxUtils"),"manage-agent.sh");
        Path expected=entry(temp.resolve("linux-utils"),"manage-agent.sh");
        var result=new ScriptDiscovery(environment(app),Map.of()).find("ai-manager");
        assertEquals(expected.toString(),result.selectedPath());
        assertEquals(expected.toString(),result.searchedPaths().getFirst());
    }
    @Test void configuredRootWinsAndEveryCandidateIsVisible() throws Exception {
        Path app=Files.createDirectory(temp.resolve("dashboard"));entry(temp.resolve("LinuxUtils"),"manage-agent.sh");Path chosen=entry(temp.resolve("custom"),"manage-agent.sh");
        var result=new ScriptDiscovery(environment(app).withProperty("dashboard.scripts.linux-utils-root","../custom"),Map.of()).find("ai-manager");
        assertEquals(chosen.toString(),result.selectedPath());assertEquals(7,result.searchedPaths().size());assertEquals(chosen.toString(),result.searchedPaths().getFirst());
    }
    @Test void individualOverrideWinsAndMissingOverrideNeverFallsBack() throws Exception {
        Path app=Files.createDirectory(temp.resolve("dashboard"));entry(temp.resolve("LinuxUtils"),"manage-agent.sh");Path override=Files.writeString(temp.resolve("override.sh"),"exit 0");
        var good=new ScriptDiscovery(environment(app),Map.of("ai-manager","../override.sh")).find("ai-manager");assertEquals(override.toString(),good.selectedPath());assertEquals("explicit override",good.source());
        var missing=new ScriptDiscovery(environment(app),Map.of("ai-manager","../missing.sh")).find("ai-manager");assertNull(missing.selectedPath());assertEquals(1,missing.searchedPaths().size());assertNotNull(missing.reason());
    }
    @Test void linksAreRejectedIncludingParentDirectories() throws Exception {
        Path app=Files.createDirectory(temp.resolve("dashboard"));Path real=entry(temp.resolve("actual"),"manage-agent.sh");Files.createSymbolicLink(temp.resolve("LinuxUtils"),temp.resolve("actual"));
        assertNull(new ScriptDiscovery(environment(app),Map.of()).find("ai-manager").selectedPath());
        Path link=temp.resolve("manager.sh");Files.createSymbolicLink(link,real);assertNull(new ScriptDiscovery(environment(app),Map.of("ai-manager",link.toString())).find("ai-manager").selectedPath());
    }
    @Test void lookupNeverSearchesUnregisteredNamesOrNestedDirectories() throws Exception {
        Path app=Files.createDirectory(temp.resolve("dashboard"));entry(temp.resolve("somewhere/deep/LinuxUtils"),"manage-agent.sh");var lookup=new ScriptDiscovery(environment(app),Map.of());
        assertNull(lookup.find("ai-manager").selectedPath());assertThrows(IllegalArgumentException.class,()->lookup.find("../../anything"));
    }
    @Test void photoPreviewAndApplyStaySeparateAndCannotEscapeConfiguredRoots() throws Exception {
        Path script=Files.writeString(temp.resolve("organizer.sh"),"exit 0");
        var catalog=new ScriptCatalog(environment(temp).withProperty("dashboard.scripts.photo-organizer",script.toString()).withProperty("dashboard.operations.allowed-roots[0]",temp.toString()));
        var input=Map.of("input.source",temp.resolve("source").toString(),"input.target",temp.resolve("archive").toString());
        var preview=catalog.prepare("photos.organize-preview",input);assertFalse(preview.argv().contains("--apply"));assertEquals("10000",preview.argv().get(preview.argv().indexOf("--max-files")+1));assertEquals(io.linuxutils.dashboard.api.OperationSpec.Mode.READ_ONLY,preview.definition().spec().mode());
        var apply=catalog.prepare("photos.organize",input);assertTrue(apply.argv().contains("--apply"));assertEquals(io.linuxutils.dashboard.api.OperationSpec.Mode.MUTATION,apply.definition().spec().mode());
        assertThrows(IllegalArgumentException.class,()->catalog.prepare("photos.organize",Map.of("input.source","/outside","input.target",temp.toString())));
        Path link=temp.resolve("unsafe");Files.createSymbolicLink(link,Path.of("/outside"));
        assertThrows(IllegalArgumentException.class,()->catalog.prepare("photos.organize",Map.of("input.source",link.toString(),"input.target",temp.toString())));
    }
    @Test void workspaceApprovalIsFixedToProjectAndDistinctAccessStorageChoices() throws Exception {
        Path script=Files.writeString(temp.resolve("restrict.sh"),"exit 0");
        var catalog=new ScriptCatalog(environment(temp).withProperty("dashboard.scripts.ai-restrict",script.toString()).withProperty("dashboard.operations.allowed-roots[0]",temp.toString()));
        var readonly=catalog.prepare("workspace.open-readonly-direct",Map.of("input.project",temp.toString()));
        assertEquals(List.of("--approve","WORKSPACE","open",temp.toString()),readonly.argv().subList(2,6));assertFalse(readonly.argv().contains("--write"));assertFalse(readonly.argv().contains("--ram"));
        var writable=catalog.prepare("workspace.open-write-ram",Map.of("input.project",temp.toString(),"input.size","2"));
        assertEquals(List.of("--approve","WORKSPACE","open",temp.toString(),"--write","--ram","2"),writable.argv().subList(2,9));
        assertThrows(IllegalArgumentException.class,()->catalog.prepare("workspace.open-write-ram",Map.of("input.project",temp.toString(),"input.size","65")));
        assertThrows(IllegalArgumentException.class,()->catalog.prepare("workspace.open-write-direct",Map.of("input.project","/outside")));
        assertThrows(IllegalArgumentException.class,()->catalog.prepare("workspace.open-write-direct",Map.of("input.project",temp.toString(),"command","remove")));
        assertEquals(List.of("finish","--expect-source",temp.toString()),catalog.prepare("workspace.finish",Map.of("input.project",temp.toString())).argv().subList(2,5));
        assertThrows(IllegalArgumentException.class,()->catalog.prepare("workspace.finish",Map.of("input.project","/outside")));
        assertThrows(IllegalStateException.class,()->catalog.prepare("workspace.editor",Map.of()));
    }
    @Test void catalogKeepsCreationInteractiveAndCacheArgumentsTyped() throws Exception {
        Path app=Files.createDirectory(temp.resolve("dashboard"));Path checkout=temp.resolve("LinuxUtils");entry(checkout,"manage-agent.sh");entry(checkout,"install-agent.sh");entry(checkout,"restrict-agent.sh");entry(checkout,"agent-monitor.py");
        var catalog=new ScriptCatalog(environment(app));
        var setup=catalog.views().stream().filter(x->x.id().equals("ai.setup")).findFirst().orElseThrow();assertFalse(setup.available());assertTrue(setup.reason().contains("Interactive terminal"));assertNotNull(setup.discovery().selectedPath());
        assertThrows(IllegalStateException.class,()->catalog.prepare("workspace.create",Map.of()));
        assertThrows(IllegalArgumentException.class,()->catalog.prepare("ai.cache",Map.of("input.cache","q4_0;whoami")));
        var cache=catalog.prepare("ai.cache",Map.of("input.cache","q4_0"));assertEquals(List.of("cache","q4_0"),cache.argv().subList(2,4));
        assertTrue(catalog.resolveScript("ai-monitor").toString().endsWith("agent-monitor.py"));
        assertEquals("/usr/bin/python3",catalog.prepare("ai.readings",Map.of()).argv().getFirst());
    }
}
