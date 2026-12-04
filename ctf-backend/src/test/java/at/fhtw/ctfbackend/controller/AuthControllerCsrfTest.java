package at.fhtw.ctfbackend.controller;

import at.fhtw.ctfbackend.entity.UserEntity;
import at.fhtw.ctfbackend.services.LdapAuthenticationService;
import at.fhtw.ctfbackend.services.UserService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Optional;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "JWT_SECRET=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        "app.cors.allowed-origins=http://localhost:3000",
        "rate-limit.enabled=false"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthControllerCsrfTest {

    private static final String FRONTEND_ORIGIN = "http://localhost:3000";
    private static final String CSRF_HEADER = "X-CSRF-Protection";
    private static final String LOGIN_BODY = "{\"username\":\"alice\",\"password\":\"test-password\"}";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private LdapAuthenticationService ldapAuthenticationService;

    @MockitoBean
    private UserService userService;

    @Test
    void loginWithoutCsrfHeaderDoesNotReachLdap() throws Exception {
        mockMvc.perform(post("/api/login")
                        .header(HttpHeaders.ORIGIN, FRONTEND_ORIGIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(LOGIN_BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("Missing or invalid CSRF protection header"));

        verifyNoInteractions(ldapAuthenticationService);
    }

    @Test
    void loginAndLogoutWorkWithCsrfHeader() throws Exception {
        UserEntity user = UserEntity.builder().username("alice").isActive(true).isAdmin(false).build();
        when(ldapAuthenticationService.authenticate("alice", "test-password"))
                .thenReturn(new LdapAuthenticationService.Result(true, null));
        when(userService.ensureUserExistsForLogin("alice", null)).thenReturn(user);
        when(userService.markSuccessfulLogin(user)).thenReturn(user);
        when(userService.findByUsername("alice")).thenReturn(Optional.of(user));

        Cookie authCookie = mockMvc.perform(post("/api/login")
                        .header(HttpHeaders.ORIGIN, FRONTEND_ORIGIN)
                        .header(CSRF_HEADER, "1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(LOGIN_BODY))
                .andExpect(status().isOk())
                .andExpect(cookie().httpOnly("auth_token", true))
                .andReturn().getResponse().getCookie("auth_token");

        mockMvc.perform(post("/api/logout").cookie(authCookie).header(CSRF_HEADER, "invalid"))
                .andExpect(status().isForbidden())
                .andExpect(cookie().doesNotExist("auth_token"));

        mockMvc.perform(post("/api/logout").cookie(authCookie).header(CSRF_HEADER, "1"))
                .andExpect(status().isOk())
                .andExpect(cookie().maxAge("auth_token", 0));
    }

    @Test
    void corsAllowsOnlyTrustedOriginsToSendCsrfHeader() throws Exception {
        mockMvc.perform(options("/api/login")
                        .header(HttpHeaders.ORIGIN, FRONTEND_ORIGIN)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, CSRF_HEADER))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, FRONTEND_ORIGIN))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS, CSRF_HEADER));

        mockMvc.perform(options("/api/login")
                        .header(HttpHeaders.ORIGIN, "http://untrusted.example")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, CSRF_HEADER))
                .andExpect(status().isForbidden());
    }
}
