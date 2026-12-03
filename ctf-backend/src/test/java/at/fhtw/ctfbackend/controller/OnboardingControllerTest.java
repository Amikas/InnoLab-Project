package at.fhtw.ctfbackend.controller;

import at.fhtw.ctfbackend.dto.OnboardingProgressDto;
import at.fhtw.ctfbackend.services.OnboardingProgressService;
import java.util.List;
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
    void getProgressReturnsDtoForAuthenticatedUser() throws Exception {
        when(onboardingProgressService.getProgress("alice"))
                .thenReturn(new OnboardingProgressDto(false, true, false));

        mockMvc.perform(get("/api/onboarding").principal(authentication("alice")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profileDone").value(false))
                .andExpect(jsonPath("$.firstFlagDone").value(true))
                .andExpect(jsonPath("$.firstLessonDone").value(false));

        verify(onboardingProgressService).getProgress("alice");
    }

    @Test
    void markStepReturnsUpdatedDtoForAuthenticatedUser() throws Exception {
        when(onboardingProgressService.markStep("alice", "profile"))
                .thenReturn(new OnboardingProgressDto(true, false, false));

        mockMvc.perform(post("/api/onboarding/steps/profile")
                        .principal(authentication("alice")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profileDone").value(true))
                .andExpect(jsonPath("$.firstFlagDone").value(false))
                .andExpect(jsonPath("$.firstLessonDone").value(false));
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
}
