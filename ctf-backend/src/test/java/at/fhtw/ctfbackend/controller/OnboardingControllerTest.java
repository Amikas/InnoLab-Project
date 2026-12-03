package at.fhtw.ctfbackend.controller;

import at.fhtw.ctfbackend.dto.OnboardingProgressDto;
import at.fhtw.ctfbackend.dto.OnboardingStarterDto;
import at.fhtw.ctfbackend.services.OnboardingProgressService;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class OnboardingControllerTest {

    private OnboardingProgressService onboardingProgressService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        onboardingProgressService = mock(OnboardingProgressService.class);
        mockMvc = MockMvcBuilders
                .standaloneSetup(new OnboardingController(onboardingProgressService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private Authentication authentication(String username) {
        return new UsernamePasswordAuthenticationToken(username, null, List.of());
    }

    @Test
    void getStateReturnsCompletedCurrentAndAllDoneForAuthenticatedUser() throws Exception {
        when(onboardingProgressService.getState("alice"))
                .thenReturn(new OnboardingProgressDto(List.of("welcome"), "courses", false));

        mockMvc.perform(get("/api/onboarding").principal(authentication("alice")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.completedSteps[0]").value("welcome"))
                .andExpect(jsonPath("$.completedSteps.length()").value(1))
                .andExpect(jsonPath("$.currentStep").value("courses"))
                .andExpect(jsonPath("$.allDone").value(false));

        verify(onboardingProgressService).getState("alice");
    }

    @Test
    void markStepReturnsUpdatedStateForAuthenticatedUser() throws Exception {
        when(onboardingProgressService.markStep("alice", "lesson"))
                .thenReturn(new OnboardingProgressDto(List.of("welcome", "courses", "lesson"),
                        "challenge", false));

        mockMvc.perform(post("/api/onboarding/steps/lesson")
                        .principal(authentication("alice")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.completedSteps[2]").value("lesson"))
                .andExpect(jsonPath("$.currentStep").value("challenge"))
                .andExpect(jsonPath("$.allDone").value(false));
    }

    @Test
    void markUnknownStepReturnsBadRequest() throws Exception {
        when(onboardingProgressService.markStep("alice", "bogus"))
                .thenThrow(new IllegalArgumentException("Unknown onboarding step: bogus"));

        mockMvc.perform(post("/api/onboarding/steps/bogus")
                        .principal(authentication("alice")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Bad request"));
    }

    @Test
    void starterEndpointReturnsFirstLinkedLessonAndChallenge() throws Exception {
        when(onboardingProgressService.getStarterLesson())
                .thenReturn(Optional.of(new OnboardingStarterDto("web-basics", 42L, "web-xss")));

        mockMvc.perform(get("/api/onboarding/starter").principal(authentication("alice")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.courseSlug").value("web-basics"))
                .andExpect(jsonPath("$.lessonId").value(42))
                .andExpect(jsonPath("$.challengeId").value("web-xss"));
    }

    @Test
    void starterEndpointReturnsNotFoundWhenNoEligibleLessonExists() throws Exception {
        when(onboardingProgressService.getStarterLesson()).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/onboarding/starter").principal(authentication("alice")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("No starter lesson available"));
    }
}
