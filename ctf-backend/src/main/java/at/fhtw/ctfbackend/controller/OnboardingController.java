package at.fhtw.ctfbackend.controller;

import at.fhtw.ctfbackend.dto.OnboardingProgressDto;
import at.fhtw.ctfbackend.services.OnboardingProgressService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/onboarding")
public class OnboardingController {

    private final OnboardingProgressService onboardingProgressService;

    public OnboardingController(OnboardingProgressService onboardingProgressService) {
        this.onboardingProgressService = onboardingProgressService;
    }

    @GetMapping
    public ResponseEntity<OnboardingProgressDto> getProgress(Authentication auth) {
        return ResponseEntity.ok(onboardingProgressService.getProgress(auth.getName()));
    }

    @PostMapping("/steps/{step}")
    public ResponseEntity<OnboardingProgressDto> markStep(
            Authentication auth,
            @PathVariable String step) {
        return ResponseEntity.ok(onboardingProgressService.markStep(auth.getName(), step));
    }
}
