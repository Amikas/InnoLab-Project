package at.fhtw.ctfbackend.controller;

import at.fhtw.ctfbackend.config.AuthCookieProperties;
import at.fhtw.ctfbackend.dto.LoginCredentialsDto;
import at.fhtw.ctfbackend.entity.UserEntity;
import at.fhtw.ctfbackend.security.JwtUtil;
import at.fhtw.ctfbackend.services.LdapAuthenticationService;
import at.fhtw.ctfbackend.services.UserService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthControllerTest {

    private static final String TEST_SECRET = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";

    @Mock
    private LdapAuthenticationService ldapAuthenticationService;

    @Mock
    private UserService userService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private JwtUtil jwtUtil;

    @BeforeEach
    void setUp() {
        jwtUtil = new JwtUtil(TEST_SECRET);
    }

    private AuthController controller(String cookieName) {
        return new AuthController(jwtUtil, ldapAuthenticationService, userService,
                eventPublisher, new AuthCookieProperties(cookieName));
    }

    private void stubSuccessfulLogin() {
        UserEntity user = UserEntity.builder()
                .username("alice")
                .isAdmin(false)
                .isActive(true)
                .build();
        when(ldapAuthenticationService.authenticate("alice", "secret"))
                .thenReturn(new LdapAuthenticationService.Result(true, "Alice Anderson"));
        when(userService.ensureUserExistsForLogin("alice", "Alice Anderson")).thenReturn(user);
        when(userService.markSuccessfulLogin(user)).thenReturn(user);
    }

    @Test
    void loginSetsDefaultAuthCookie() {
        stubSuccessfulLogin();
        MockHttpServletResponse response = new MockHttpServletResponse();

        controller("auth_token").login(
                new LoginCredentialsDto("alice", "secret"), response);

        Cookie cookie = response.getCookie("auth_token");
        assertNotNull(cookie);
        assertEquals("auth_token", cookie.getName());
        assertTrue(cookie.isHttpOnly());
        assertFalse(cookie.getSecure());
        assertEquals("/", cookie.getPath());
        assertEquals(24 * 60 * 60, cookie.getMaxAge());
        assertEquals("Lax", cookie.getAttribute("SameSite"));
    }

    @Test
    void loginSetsConfiguredTestCookie() {
        stubSuccessfulLogin();
        MockHttpServletResponse response = new MockHttpServletResponse();

        controller("auth_token_test").login(
                new LoginCredentialsDto("alice", "secret"), response);

        assertNotNull(response.getCookie("auth_token_test"));
        assertEquals(null, response.getCookie("auth_token"));
    }

    @Test
    void logoutClearsDefaultAuthCookie() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        controller("auth_token").logout(response);

        Cookie cookie = response.getCookie("auth_token");
        assertNotNull(cookie);
        assertEquals("", cookie.getValue());
        assertEquals(0, cookie.getMaxAge());
    }

    @Test
    void logoutClearsConfiguredTestCookie() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        controller("auth_token_test").logout(response);

        Cookie cookie = response.getCookie("auth_token_test");
        assertNotNull(cookie);
        assertEquals("", cookie.getValue());
        assertEquals(0, cookie.getMaxAge());
        assertTrue(cookie.isHttpOnly());
        assertEquals("Lax", cookie.getAttribute("SameSite"));
        assertEquals(null, response.getCookie("auth_token"));
    }
}
