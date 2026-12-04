package at.fhtw.ctfbackend.services;

import at.fhtw.ctfbackend.config.DeploymentProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;

@ExtendWith(MockitoExtension.class)
class DockerServiceTest {

    @Mock
    private ChallengeFileStorageService fileStorageService;

    private DockerService service(String prefix) {
        return new DockerService(fileStorageService,
                new DeploymentProperties("ctf-network", prefix, 30000, "0.0.0.0"));
    }

    @Test
    void imageTagsUseTheConfiguredResourcePrefix() {
        assertEquals("ctf-test-sqlinjection-rev1",
                service("ctf-test-").resolveImageTag("SQL Injection", "rev-1"));
    }

    @Test
    void imageTagsPreserveTheDefaultNativePrefix() {
        assertEquals("ctf-sql-injection", service("ctf-").resolveImageTag("sql-injection", null));
        assertEquals("ctf-web", service("ctf-").resolveImageTag("web", ""));
    }
}
