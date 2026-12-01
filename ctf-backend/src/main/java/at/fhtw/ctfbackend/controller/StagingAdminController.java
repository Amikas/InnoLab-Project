package at.fhtw.ctfbackend.controller;

import at.fhtw.ctfbackend.config.StagingProperties;
import at.fhtw.ctfbackend.dto.StagingStatusDto;
import at.fhtw.ctfbackend.logging.LogSafe;
import at.fhtw.ctfbackend.services.StagingControlConflictException;
import at.fhtw.ctfbackend.services.StagingControlService;
import at.fhtw.ctfbackend.services.StagingControlUnavailableException;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Admin controls for the on-demand staging environment.
 *
 * <p>Authorization comes from the existing {@code /api/admin/**} ADMIN rule.
 * Mutations additionally require the exact configured app origin because
 * Spring CSRF is disabled. The browser never receives the control token.
 */
@RestController
@RequestMapping("/api/admin/staging")
public class StagingAdminController {

    private static final Logger logger = LoggerFactory.getLogger(
        StagingAdminController.class
    );

    private final StagingProperties properties;
    private final StagingControlService controlService;

    public StagingAdminController(
        StagingProperties properties,
        StagingControlService controlService
    ) {
        this.properties = properties;
        this.controlService = controlService;
    }

    @GetMapping
    public ResponseEntity<Object> status() {
        if (!properties.isEnabled()) {
            return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(StagingStatusDto.disabled());
        }
        try {
            return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(controlService.status());
        } catch (StagingControlUnavailableException ex) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .cacheControl(CacheControl.noStore())
                .body(Map.of("error", ex.getMessage()));
        } catch (StagingControlConflictException ex) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                .cacheControl(CacheControl.noStore())
                .body(Map.of("error", ex.getMessage()));
        }
    }

    @PostMapping("/start")
    public ResponseEntity<Object> start(
        @RequestHeader(value = HttpHeaders.ORIGIN, required = false) String origin
    ) {
        if (!properties.isEnabled()) {
            return serviceUnavailable(new StagingControlUnavailableException());
        }
        if (!properties.isOriginAllowed(origin)) {
            return rejectOrigin(origin);
        }
        return run(controlService::start);
    }

    @PostMapping("/finish")
    public ResponseEntity<Object> finish(
        @RequestHeader(value = HttpHeaders.ORIGIN, required = false) String origin
    ) {
        if (!properties.isEnabled()) {
            return serviceUnavailable(new StagingControlUnavailableException());
        }
        if (!properties.isOriginAllowed(origin)) {
            return rejectOrigin(origin);
        }
        return run(controlService::finish);
    }

    private ResponseEntity<Object> run(StagingOperation operation) {
        try {
            return ResponseEntity.ok(operation.execute());
        } catch (StagingControlUnavailableException ex) {
            return serviceUnavailable(ex);
        } catch (StagingControlConflictException ex) {
            return conflict(ex);
        }
    }

    private ResponseEntity<Object> rejectOrigin(String origin) {
        logger.warn(
            "Rejected staging control request from origin: {}",
            LogSafe.sanitizeIdentifier(origin)
        );
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(
            Map.of("error", "Invalid request origin")
        );
    }

    private ResponseEntity<Object> serviceUnavailable(
        StagingControlUnavailableException ex
    ) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(
            Map.of("error", ex.getMessage())
        );
    }

    private ResponseEntity<Object> conflict(
        StagingControlConflictException ex
    ) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(
            Map.of("error", ex.getMessage())
        );
    }

    @FunctionalInterface
    private interface StagingOperation {
        StagingStatusDto execute();
    }
}
