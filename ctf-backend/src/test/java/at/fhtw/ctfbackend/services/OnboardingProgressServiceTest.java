package at.fhtw.ctfbackend.services;

import at.fhtw.ctfbackend.dto.OnboardingProgressDto;
import at.fhtw.ctfbackend.entity.OnboardingProgress;
import at.fhtw.ctfbackend.repository.OnboardingProgressRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OnboardingProgressServiceTest {

    private OnboardingProgressService service;

    @Mock
    private OnboardingProgressRepository onboardingProgressRepository;

    @BeforeEach
    void setUp() {
        service = new OnboardingProgressService(onboardingProgressRepository);
    }

    @Test
    void getProgressCreatesRowWithAllStepsUndone() {
        when(onboardingProgressRepository.findByUsername("alice")).thenReturn(Optional.empty());
        when(onboardingProgressRepository.save(any(OnboardingProgress.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        OnboardingProgressDto dto = service.getProgress("alice");

        assertFalse(dto.isProfileDone());
        assertFalse(dto.isFirstFlagDone());
        assertFalse(dto.isFirstLessonDone());
        verify(onboardingProgressRepository).save(argThat(
                progress -> "alice".equals(progress.getUsername())));
    }

    @Test
    void markStepFlipsExactlyOneFlag() {
        List<String> steps = List.of("profile", "firstFlag", "firstLesson");

        for (String step : steps) {
            OnboardingProgressRepository repository = mock(OnboardingProgressRepository.class);
            OnboardingProgress progress = new OnboardingProgress("alice");
            when(repository.findByUsername("alice")).thenReturn(Optional.of(progress));
            when(repository.save(any(OnboardingProgress.class)))
                    .thenAnswer(invocation -> invocation.getArgument(0));

            OnboardingProgressDto dto = new OnboardingProgressService(repository)
                    .markStep("alice", step);

            List<Boolean> flags = List.of(
                    dto.isProfileDone(),
                    dto.isFirstFlagDone(),
                    dto.isFirstLessonDone());
            assertEquals(1, flags.stream().filter(Boolean::booleanValue).count(), step);
            assertTrue(flags.get(steps.indexOf(step)), step);
        }
    }

    @Test
    void markStepIsIdempotent() {
        OnboardingProgress progress = new OnboardingProgress("alice");
        when(onboardingProgressRepository.findByUsername("alice"))
                .thenReturn(Optional.of(progress));
        when(onboardingProgressRepository.save(any(OnboardingProgress.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        service.markStep("alice", "firstFlag");
        OnboardingProgressDto dto = service.markStep("alice", "firstFlag");

        assertTrue(dto.isFirstFlagDone());
        assertFalse(dto.isProfileDone());
        assertFalse(dto.isFirstLessonDone());
        verify(onboardingProgressRepository, times(1)).save(progress);
    }

    @Test
    void markStepRejectsUnknownStep() {
        when(onboardingProgressRepository.findByUsername("alice"))
                .thenReturn(Optional.of(new OnboardingProgress("alice")));

        assertThrows(
                IllegalArgumentException.class,
                () -> service.markStep("alice", "bogus"));
        verify(onboardingProgressRepository, never()).save(any(OnboardingProgress.class));
    }
}
