package at.fhtw.ctfbackend.controller;

import at.fhtw.ctfbackend.entity.ChallengeInstanceEntity;
import at.fhtw.ctfbackend.entity.UserEntity;
import at.fhtw.ctfbackend.security.JwtUtil;
import at.fhtw.ctfbackend.services.EnvironmentService;
import at.fhtw.ctfbackend.services.EnvironmentService.TerminalTarget;
import at.fhtw.ctfbackend.services.UserService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "JWT_SECRET=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class EnvironmentControllerAuthorizationTest {

    private static final String TEST_SECRET = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private EnvironmentService environmentService;

    @MockitoBean
    private UserService userService;

    private final JwtUtil jwtUtil = new JwtUtil(TEST_SECRET);

    private ChallengeInstanceEntity ownerInstance(String username) {
        ChallengeInstanceEntity inst = new ChallengeInstanceEntity();
        inst.setInstanceId("inst-1");
        inst.setUsername(username);
        inst.setContainerName("ctf-abc12345");
        inst.setStatus("RUNNING");
        inst.setSshPort(30001);
        return inst;
    }

    private Cookie authCookie(String username) {
        return new Cookie("auth_token", jwtUtil.generateToken(username, false));
    }

    @BeforeEach
    void setUp() {
        org.mockito.Mockito.reset(environmentService, userService);
        UserEntity activeUser = UserEntity.builder()
                .username("placeholder")
                .isAdmin(false)
                .isActive(true)
                .build();
        when(userService.findByUsername(anyString())).thenReturn(Optional.of(activeUser));
    }

    @Test
    void ownerCanReadOwnInstance() throws Exception {
        when(environmentService.getInstance(eq("userA"), eq("inst-1"))).thenReturn(ownerInstance("userA"));

        mockMvc.perform(get("/api/environment/instance/inst-1").cookie(authCookie("userA")))
                .andExpect(status().isOk());
    }

    @Test
    void otherUserCannotReadInstance_returnsNotFound() throws Exception {
        when(environmentService.getInstance(eq("userB"), eq("inst-1"))).thenReturn(null);

        mockMvc.perform(get("/api/environment/instance/inst-1").cookie(authCookie("userB")))
                .andExpect(status().isNotFound());
    }

    @Test
    void terminalTargetReturnsTheAuthorizedAddressAndOrigin() throws Exception {
        String origin = "http://localhost:3000";
        when(environmentService.getTerminalTarget("userA", "inst-1")).thenReturn(
                new TerminalTarget("inst-1", "ctf-inst-1", "172.20.0.2", Instant.parse("2099-01-01T00:00:00Z")));

        mockMvc.perform(get("/api/environment/instance/inst-1/terminal")
                        .header("Origin", origin).cookie(authCookie("userA")))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", origin))
                .andExpect(jsonPath("$.host").value("172.20.0.2"))
                .andExpect(jsonPath("$.expiresAt").value("2099-01-01T00:00:00Z"));
    }

    @Test
    void terminalTargetRejectsAnUntrustedOrigin() throws Exception {
        mockMvc.perform(get("/api/environment/instance/inst-1/terminal")
                        .header("Origin", "http://untrusted.example").cookie(authCookie("userA")))
                .andExpect(status().isForbidden());
    }

    @Test
    void stopWithoutCsrfHeaderDoesNotReachService() throws Exception {
        mockMvc.perform(post("/api/environment/stop/inst-1").cookie(authCookie("userA")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("Missing or invalid CSRF protection header"));

        verifyNoInteractions(environmentService);
    }

    @Test
    void ownerCanStopOwnInstance() throws Exception {
        when(environmentService.stopEnvironment(eq("userA"), eq("inst-1")))
                .thenReturn(new EnvironmentService.StopResult(true, true, true, null));

        mockMvc.perform(post("/api/environment/stop/inst-1")
                        .header("X-CSRF-Protection", "1")
                        .cookie(authCookie("userA")))
                .andExpect(status().isOk());
    }

    @Test
    void otherUserCannotStopInstance_returnsNotFound() throws Exception {
        when(environmentService.stopEnvironment(eq("userB"), eq("inst-1")))
                .thenReturn(new EnvironmentService.StopResult(false, false, false, "Instance not found: inst-1"));

        mockMvc.perform(post("/api/environment/stop/inst-1")
                        .header("X-CSRF-Protection", "1")
                        .cookie(authCookie("userB")))
                .andExpect(status().isNotFound());
    }

    @Test
    void buildAndStartFailure_returnsCuratedUserMessageAndStatus() throws Exception {
        when(environmentService.buildAndStartChallenge(eq("userA"), eq("chal-1")))
                .thenThrow(new EnvironmentStartException(
                        "All environment slots are currently in use. Please stop an existing environment or try again in a few minutes.",
                        "No available ports in range 30000-31000",
                        HttpStatus.SERVICE_UNAVAILABLE,
                        null));

        mockMvc.perform(post("/api/environment/build/chal-1")
                        .header("X-CSRF-Protection", "1")
                        .cookie(authCookie("userA")))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error")
                        .value("All environment slots are currently in use. Please stop an existing environment or try again in a few minutes."));
    }
}
