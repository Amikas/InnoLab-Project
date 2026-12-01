package at.fhtw.ctfbackend.config;

import at.fhtw.ctfbackend.logging.LogSafe;
import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Configuration for the optional on-demand staging control.
 *
 * <p>The feature is disabled unless a valid control token and an exact
 * control origin are configured. Invalid values never fail application
 * startup: the admin card simply stays off and the control endpoints answer
 * {@code 503} instead of reaching the host helper.
 */
@Component
public class StagingProperties {

    private static final Logger logger = LoggerFactory.getLogger(
        StagingProperties.class
    );

    /** Fixed loopback control endpoint exposed by the host helper. */
    public static final URI CONTROL_BASE_URI = URI.create(
        "http://127.0.0.1:18777"
    );

    /** Default staging entry point documented for the test deployment. */
    public static final String DEFAULT_PUBLIC_URL =
        "http://inno1-bif3-p1-w25.cs.technikum-wien.at:57777";

    private static final Pattern CONTROL_TOKEN = Pattern.compile(
        "^[0-9a-fA-F]{64}$"
    );

    private final String controlToken;
    private final String controlOrigin;
    private final String publicUrl;

    public StagingProperties(
        @Value("${APP_STAGING_CONTROL_TOKEN:}") String controlToken,
        @Value("${APP_STAGING_CONTROL_ORIGIN:}") String controlOrigin,
        @Value("${APP_STAGING_PUBLIC_URL:" + DEFAULT_PUBLIC_URL + "}") String publicUrl
    ) {
        this.controlToken = normalizeToken(controlToken);
        this.controlOrigin = normalizeOrigin(controlOrigin);
        this.publicUrl = normalizePublicUrl(publicUrl);

        if (isBlank(controlToken)) {
            logger.info(
                "On-demand staging control is disabled: APP_STAGING_CONTROL_TOKEN is not configured"
            );
        } else if (this.controlToken == null) {
            logger.warn(
                "On-demand staging control is disabled: APP_STAGING_CONTROL_TOKEN must be 64 hex characters"
            );
        }

        if (isBlank(controlOrigin)) {
            logger.info(
                "On-demand staging control is disabled: APP_STAGING_CONTROL_ORIGIN is not configured"
            );
        } else if (this.controlOrigin == null) {
            logger.warn(
                "On-demand staging control is disabled: APP_STAGING_CONTROL_ORIGIN must be an exact http(s) origin without a path"
            );
        }

        if (this.publicUrl == null) {
            logger.warn(
                "APP_STAGING_PUBLIC_URL is not a valid http(s) URL; the admin card will use its built-in staging link"
            );
        }
    }

    public boolean isEnabled() {
        return controlToken != null && controlOrigin != null;
    }

    public String getControlToken() {
        return controlToken;
    }

    public String getControlOrigin() {
        return controlOrigin;
    }

    public String getPublicUrl() {
        return publicUrl;
    }

    /**
     * Mutations require the exact configured origin because Spring CSRF is
     * disabled and the admin cookie is sent with same-site requests.
     */
    public boolean isOriginAllowed(String origin) {
        return controlOrigin != null && controlOrigin.equals(origin);
    }

    private static String normalizeToken(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim();
        return CONTROL_TOKEN.matcher(value).matches() ? value : null;
    }

    private static String normalizeOrigin(String raw) {
        if (isBlank(raw)) {
            return null;
        }
        try {
            URI uri = URI.create(raw.trim());
            String scheme = uri.getScheme();
            if (
                scheme == null ||
                !(scheme.equalsIgnoreCase("http") ||
                    scheme.equalsIgnoreCase("https"))
            ) {
                return null;
            }
            if (uri.getHost() == null || uri.getRawUserInfo() != null) {
                return null;
            }
            if (uri.getRawQuery() != null || uri.getRawFragment() != null) {
                return null;
            }
            String path = uri.getRawPath();
            if (path != null && !path.isEmpty() && !path.equals("/")) {
                return null;
            }
            String normalized =
                scheme.toLowerCase(Locale.ROOT) +
                "://" +
                uri.getHost().toLowerCase(Locale.ROOT);
            if (uri.getPort() != -1) {
                normalized += ":" + uri.getPort();
            }
            return normalized;
        } catch (IllegalArgumentException ex) {
            logger.debug(
                "Rejected staging origin: {}",
                LogSafe.sanitizeIdentifier(raw)
            );
            return null;
        }
    }

    private static String normalizePublicUrl(String raw) {
        if (isBlank(raw)) {
            return DEFAULT_PUBLIC_URL;
        }
        try {
            URI uri = URI.create(raw.trim());
            String scheme = uri.getScheme();
            if (
                scheme == null ||
                !(scheme.equalsIgnoreCase("http") ||
                    scheme.equalsIgnoreCase("https"))
            ) {
                return null;
            }
            if (uri.getHost() == null || uri.getRawUserInfo() != null) {
                return null;
            }
            String value = uri.toString();
            while (value.endsWith("/")) {
                value = value.substring(0, value.length() - 1);
            }
            return value;
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
