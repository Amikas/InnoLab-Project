package at.fhtw.ctfbackend.config;

import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Name of the JWT authentication cookie.
 *
 * <p>Cookies are not isolated by TCP port, so live and test deployments use
 * distinct names on the shared hostname. {@code auth_token} remains the
 * native-development default.
 */
@Component
public class AuthCookieProperties {

    private static final int MAX_COOKIE_NAME_LENGTH = 256;
    /** RFC 6265 token characters. */
    private static final Pattern COOKIE_NAME = Pattern.compile("^[!#$%&'*+\\-.^_`|~0-9A-Za-z]+$");

    private final String cookieName;

    public AuthCookieProperties(
            @Value("${app.auth.cookie-name:auth_token}") String cookieName) {
        if (cookieName == null || cookieName.isBlank()) {
            throw new IllegalStateException("app.auth.cookie-name must not be blank");
        }
        if (cookieName.length() > MAX_COOKIE_NAME_LENGTH) {
            throw new IllegalStateException(
                    "app.auth.cookie-name must be at most " + MAX_COOKIE_NAME_LENGTH + " characters");
        }
        if (!COOKIE_NAME.matcher(cookieName).matches()) {
            throw new IllegalStateException(
                    "app.auth.cookie-name must be a valid cookie name token");
        }
        this.cookieName = cookieName;
    }

    public String getCookieName() {
        return cookieName;
    }
}
