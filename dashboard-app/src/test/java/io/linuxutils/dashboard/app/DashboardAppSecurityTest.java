package io.linuxutils.dashboard.app;

import com.jayway.jsonpath.JsonPath;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "dashboard.user=admin", "dashboard.password=admin-fixture-password",
        "dashboard.viewer.user=viewer", "dashboard.viewer.password=viewer-fixture-password",
        "dashboard.operator.user=operator", "dashboard.operator.password=operator-fixture-password"
})
class DashboardAppSecurityTest {
    private static Path operationRoot;
    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry registry) throws Exception {
        Path directory = Files.createTempDirectory("dashboard-auth-test");
        operationRoot=directory;
        Path script=directory.resolve("synthetic-operation.sh");Files.writeString(script,"printf 'synthetic operation output'; exit 0");
        registry.add("dashboard.scripts.file-compare",()->script.toString());
        registry.add("dashboard.operations.allowed-roots[0]",()->directory.toString());
        registry.add("dashboard.config.file", () -> directory.resolve("revisions.tsv").toString());
    }

    @Autowired WebApplicationContext context;
    @Autowired VersionedConfigStore store;
    @Autowired TelemetryService telemetry;
    MockMvc mvc;

    @BeforeEach void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    MockHttpSession login(String user) throws Exception {
        return (MockHttpSession) mvc.perform(formLogin().user(user).password(user + "-fixture-password"))
                .andExpect(authenticated().withUsername(user)).andReturn().getRequest().getSession(false);
    }

    long revision() {
        var history = store.all();
        return history.isEmpty() ? 0 : history.getLast().revision();
    }

    String preference(String key, String value, long expected) {
        return "{\"section\":\"appearance\",\"key\":\"" + key + "\",\"value\":\"" + value
                + "\",\"expectedRevision\":" + expected + "}";
    }

    @Test void operationExecutionRequiresRoleCsrfSingleUsePlanAndOwner() throws Exception {
        var viewer=login("viewer");var operator=login("operator");var admin=login("admin");
        mvc.perform(get("/api/operations/catalog").session(viewer)).andExpect(status().isForbidden());
        mvc.perform(get("/api/operations/catalog").session(operator)).andExpect(status().isOk());
        String body="{\"operationId\":\"files.compare\",\"values\":{\"input.left\":\""+operationRoot+"\",\"input.right\":\""+operationRoot+"\"}}";
        mvc.perform(post("/api/operations/plan").session(operator).contentType("application/json").content(body)).andExpect(status().isForbidden());
        var result=mvc.perform(post("/api/operations/plan").session(operator).with(csrf()).contentType("application/json").content(body)).andExpect(status().isOk()).andReturn();
        String plan=JsonPath.read(result.getResponse().getContentAsString(),"$.id");String execute="{\"planId\":\""+plan+"\"}";
        mvc.perform(post("/api/operations/execute").session(admin).with(csrf()).contentType("application/json").content(execute)).andExpect(status().isConflict());
        result=mvc.perform(post("/api/operations/execute").session(operator).with(csrf()).contentType("application/json").content(execute)).andExpect(status().isOk()).andReturn();
        String job=JsonPath.read(result.getResponse().getContentAsString(),"$.id");
        mvc.perform(post("/api/operations/execute").session(operator).with(csrf()).contentType("application/json").content(execute)).andExpect(status().isConflict());
        mvc.perform(get("/api/operations/jobs/"+job).session(admin)).andExpect(status().isBadRequest());
        for(int i=0;i<50;i++){result=mvc.perform(get("/api/operations/jobs/"+job).session(operator)).andExpect(status().isOk()).andReturn();if("SUCCEEDED".equals(JsonPath.read(result.getResponse().getContentAsString(),"$.state")))break;Thread.sleep(20);}
        assertEquals("synthetic operation output",JsonPath.read(result.getResponse().getContentAsString(),"$.output"));
    }

    @Test void namedMetricAndPreferenceParametersBindWithoutCompilerMetadata() throws Exception {
        var at=java.time.Instant.now();
        telemetry.registerSource("review.test.metric", "Test metric", io.linuxutils.dashboard.api.MetricSample.Unit.PERCENT);
        telemetry.record("review.test.metric", new io.linuxutils.dashboard.api.MetricSample("review.test.metric", "Test metric",
            io.linuxutils.dashboard.api.MetricSample.Unit.PERCENT, 25d, io.linuxutils.dashboard.api.MetricSample.State.AVAILABLE,
            io.linuxutils.dashboard.api.MetricSample.Scope.PROCESS, at, "Synthetic test fixture"));
        var session=login("admin");
        mvc.perform(get("/api/metrics/samples/review.test.metric").session(session))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].value").value(25));
        mvc.perform(get("/api/metrics/summary/review.test.metric").param("start",String.valueOf(at.getEpochSecond()-1))
            .param("end",String.valueOf(at.getEpochSecond()+1)).session(session)).andExpect(status().isOk());
        mvc.perform(post("/api/config/append").session(session).with(csrf()).contentType("application/json")
            .content(preference("density","compact",revision()))).andExpect(status().isOk());
        mvc.perform(get("/api/config/latest/appearance/density").session(session))
            .andExpect(status().isOk()).andExpect(jsonPath("$.value").value("compact"));
    }

    @Test void errorDispatchPreservesUnauthorizedStatusInsteadOfRedirectingToLogin() throws Exception {
        mvc.perform(get("/error").with(request -> { request.setDispatcherType(jakarta.servlet.DispatcherType.ERROR); return request; })
            .requestAttr(jakarta.servlet.RequestDispatcher.ERROR_STATUS_CODE,401))
            .andExpect(status().isUnauthorized());
    }

    @Test void apiUses401AndBrowserUsesLoginRedirect() throws Exception {
        mvc.perform(get("/api/metrics/sources")).andExpect(status().isUnauthorized());
        mvc.perform(get("/")).andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/login"));
    }

    @Test void loginAndStaticAssetsKeepSecurityHeaders() throws Exception {
        mvc.perform(get("/login")).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("_csrf")))
                .andExpect(header().string("X-Frame-Options", "DENY"));
        mvc.perform(get("/assets/login.css")).andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().exists("Content-Security-Policy"));
    }

    @Test void wrongPasswordDoesNotCreateAuthenticatedSession() throws Exception {
        mvc.perform(formLogin().user("admin").password("wrong-fixture-password"))
                .andExpect(unauthenticated()).andExpect(redirectedUrl("/login?error"));
    }

    @Test void loginAlsoRequiresCsrf() throws Exception {
        mvc.perform(post("/login").param("username", "admin").param("password", "admin-fixture-password"))
                .andExpect(status().isForbidden()).andExpect(unauthenticated());
    }

    @Test void sessionWorksWithoutResendingPasswordAndBasicIsDisabled() throws Exception {
        MockHttpSession session = login("viewer");
        mvc.perform(get("/api/metrics/sources").session(session)).andExpect(status().isOk());
        mvc.perform(get("/api/session").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("viewer"))
                .andExpect(jsonPath("$.roles[0]").value("VIEWER"));
        mvc.perform(get("/api/metrics/sources").with(httpBasic("admin", "admin-fixture-password")))
                .andExpect(status().isUnauthorized());
    }

    @Test void viewerAndOperatorCannotReadAdminConfigurationOrDiagnostics() throws Exception {
        for (String user : new String[]{"viewer", "operator"}) {
            MockHttpSession session = login(user);
            mvc.perform(get("/api/config/history").session(session)).andExpect(status().isForbidden());
            mvc.perform(get("/api/diagnostics/export").session(session)).andExpect(status().isForbidden());
            mvc.perform(get("/api/plugins/contributions").session(session)).andExpect(status().isForbidden());
            mvc.perform(post("/api/config/append").session(session).with(csrf())
                    .contentType("application/json").content(preference("theme", "dark", revision())))
                    .andExpect(status().isForbidden());
        }
    }

    @Test void adminWritesRequireValidCsrfEvenWithAuthenticatedCookie() throws Exception {
        MockHttpSession session = login("admin");
        long before = revision();
        String body = preference("theme", "dark", before);
        mvc.perform(post("/api/config/append").session(session).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/config/append").session(session).with(csrf().useInvalidToken())
                .contentType("application/json").content(body)).andExpect(status().isForbidden());
        assertEquals(before, revision());
    }

    @Test void realTokenEndpointSupportsSameOriginClientWrite() throws Exception {
        MockHttpSession session = login("admin");
        String tokenJson = mvc.perform(get("/api/session/csrf").session(session))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String header = JsonPath.read(tokenJson, "$.headerName");
        String token = JsonPath.read(tokenJson, "$.token");
        long before = revision();
        mvc.perform(post("/api/config/append").session(session).header(header, token)
                .contentType("application/json").content(preference("theme", "dark", before)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(before + 1))
                .andExpect(jsonPath("$.actor").value("admin"));
    }

    @Test void unknownSettingsAndSecretInputAreRejectedBeforeStorage() throws Exception {
        MockHttpSession session = login("admin");
        long before = revision();
        for (String body : new String[]{
                "{\"section\":\"system\",\"key\":\"command\",\"value\":\"shell\",\"expectedRevision\":0}",
                "{\"section\":\"appearance\",\"key\":\"theme\",\"value\":\"dark\",\"secret\":true,\"expectedRevision\":0}",
                "{\"section\":\"appearance\",\"key\":\"theme\",\"value\":\"unsupported\",\"expectedRevision\":0}",
                "{\"section\":\"appearance\",\"key\":\"theme\",\"value\":null,\"expectedRevision\":0}"}) {
            mvc.perform(post("/api/config/append").session(session).with(csrf())
                    .contentType("application/json").content(body)).andExpect(status().isBadRequest());
        }
        assertEquals(before, revision());
    }

    @Test void staleUpdateCannotOverwriteAndRestoreCreatesNewRevision() throws Exception {
        MockHttpSession session = login("admin");
        long before = revision();
        mvc.perform(post("/api/config/append").session(session).with(csrf()).contentType("application/json")
                .content(preference("theme", "light", before))).andExpect(status().isOk());
        mvc.perform(post("/api/config/append").session(session).with(csrf()).contentType("application/json")
                .content(preference("theme", "dark", before))).andExpect(status().isConflict());
        mvc.perform(post("/api/config/restore").session(session).with(csrf()).contentType("application/json")
                .content("{\"sourceRevision\":" + (before + 1) + ",\"expectedRevision\":" + (before + 1) + "}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(before + 2))
                .andExpect(jsonPath("$.value").value("light"));
    }

    @Test void missingExpectedRevisionAndUnknownMutationAreRefused() throws Exception {
        MockHttpSession session = login("admin");
        mvc.perform(post("/api/config/append").session(session).with(csrf()).contentType("application/json")
                .content("{\"section\":\"appearance\",\"key\":\"theme\",\"value\":\"dark\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/unregistered-action").session(session).with(csrf())).andExpect(status().isForbidden());
    }

    @Test void loginRotatesExistingSessionId() throws Exception {
        MockHttpSession prior = new MockHttpSession();
        String oldId = prior.getId();
        var result = mvc.perform(post("/login").session(prior).with(csrf())
                .with(request -> { request.setRequestedSessionId(oldId); request.setRequestedSessionIdValid(true); return request; })
                .param("username", "admin").param("password", "admin-fixture-password"))
                .andExpect(authenticated()).andReturn();
        assertNotEquals(oldId, result.getRequest().getSession(false).getId());
    }

    @Test void logoutRequiresCsrfAndInvalidatesSession() throws Exception {
        MockHttpSession session = login("admin");
        mvc.perform(post("/logout").session(session)).andExpect(status().isForbidden());
        mvc.perform(post("/logout").session(session).with(csrf()))
                .andExpect(status().is3xxRedirection()).andExpect(unauthenticated());
        assertTrue(session.isInvalid());
        mvc.perform(get("/api/metrics/sources")).andExpect(status().isUnauthorized());
    }
}
