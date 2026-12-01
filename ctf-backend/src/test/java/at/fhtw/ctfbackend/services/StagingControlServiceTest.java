package at.fhtw.ctfbackend.services;

import static org.junit.jupiter.api.Assertions.*;

import at.fhtw.ctfbackend.config.StagingProperties;
import at.fhtw.ctfbackend.dto.StagingStatusDto;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class StagingControlServiceTest {

    private static final String TOKEN =
        "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    private static final String RELEASE =
        "abcdef0123456789abcdef0123456789abcdef01";

    private final StagingControlService service = new StagingControlService(
        new StagingProperties(TOKEN, "https://ctf.example", "https://staging.example"),
        new ObjectMapper(),
        URI.create("http://127.0.0.1:1")
    );

    private byte[] json(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void parsesAValidStatusIntoTheTypedContract() {
        StagingStatusDto status = service.parseStatus(
            json(
                "{\"state\":\"running\",\"expiresAt\":\"2026-12-01T12:00:00+01:00\"," +
                    "\"release\":\"" + RELEASE.toUpperCase() + "\",\"extra\":\"ignored\"}"
            )
        );

        assertEquals("running", status.state());
        assertEquals("2026-12-01T11:00:00Z", status.expiresAt());
        assertEquals(RELEASE, status.release());
        assertEquals("https://staging.example", status.url());
    }

    @Test
    void acceptsEveryKnownStateIncludingError() {
        for (String state : new String[]{"stopped", "starting", "running", "stopping", "error"}) {
            assertEquals(
                state,
                service.parseStatus(
                    json("{\"state\":\"" + state + "\"}")
                ).state()
            );
        }
    }

    @Test
    void rejectsUnknownState() {
        assertThrows(
            StagingControlUnavailableException.class,
            () -> service.parseStatus(json("{\"state\":\"deploying\"}"))
        );
    }

    @Test
    void rejectsMalformedOrUnexpectedPayloads() {
        assertThrows(
            StagingControlUnavailableException.class,
            () -> service.parseStatus(json("not-json"))
        );
        assertThrows(
            StagingControlUnavailableException.class,
            () -> service.parseStatus(json("{\"state\":\"running\",\"expiresAt\":5}"))
        );
        assertThrows(
            StagingControlUnavailableException.class,
            () -> service.parseStatus(
                json("{\"state\":\"running\",\"expiresAt\":\"tomorrow\"}")
            )
        );
        assertThrows(
            StagingControlUnavailableException.class,
            () -> service.parseStatus(
                json("{\"state\":\"running\",\"release\":\"abc\"}")
            )
        );
        assertThrows(
            StagingControlUnavailableException.class,
            () -> service.parseStatus(json("[]"))
        );
    }
}
