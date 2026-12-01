package at.fhtw.ctfbackend.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DeploymentPropertiesTest {

    @Test
    void defaultsPreserveNativeDeployment() {
        DeploymentProperties properties =
                new DeploymentProperties("ctf-network", "ctf-", 30000, "0.0.0.0");

        assertEquals("ctf-network", properties.getNetworkName());
        assertEquals("ctf-", properties.getResourcePrefix());
        assertEquals(30000, properties.getSshPortBase());
        assertEquals("0.0.0.0", properties.getSshBindAddress());
    }

    @Test
    void acceptsIsolatedLiveAndTestSettings() {
        DeploymentProperties live =
                new DeploymentProperties("ctf-live-challenges", "ctf-live-", 30000, "127.0.0.1");
        DeploymentProperties test =
                new DeploymentProperties("ctf-test-challenges", "ctf-test-", 31000, "127.0.0.1");

        assertEquals("ctf-live-challenges", live.getNetworkName());
        assertEquals("ctf-live-", live.getResourcePrefix());
        assertEquals(31000, test.getSshPortBase());
        assertEquals("127.0.0.1", test.getSshBindAddress());
    }

    @Test
    void acceptsFullPortRangeAtBoundaries() {
        assertEquals(1, new DeploymentProperties("ctf-network", "ctf-", 1, "0.0.0.0")
                .getSshPortBase());
        assertEquals(64536, new DeploymentProperties("ctf-network", "ctf-", 64536, "0.0.0.0")
                .getSshPortBase());
    }

    @Test
    void acceptsIpv6LoopbackBindAddress() {
        assertEquals("::1", new DeploymentProperties("ctf-network", "ctf-", 30000, "::1")
                .getSshBindAddress());
    }

    @Test
    void rejectsPortRangeOutsideOneTo65535() {
        assertThrows(IllegalStateException.class,
                () -> new DeploymentProperties("ctf-network", "ctf-", 0, "0.0.0.0"));
        assertThrows(IllegalStateException.class,
                () -> new DeploymentProperties("ctf-network", "ctf-", 64537, "0.0.0.0"));
        assertThrows(IllegalStateException.class,
                () -> new DeploymentProperties("ctf-network", "ctf-", -1, "0.0.0.0"));
        assertThrows(IllegalStateException.class,
                () -> new DeploymentProperties("ctf-network", "ctf-", Integer.MAX_VALUE, "0.0.0.0"));
    }

    @Test
    void rejectsInvalidNetworkName() {
        assertThrows(IllegalStateException.class,
                () -> new DeploymentProperties("", "ctf-", 30000, "0.0.0.0"));
        assertThrows(IllegalStateException.class,
                () -> new DeploymentProperties("ctf live", "ctf-", 30000, "0.0.0.0"));
        assertThrows(IllegalStateException.class,
                () -> new DeploymentProperties("-ctf-live", "ctf-", 30000, "0.0.0.0"));
    }

    @Test
    void rejectsInvalidResourcePrefix() {
        assertThrows(IllegalStateException.class,
                () -> new DeploymentProperties("ctf-network", "", 30000, "0.0.0.0"));
        assertThrows(IllegalStateException.class,
                () -> new DeploymentProperties("ctf-network", "ctf live ", 30000, "0.0.0.0"));
        assertThrows(IllegalStateException.class,
                () -> new DeploymentProperties("ctf-network", "a".repeat(55), 30000, "0.0.0.0"));
    }

    @Test
    void rejectsNonLiteralBindAddress() {
        assertThrows(IllegalStateException.class,
                () -> new DeploymentProperties("ctf-network", "ctf-", 30000, ""));
        assertThrows(IllegalStateException.class,
                () -> new DeploymentProperties("ctf-network", "ctf-", 30000, "localhost"));
        assertThrows(IllegalStateException.class,
                () -> new DeploymentProperties("ctf-network", "ctf-", 30000, "999.1.1.1"));
        assertThrows(IllegalStateException.class,
                () -> new DeploymentProperties("ctf-network", "ctf-", 30000, "127.0.0.1:8080"));
    }
}
