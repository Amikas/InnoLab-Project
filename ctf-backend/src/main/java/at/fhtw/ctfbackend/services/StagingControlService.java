package at.fhtw.ctfbackend.services;

import at.fhtw.ctfbackend.config.StagingProperties;
import at.fhtw.ctfbackend.dto.StagingStatusDto;
import at.fhtw.ctfbackend.logging.LogSafe;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Narrow client for the host-local staging helper.
 *
 * <p>The base URL is a fixed loopback address, the operations are fixed to
 * status/start/finish, redirects are never followed, and responses are parsed
 * into {@link StagingStatusDto} so no arbitrary host payload reaches the
 * browser. The live backend therefore needs no Docker socket or shell access.
 */
@Service
public class StagingControlService {

    private static final Logger logger = LoggerFactory.getLogger(
        StagingControlService.class
    );

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(5);
    private static final int MAX_RESPONSE_BYTES = 4096;

    private static final Set<String> STATES = Set.of(
        "stopped",
        "starting",
        "running",
        "stopping",
        "error"
    );
    private static final Pattern RELEASE = Pattern.compile("^[0-9a-fA-F]{40}$");

    private final StagingProperties properties;
    private final ObjectMapper objectMapper;
    private final URI baseUri;
    private final HttpClient httpClient;

    @Autowired
    public StagingControlService(
        StagingProperties properties,
        ObjectMapper objectMapper
    ) {
        this(properties, objectMapper, StagingProperties.CONTROL_BASE_URI);
    }

    StagingControlService(
        StagingProperties properties,
        ObjectMapper objectMapper,
        URI baseUri
    ) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.baseUri = baseUri;
        this.httpClient = HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    }

    public StagingStatusDto status() {
        return execute("GET", "/status");
    }

    public StagingStatusDto start() {
        return execute("POST", "/start");
    }

    public StagingStatusDto finish() {
        return execute("POST", "/finish");
    }

    private StagingStatusDto execute(String method, String path) {
        String token = properties.getControlToken();
        if (token == null) {
            throw new StagingControlUnavailableException();
        }

        HttpRequest request = HttpRequest.newBuilder(baseUri.resolve(path))
            .timeout(REQUEST_TIMEOUT)
            .header("Authorization", "Bearer " + token)
            .header("Accept", "application/json")
            .method(method, HttpRequest.BodyPublishers.noBody())
            .build();

        try {
            HttpResponse<InputStream> response = httpClient.send(
                request,
                HttpResponse.BodyHandlers.ofInputStream()
            );

            try (InputStream body = response.body()) {
                int statusCode = response.statusCode();
                if (statusCode < 200 || statusCode >= 300) {
                    drain(body);
                    logger.warn(
                        "Staging control {} {} returned HTTP {}",
                        method,
                        path,
                        statusCode
                    );
                    if (statusCode == 409) {
                        throw new StagingControlConflictException();
                    }
                    throw new StagingControlUnavailableException();
                }

                byte[] payload = body.readNBytes(MAX_RESPONSE_BYTES + 1);
                if (payload.length > MAX_RESPONSE_BYTES) {
                    logger.warn(
                        "Staging control {} {} response exceeded {} bytes",
                        method,
                        path,
                        MAX_RESPONSE_BYTES
                    );
                    throw new StagingControlUnavailableException();
                }
                return parseStatus(payload);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            logger.warn(
                "Staging control {} {} was interrupted",
                method,
                path
            );
            throw new StagingControlUnavailableException();
        } catch (IOException ex) {
            logger.warn(
                "Staging control {} {} failed: {}",
                method,
                path,
                LogSafe.sanitizeThrowable(ex)
            );
            throw new StagingControlUnavailableException();
        }
    }

    /**
     * Rebuilds the host response as a strict, typed contract. Missing or
     * malformed required fields are treated as an unavailable control, never
     * forwarded as-is.
     */
    StagingStatusDto parseStatus(byte[] payload) {
        JsonNode node;
        try {
            node = objectMapper.readTree(payload);
        } catch (IOException ex) {
            throw invalidResponse("response is not valid JSON");
        }

        if (node == null || !node.isObject()) {
            throw invalidResponse("response is not a JSON object");
        }

        JsonNode stateNode = node.get("state");
        if (stateNode == null || !stateNode.isTextual()) {
            throw invalidResponse("response is missing a textual state");
        }
        String state = stateNode.asText();
        if (!STATES.contains(state)) {
            throw invalidResponse("response contains an unknown state");
        }

        String expiresAt = null;
        JsonNode expiresNode = node.get("expiresAt");
        if (expiresNode != null && !expiresNode.isNull()) {
            if (!expiresNode.isTextual()) {
                throw invalidResponse("expiresAt is not a timestamp");
            }
            try {
                expiresAt = DateTimeFormatter.ISO_INSTANT.format(
                    Instant.parse(expiresNode.asText())
                );
            } catch (DateTimeParseException ex) {
                throw invalidResponse("expiresAt is not an ISO timestamp");
            }
        }

        String release = null;
        JsonNode releaseNode = node.get("release");
        if (releaseNode != null && !releaseNode.isNull()) {
            if (
                !releaseNode.isTextual() ||
                !RELEASE.matcher(releaseNode.asText()).matches()
            ) {
                throw invalidResponse("release is not a 40-character hex id");
            }
            release = releaseNode.asText().toLowerCase(Locale.ROOT);
        }

        return new StagingStatusDto(
            state,
            expiresAt,
            release,
            properties.getPublicUrl()
        );
    }

    private void drain(InputStream body) {
        try {
            body.readNBytes(MAX_RESPONSE_BYTES);
        } catch (IOException ignored) {
            // The status code already decided the outcome.
        }
    }

    private StagingControlUnavailableException invalidResponse(String reason) {
        logger.warn("Staging control returned an invalid response: {}", reason);
        return new StagingControlUnavailableException();
    }
}
