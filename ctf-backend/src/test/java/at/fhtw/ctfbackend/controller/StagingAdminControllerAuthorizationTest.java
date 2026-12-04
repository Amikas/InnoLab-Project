package at.fhtw.ctfbackend.controller;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import at.fhtw.ctfbackend.dto.StagingStatusDto;
import at.fhtw.ctfbackend.entity.UserEntity;
import at.fhtw.ctfbackend.repository.UserRepository;
import at.fhtw.ctfbackend.security.JwtUtil;
import at.fhtw.ctfbackend.services.StagingControlService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Exercises the real security chain and controller together: only admin
 * sessions may read status, and mutations must carry the exact configured
 * origin in addition to the API's CSRF header.
 */
@SpringBootTest(
    properties = {
        "JWT_SECRET=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        "APP_STAGING_CONTROL_TOKEN=0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
        "APP_STAGING_CONTROL_ORIGIN=https://ctf.example",
        "app.cors.allowed-origins=https://ctf.example",
        "rate-limit.enabled=false",
    }
)
@AutoConfigureMockMvc
@ActiveProfiles("test")
class StagingAdminControllerAuthorizationTest {

    private static final String ORIGIN = "https://ctf.example";
    private static final String PUBLIC_URL = "http://staging.example:57777";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private JwtUtil jwtUtil;

    @MockitoBean
    private StagingControlService stagingControlService;

    @BeforeEach
    void setUp() {
        userRepository.deleteAll();
        userRepository.save(
            UserEntity.builder()
                .username("staging-admin")
                .isAdmin(true)
                .isActive(true)
                .build()
        );
        userRepository.save(
            UserEntity.builder()
                .username("staging-user")
                .isAdmin(false)
                .isActive(true)
                .build()
        );

        when(stagingControlService.status()).thenReturn(
            new StagingStatusDto(
                "running",
                "2026-12-01T12:00:00Z",
                "abcdef0123456789abcdef0123456789abcdef01",
                PUBLIC_URL
            )
        );
        when(stagingControlService.start()).thenReturn(
            new StagingStatusDto("starting", null, null, PUBLIC_URL)
        );
        when(stagingControlService.finish()).thenReturn(
            new StagingStatusDto("stopped", null, null, PUBLIC_URL)
        );
    }

    private Cookie authCookie(String username) {
        return new Cookie("auth_token", jwtUtil.generateToken(username, false));
    }

    @Test
    void anonymousStatusRequestIsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/admin/staging"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void nonAdminStatusRequestIsForbidden() throws Exception {
        mockMvc.perform(
            get("/api/admin/staging").cookie(authCookie("staging-user"))
        ).andExpect(status().isForbidden());
    }

    @Test
    void adminStatusRequestReturnsTheValidatedStatusWithoutCaching()
        throws Exception {
        mockMvc.perform(
            get("/api/admin/staging").cookie(authCookie("staging-admin"))
        )
            .andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(jsonPath("$.state").value("running"))
            .andExpect(
                jsonPath("$.expiresAt").value("2026-12-01T12:00:00Z")
            )
            .andExpect(
                jsonPath("$.release").value(
                    "abcdef0123456789abcdef0123456789abcdef01"
                )
            )
            .andExpect(jsonPath("$.url").value(PUBLIC_URL));
    }

    @Test
    void mutationWithoutOriginIsForbidden() throws Exception {
        mockMvc.perform(
            post("/api/admin/staging/start")
                .header("X-CSRF-Protection", "1")
                .cookie(authCookie("staging-admin"))
        ).andExpect(status().isForbidden());

        verify(stagingControlService, never()).start();
    }

    @Test
    void mutationWithAnotherOriginIsForbidden() throws Exception {
        mockMvc.perform(
            post("/api/admin/staging/start")
                .header("X-CSRF-Protection", "1")
                .cookie(authCookie("staging-admin"))
                .header("Origin", "https://attacker.example")
        ).andExpect(status().isForbidden());

        verify(stagingControlService, never()).start();
    }

    @Test
    void adminMutationWithConfiguredOriginReturnsCurrentStatus()
        throws Exception {
        mockMvc.perform(
            post("/api/admin/staging/start")
                .header("X-CSRF-Protection", "1")
                .cookie(authCookie("staging-admin"))
                .header("Origin", ORIGIN)
        )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.state").value("starting"))
            .andExpect(jsonPath("$.url").value(PUBLIC_URL));

        verify(stagingControlService).start();
    }

    @Test
    void finishRequiresAdminAndConfiguredOrigin() throws Exception {
        mockMvc.perform(
            post("/api/admin/staging/finish")
                .header("X-CSRF-Protection", "1")
                .cookie(authCookie("staging-user"))
                .header("Origin", ORIGIN)
        ).andExpect(status().isForbidden());

        verify(stagingControlService, never()).finish();

        mockMvc.perform(
            post("/api/admin/staging/finish")
                .header("X-CSRF-Protection", "1")
                .cookie(authCookie("staging-admin"))
                .header("Origin", ORIGIN)
        )
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.state").value("stopped"));

        verify(stagingControlService, times(1)).finish();
    }
}
