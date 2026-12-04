package at.fhtw.ctfbackend.services;

import at.fhtw.ctfbackend.dto.OnboardingProgressDto;
import at.fhtw.ctfbackend.entity.OnboardingProgress;
import at.fhtw.ctfbackend.repository.LessonRepository;
import at.fhtw.ctfbackend.repository.OnboardingProgressRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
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

    @Mock
    private LessonRepository lessonRepository;

    @BeforeEach
    void setUp() {
        service = new OnboardingProgressService(onboardingProgressRepository, lessonRepository);
    }

    @Test
    void emptyStateHasNoStepsAndStartsAtWelcome() {
        when(onboardingProgressRepository.findByUsername("alice")).thenReturn(Optional.empty());

        OnboardingProgressDto dto = service.getState("alice");

        assertTrue(dto.getCompletedSteps().isEmpty());
        assertEquals("welcome", dto.getCurrentStep());
        assertFalse(dto.isAllDone());
        verify(onboardingProgressRepository).findByUsername("alice");
        verify(onboardingProgressRepository, never()).save(any(OnboardingProgress.class));
    }

    @Test
    void markStepAddsExactlyOneStepAndAdvancesCurrentStep() {
        OnboardingProgress progress = existingProgress();
        stubSave();

        OnboardingProgressDto dto = service.markStep("alice", OnboardingStep.WELCOME);

        assertEquals(List.of("welcome"), dto.getCompletedSteps());
        assertEquals("courses", dto.getCurrentStep());
        assertFalse(dto.isAllDone());
        assertEquals("[\"welcome\"]", progress.getCompletedSteps());
        verify(onboardingProgressRepository).save(progress);
    }

    @Test
    void firstMarkCreatesProgressAndPersistsTheCompletedStep() {
        when(onboardingProgressRepository.findByUsername("alice")).thenReturn(Optional.empty());
        stubSave();

        OnboardingProgressDto dto = service.markStep("alice", OnboardingStep.WELCOME);

        assertEquals(List.of("welcome"), dto.getCompletedSteps());
        assertEquals("courses", dto.getCurrentStep());

        ArgumentCaptor<OnboardingProgress> saved = ArgumentCaptor.forClass(OnboardingProgress.class);
        verify(onboardingProgressRepository, atLeastOnce()).save(saved.capture());
        OnboardingProgress persisted = saved.getAllValues().get(saved.getAllValues().size() - 1);
        assertEquals("alice", persisted.getUsername());
        assertEquals("[\"welcome\"]", persisted.getCompletedSteps());
    }

    @Test
    void markStepIsIdempotent() {
        OnboardingProgress progress = existingProgress();
        stubSave();

        service.markStep("alice", OnboardingStep.WELCOME);
        OnboardingProgressDto dto = service.markStep("alice", "welcome");

        assertEquals(List.of("welcome"), dto.getCompletedSteps());
        assertEquals("courses", dto.getCurrentStep());
        verify(onboardingProgressRepository, times(1)).save(progress);
    }

    @Test
    void outOfOrderMarkingKeepsCanonicalOrderAndFirstIncompleteCurrentStep() {
        OnboardingProgress progress = existingProgress();
        stubSave();

        service.markStep("alice", OnboardingStep.FLAG);
        OnboardingProgressDto dto = service.markStep("alice", OnboardingStep.WELCOME);

        assertEquals(List.of("welcome", "flag"), dto.getCompletedSteps());
        assertEquals("courses", dto.getCurrentStep());
        assertEquals("[\"welcome\",\"flag\"]", progress.getCompletedSteps());
    }

    @Test
    void markUnknownStepThrowsAndDoesNotPersist() {
        assertThrows(IllegalArgumentException.class, () -> service.markStep("alice", "bogus"));

        verifyNoInteractions(onboardingProgressRepository);
    }

    @Test
    void markingAllStepsCompletesTheTour() {
        OnboardingProgress progress = existingProgress();
        stubSave();

        OnboardingProgressDto dto = null;
        for (OnboardingStep step : OnboardingStep.values()) {
            dto = service.markStep("alice", step);
        }

        assertNotNull(dto);
        assertEquals(OnboardingStep.wireNamesInOrder(), dto.getCompletedSteps());
        assertNull(dto.getCurrentStep());
        assertTrue(dto.isAllDone());
    }

    @Test
    void legacyNullColumnIsTreatedAsEmpty() {
        OnboardingProgress progress = existingProgress();
        progress.setCompletedSteps(null);

        OnboardingProgressDto dto = service.getState("alice");

        assertTrue(dto.getCompletedSteps().isEmpty());
        assertEquals("welcome", dto.getCurrentStep());
    }

    @Test
    void unknownStoredStepNamesAreIgnored() {
        OnboardingProgress progress = existingProgress();
        progress.setCompletedSteps("[\"welcome\",\"removed-step\"]");

        OnboardingProgressDto dto = service.getState("alice");

        assertEquals(List.of("welcome"), dto.getCompletedSteps());
        assertEquals("courses", dto.getCurrentStep());
    }

    private OnboardingProgress existingProgress() {
        OnboardingProgress progress = new OnboardingProgress("alice");
        when(onboardingProgressRepository.findByUsername("alice"))
                .thenReturn(Optional.of(progress));
        return progress;
    }

    private void stubSave() {
        when(onboardingProgressRepository.save(any(OnboardingProgress.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }
}
