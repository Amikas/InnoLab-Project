package at.fhtw.ctfbackend.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import at.fhtw.ctfbackend.config.StagingProperties;
import at.fhtw.ctfbackend.dto.StagingStatusDto;
import at.fhtw.ctfbackend.services.StagingControlService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class StagingAdminControllerTest {

    private static final String ORIGIN = "https://ctf.example";

    private StagingProperties disabledProperties() {
        return new StagingProperties("", ORIGIN, null);
    }

    @Test
    void disabledStatusReturnsDisabledWithoutCallingTheHost() {
        StagingControlService service = mock(StagingControlService.class);
        StagingAdminController controller = new StagingAdminController(
            disabledProperties(),
            service
        );

        ResponseEntity<Object> response = controller.status();

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(StagingStatusDto.disabled(), response.getBody());
        assertTrue(
            response.getHeaders().getCacheControl().contains("no-store")
        );
        verifyNoInteractions(service);
    }

    @Test
    void disabledControlsReturnServiceUnavailable() {
        StagingControlService service = mock(StagingControlService.class);
        StagingAdminController controller = new StagingAdminController(
            disabledProperties(),
            service
        );

        assertEquals(
            HttpStatus.SERVICE_UNAVAILABLE,
            controller.start(ORIGIN).getStatusCode()
        );
        assertEquals(
            HttpStatus.SERVICE_UNAVAILABLE,
            controller.finish(ORIGIN).getStatusCode()
        );
        verifyNoInteractions(service);
    }
}
