package at.fhtw.ctfbackend.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AuthCookiePropertiesTest {

    @Test
    void acceptsDefaultAndTestCookieNames() {
        assertEquals("auth_token", new AuthCookieProperties("auth_token").getCookieName());
        assertEquals("auth_token_test", new AuthCookieProperties("auth_token_test").getCookieName());
    }

    @Test
    void rejectsBlankOrNonTokenNames() {
        assertThrows(IllegalStateException.class, () -> new AuthCookieProperties(""));
        assertThrows(IllegalStateException.class, () -> new AuthCookieProperties("   "));
        assertThrows(IllegalStateException.class, () -> new AuthCookieProperties("auth token"));
        assertThrows(IllegalStateException.class, () -> new AuthCookieProperties("auth_token;"));
        assertThrows(IllegalStateException.class, () -> new AuthCookieProperties("a".repeat(257)));
    }
}
