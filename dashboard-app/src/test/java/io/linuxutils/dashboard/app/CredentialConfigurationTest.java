package io.linuxutils.dashboard.app;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;

class CredentialConfigurationTest {
    private final SecurityConfig config = new SecurityConfig();

    @Test void missingCredentialAndPartialOptionalAccountFailClosed() {
        assertThrows(IllegalStateException.class, () -> config.userDetailsService(new MockEnvironment(), config.passwordEncoder()));
        assertThrows(IllegalStateException.class, () -> config.userDetailsService(valid().withProperty("dashboard.viewer.user", "viewer"), config.passwordEncoder()));
    }

    @Test void duplicateAccountCannotReduceAdministratorPrivileges() {
        var env = valid().withProperty("dashboard.viewer.user", "ADMIN")
                .withProperty("dashboard.viewer.password", "viewer-fixture-password");
        assertThrows(IllegalStateException.class, () -> config.userDetailsService(env, config.passwordEncoder()));
    }

    @Test void knownBcryptHashAuthenticatesWithoutPlaintextConfiguration() {
        var encoder = config.passwordEncoder();
        var env = new MockEnvironment().withProperty("dashboard.user", "admin")
                .withProperty("dashboard.password-hash", encoder.encode("test-fixture-password"));
        var users = config.userDetailsService(env, encoder);
        assertTrue(encoder.matches("test-fixture-password", users.loadUserByUsername("admin").getPassword()));
        env.withProperty("dashboard.password", "test-fixture-password");
        assertThrows(IllegalStateException.class, () -> config.userDetailsService(env, encoder));
    }

    @Test void unsafeHashAndOverlongBcryptInputAreRejected() {
        var env = new MockEnvironment().withProperty("dashboard.user", "admin").withProperty("dashboard.password-hash", "{noop}fixture");
        assertThrows(IllegalStateException.class, () -> config.userDetailsService(env, config.passwordEncoder()));
        assertThrows(IllegalStateException.class, () -> config.userDetailsService(valid().withProperty("dashboard.password", "a".repeat(73)), config.passwordEncoder()));
    }

    private MockEnvironment valid() {
        return new MockEnvironment().withProperty("dashboard.user", "admin").withProperty("dashboard.password", "admin-fixture-password");
    }
}
