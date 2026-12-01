package at.fhtw.ctfbackend.services;

import at.fhtw.ctfbackend.config.DeploymentProperties;
import at.fhtw.ctfbackend.logging.LogSafe;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@ExtendWith(MockitoExtension.class)
class DockerServiceTest {

    @Mock
    private ChallengeFileStorageService fileStorageService;

    private DockerService dockerService;

    @BeforeEach
    void setUp() {
        dockerService = new DockerService(fileStorageService,
                new DeploymentProperties("ctf-test-challenges", "ctf-test-", 31000, "127.0.0.1"));
        ReflectionTestUtils.setField(dockerService, "ctfSshPassword", "super-secret-password");
    }

    @Test
    void imageTagUsesConfiguredResourcePrefixAndRevision() {
        assertEquals("ctf-test-sqlinjection-rev1",
                dockerService.resolveImageTag("SQL Injection", "rev-1"));
        assertEquals("ctf-test-sql-injection",
                dockerService.resolveImageTag("sql-injection", null));
    }

    @Test
    void runCommandUsesConfiguredNetworkAndLoopbackSshMapping() {
        List<String> command = dockerService.buildRunCommand(
                "ctf-test-abc12345", "ctf-test-chal", "FLAG{abc}", 31000);

        assertEquals("ctf-test-challenges", command.get(command.indexOf("--network") + 1));
        assertEquals("ctf.challenge.network=ctf-test-challenges", command.get(command.indexOf("--label") + 1));
        assertEquals("127.0.0.1:31000:22", command.get(command.indexOf("-p") + 1));
        assertEquals("ctf-test-chal", command.get(command.size() - 1));
    }

    @Test
    void defaultBindAddressKeepsWildcardSshMapping() {
        DockerService defaults = new DockerService(fileStorageService,
                new DeploymentProperties("ctf-network", "ctf-", 30000, "0.0.0.0"));

        List<String> command = defaults.buildRunCommand(
                "ctf-abc12345", "ctf-chal", "FLAG{abc}", 30001);

        assertEquals("0.0.0.0:30001:22", command.get(command.indexOf("-p") + 1));
    }

    @Test
    void ipv6BindAddressIsBracketedInSshMapping() {
        DockerService ipv6 = new DockerService(fileStorageService,
                new DeploymentProperties("ctf-network", "ctf-", 30000, "::1"));

        List<String> command = ipv6.buildRunCommand(
                "ctf-abc12345", "ctf-chal", "FLAG{abc}", 30001);

        assertEquals("[::1]:30001:22", command.get(command.indexOf("-p") + 1));
    }

    @Test
    void runCommandLoggingMasksFlagAndSshPassword() {
        List<String> command = dockerService.buildRunCommand(
                "ctf-test-abc12345", "ctf-test-chal", "FLAG{abc}", 31000);

        String masked = String.join(" ", LogSafe.maskProcessArgs(command));

        assertTrue(masked.contains("FLAG=[REDACTED]"));
        assertTrue(masked.contains("CTF_SSH_PASSWORD=[REDACTED]"));
        assertFalse(masked.contains("FLAG{abc}"));
        assertFalse(masked.contains("super-secret-password"));
    }

    @Test
    void networkCommandsUseConfiguredNetwork() {
        assertEquals(List.of("docker", "network", "inspect", "ctf-test-challenges"),
                dockerService.networkInspectCommand());
        assertEquals(List.of("docker", "network", "create", "ctf-test-challenges"),
                dockerService.networkCreateCommand());
    }

    @Test
    void rejectsNonPositiveSshPort() {
        assertThrows(IllegalArgumentException.class,
                () -> dockerService.buildRunCommand("ctf-test-abc", "ctf-test-chal", "FLAG{abc}", 0));
        assertThrows(IllegalArgumentException.class,
                () -> dockerService.buildRunCommand("ctf-test-abc", "ctf-test-chal", "FLAG{abc}", 65536));
    }
}
