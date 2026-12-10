package io.linuxutils.dashboard.app.operations;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;

class OperationJobsTest {
    @TempDir Path root;
    ScriptCatalog catalog(String key,String body) throws Exception {
        Path script=root.resolve(key+".sh");Files.writeString(script,body);
        return new ScriptCatalog(new MockEnvironment().withProperty("dashboard.scripts."+key,script.toString())
            .withProperty("dashboard.operations.allowed-roots[0]",root.toString()));
    }
    Map<String,String> folders(){return Map.of("input.left",root.toString(),"input.right",root.toString());}
    OperationJobs.JobView waitFor(OperationJobs jobs,String id) throws Exception {
        for(int i=0;i<200;i++){var job=jobs.job("admin",id);if(!Set.of("QUEUED","RUNNING").contains(job.state()))return job;Thread.sleep(20);}
        fail("Job did not reach a terminal state");return null;
    }
    @Test void fixedArgvPreservesLiteralPathsAndRejectsUnknownInput() throws Exception {
        var catalog=catalog("file-compare","#!/bin/bash\nprintf '%s\\n' \"$@\"\n");
        Path name=root.resolve("literal $(touch injected)");Files.createDirectory(name);
        var prepared=catalog.prepare("files.compare",Map.of("input.left",name.toString(),"input.right",root.toString()));
        assertEquals(name.toString(),prepared.argv().get(2));
        assertThrows(IllegalArgumentException.class,()->catalog.prepare("files.compare",Map.of("command","whoami")));
        assertThrows(IllegalArgumentException.class,()->catalog.prepare("files.compare",Map.of("input.left","/etc","input.right",root.toString())));
    }
    @Test void linksAndParentTraversalCannotEscapeAllowedRoots() throws Exception {
        var catalog=catalog("file-compare","exit 0");Path link=root.resolve("link");Files.createSymbolicLink(link,Path.of("/etc"));
        assertThrows(IllegalArgumentException.class,()->catalog.prepare("files.compare",Map.of("input.left",link.toString(),"input.right",root.toString())));
        assertThrows(IllegalArgumentException.class,()->catalog.prepare("files.compare",Map.of("input.left",root.resolve("../outside").toString(),"input.right",root.toString())));
    }
    @Test void prefixSiblingIsNotInsideAllowedRoot() throws Exception {
        var catalog=catalog("file-compare","exit 0");
        Path sibling=root.resolveSibling(root.getFileName()+"-backup");Files.createDirectories(sibling);
        try {
            assertThrows(IllegalArgumentException.class,()->catalog.prepare("files.compare",Map.of("input.left",sibling.toString(),"input.right",root.toString())));
        } finally {Files.delete(sibling);}
    }
    @Test void plansAreSingleUseAndOwnedByTheRequester() throws Exception {
        var catalog=catalog("file-compare","printf 'actual output'; exit 1");
        try(var jobs=new AutoCloseableJobs(catalog)){
            var plan=jobs.value.plan("admin","files.compare",folders());
            assertEquals("READ_ONLY",plan.mode());
            assertThrows(IllegalStateException.class,()->jobs.value.execute("other",plan.id()));
            var started=jobs.value.execute("admin",plan.id());
            assertThrows(IllegalStateException.class,()->jobs.value.execute("admin",plan.id()));
            var done=waitFor(jobs.value,started.id());assertEquals("SUCCEEDED",done.state());assertEquals(1,done.exitCode());assertTrue(done.output().contains("actual output"));assertFalse(done.toString().contains("actual output"));
            assertThrows(IllegalArgumentException.class,()->jobs.value.job("other",started.id()));
        }
    }
    @Test void changingEntrypointAfterPreviewRequiresNewPlan() throws Exception {
        var catalog=catalog("file-compare","exit 0");try(var jobs=new AutoCloseableJobs(catalog)){
            var plan=jobs.value.plan("admin","files.compare",folders());Files.writeString(root.resolve("file-compare.sh"),"exit 9");
            assertThrows(IllegalStateException.class,()->jobs.value.execute("admin",plan.id()));
        }
    }
    @Test void childEnvironmentCannotInheritShellInjectionHooksAndStdinIsClosed() throws Exception {
        var catalog=catalog("file-compare","printf '%s' \"${BASH_ENV-unset}\"; if read -r line; then exit 5; fi");
        try(var jobs=new AutoCloseableJobs(catalog)){
            var plan=jobs.value.plan("admin","files.compare",folders());var started=jobs.value.execute("admin",plan.id());
            var done=waitFor(jobs.value,started.id());assertEquals("SUCCEEDED",done.state());assertEquals("unset",done.output());
        }
    }
    @Test void outputLimitStopsTheCommandAndBoundsRetainedBytes() throws Exception {
        var catalog=catalog("file-compare","head -c 1000000 /dev/zero");try(var jobs=new AutoCloseableJobs(catalog)){
            var started=jobs.value.execute("admin",jobs.value.plan("admin","files.compare",folders()).id());var done=waitFor(jobs.value,started.id());
            assertEquals("OUTPUT_LIMIT",done.state());assertTrue(done.output().length()<=65536);
        }
    }
    @Test void cancellationStopsOnlyAnOwnedJob() throws Exception {
        var catalog=catalog("file-compare","sleep 30");try(var jobs=new AutoCloseableJobs(catalog)){
            var started=jobs.value.execute("admin",jobs.value.plan("admin","files.compare",folders()).id());
            assertThrows(IllegalArgumentException.class,()->jobs.value.cancel("other",started.id()));
            assertEquals("CANCELLED",jobs.value.cancel("admin",started.id()).state());
        }
    }
    @Test void missingScriptsAndUnadaptedInteractiveActionsAreUnavailable() {
        var catalog=new ScriptCatalog(new MockEnvironment());
        assertTrue(catalog.views().stream().noneMatch(ScriptCatalog.ActionView::available));
        assertThrows(IllegalStateException.class,()->catalog.prepare("ai.start",Map.of()));
    }
    @Test void deploymentDrainIsAtomicAgainstNewJobsAndRejectsActiveWork() throws Exception {
        var catalog=catalog("file-compare","sleep 30");try(var wrapper=new AutoCloseableJobs(catalog)){
            var jobs=wrapper.value;var started=jobs.execute("admin",jobs.plan("admin","files.compare",folders()).id());
            assertThrows(IllegalStateException.class,jobs::drain);jobs.cancel("admin",started.id());
        }
        var idle=new OperationJobs(catalog);try{var plan=idle.plan("admin","files.compare",folders());idle.drain();assertThrows(IllegalStateException.class,()->idle.execute("admin",plan.id()));assertThrows(IllegalStateException.class,()->idle.plan("admin","files.compare",folders()));}finally{idle.close();}
    }
    @Test void expiredPlansCannotRun() throws Exception {
        var catalog=catalog("file-compare","exit 0");
        var current=new java.util.concurrent.atomic.AtomicReference<>(java.time.Instant.parse("2026-01-01T00:00:00Z"));
        var clock=new java.time.Clock(){public java.time.ZoneId getZone(){return java.time.ZoneOffset.UTC;}public java.time.Clock withZone(java.time.ZoneId zone){return this;}public java.time.Instant instant(){return current.get();}};
        var jobs=new OperationJobs(catalog,3600,clock);
        try{var plan=jobs.plan("admin","files.compare",folders());current.set(current.get().plusSeconds(121));assertThrows(IllegalStateException.class,()->jobs.execute("admin",plan.id()));}finally{jobs.close();}
    }
    @Test void configuredDeadlineTerminatesLongRunningCommands() throws Exception {
        var catalog=catalog("file-compare","sleep 30");var jobs=new OperationJobs(catalog,1,java.time.Clock.systemUTC());
        try{var started=jobs.execute("admin",jobs.plan("admin","files.compare",folders()).id());assertEquals("TIMED_OUT",waitFor(jobs,started.id()).state());}finally{jobs.close();}
    }

    private static class AutoCloseableJobs implements AutoCloseable {
        final OperationJobs value;AutoCloseableJobs(ScriptCatalog catalog){value=new OperationJobs(catalog);}
        public void close(){value.close();}
    }
}
