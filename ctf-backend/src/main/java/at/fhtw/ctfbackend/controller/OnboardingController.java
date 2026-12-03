package at.fhtw.ctfbackend.controller;

import at.fhtw.ctfbackend.dto.OnboardingProgressDto;
import at.fhtw.ctfbackend.dto.OnboardingStarterDto;
import at.fhtw.ctfbackend.services.OnboardingProgressService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/onboarding")
public class OnboardingController {

    private final OnboardingProgressService onboardingProgressService;

    public OnboardingController(OnboardingProgressService onboardingProgressService) {
        this.onboardingProgressService = onboardingProgressService;
    }

    @GetMapping
    public ResponseEntity<OnboardingProgressDto> getState(Authentication auth) {
        return ResponseEntity.ok(onboardingProgressService.getState(auth.getName()));
    }

    @PostMapping("/steps/{step}")
    public ResponseEntity<OnboardingProgressDto> markStep(
            Authentication auth,
            @PathVariable String step) {
        return ResponseEntity.ok(onboardingProgressService.markStep(auth.getName(), step));
    }

    /** First published lesson with a linked challenge; 404 when the tour has no starter. */
    @GetMapping("/starter")
    public ResponseEntity<Object> getStarterLesson() {
        OnboardingStarterDto starter = onboardingProgressService.getStarterLesson().orElse(null);
        if (starter == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("error", "No starter lesson available"));
        }
        return ResponseEntity.ok(starter);
    }
}
