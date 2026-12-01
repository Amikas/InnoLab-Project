package at.fhtw.ctfbackend.services;

import at.fhtw.ctfbackend.config.DeploymentProperties;
import at.fhtw.ctfbackend.entity.ChallengeEntity;
import at.fhtw.ctfbackend.entity.ChallengeInstanceEntity;
import at.fhtw.ctfbackend.entity.UserEntity;
import at.fhtw.ctfbackend.repository.ChallengeInstanceRepository;
import at.fhtw.ctfbackend.repository.ChallengeRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EnvironmentServiceStartTest {

    @Mock
    private ChallengeInstanceRepository instanceRepo;

    @Mock
    private DockerService dockerService;

    @Mock
    private ChallengeRepository challengeRepo;

    @Mock
    private UserService userService;

    private DeploymentProperties deploymentProperties;

    @BeforeEach
    void setUp() {
        deploymentProperties = new DeploymentProperties(
                "ctf-test-challenges", "ctf-test-", 31000, "127.0.0.1");
    }

    private EnvironmentService newEnvironmentService() {
        when(instanceRepo.findAll()).thenReturn(List.of());
        EnvironmentService service = spy(new EnvironmentService(
                instanceRepo, dockerService, challengeRepo, userService, deploymentProperties));
        // Avoid Docker CLI and real host port binds in this unit test.
        doReturn(true).when(service).isPortAvailable(anyInt());
        return service;
    }

    private UserEntity stubChallengeAndUser() {
        UserEntity user = UserEntity.builder()
                .username("alice")
                .isActive(true)
                .build();
        when(userService.getRequiredUser("alice")).thenReturn(user);
        when(instanceRepo.findByUserAndChallengeIdAndStatus(
                eq(user), eq("chal-1"), eq("RUNNING"))).thenReturn(List.of());

        ChallengeEntity challenge = ChallengeEntity.builder()
                .id("chal-1")
                .imageRevision("rev-1")
                .build();
        when(challengeRepo.findById("chal-1")).thenReturn(Optional.of(challenge));
        return user;
    }

    @Test
    void startEnvironmentUsesConfiguredPrefixAndPortRange() {
        EnvironmentService service = newEnvironmentService();
        stubChallengeAndUser();

        ChallengeInstanceEntity instance = service.startEnvironment("alice", "chal-1");

        assertEquals("ctf-test-" + instance.getInstanceId().substring(0, 8),
                instance.getContainerName());
        assertNotNull(instance.getSshPort());
        assertTrue(instance.getSshPort() >= 31000 && instance.getSshPort() <= 31999);
        verify(dockerService).buildAndRun(
                eq("chal-1"), eq("rev-1"), eq(instance.getContainerName()),
                startsWith("FLAG{"), eq(instance.getSshPort()));
    }

    @Test
    void buildAndStartChallengeUsesConfiguredPrefixAndPortRange() {
        EnvironmentService service = newEnvironmentService();
        stubChallengeAndUser();

        ChallengeInstanceEntity instance = service.buildAndStartChallenge("alice", "chal-1");

        assertEquals("ctf-test-" + instance.getInstanceId().substring(0, 8),
                instance.getContainerName());
        assertNotNull(instance.getSshPort());
        assertTrue(instance.getSshPort() >= 31000 && instance.getSshPort() <= 31999);
        verify(dockerService).buildAndRun(
                eq("chal-1"), eq("rev-1"), eq(instance.getContainerName()),
                startsWith("FLAG{"), eq(instance.getSshPort()));
    }
}
