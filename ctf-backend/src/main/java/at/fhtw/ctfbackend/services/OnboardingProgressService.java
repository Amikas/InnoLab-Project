package at.fhtw.ctfbackend.services;

import at.fhtw.ctfbackend.dto.OnboardingProgressDto;
import at.fhtw.ctfbackend.dto.OnboardingStarterDto;
import at.fhtw.ctfbackend.entity.LessonEntity;
import at.fhtw.ctfbackend.entity.OnboardingProgress;
import at.fhtw.ctfbackend.repository.LessonRepository;
import at.fhtw.ctfbackend.repository.OnboardingProgressRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Service
public class OnboardingProgressService {

    private static final Logger logger = LoggerFactory.getLogger(OnboardingProgressService.class);

    private final OnboardingProgressRepository onboardingProgressRepository;
    private final LessonRepository lessonRepository;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public OnboardingProgressService(
            OnboardingProgressRepository onboardingProgressRepository,
            LessonRepository lessonRepository) {
        this.onboardingProgressRepository = onboardingProgressRepository;
        this.lessonRepository = lessonRepository;
    }

    /**
     * Reads onboarding state without creating a row. A missing row renders as
     * the default (empty) tour; persistence starts on the first
     * {@link #markStep(String, OnboardingStep)} call.
     */
    @Transactional(readOnly = true)
    public OnboardingProgressDto getState(String username) {
        return onboardingProgressRepository.findByUsername(username)
                .map(this::toDto)
                .orElseGet(() -> toDto(new OnboardingProgress(username)));
    }

    /** String overload for controller path variables; unknown values throw {@link IllegalArgumentException}. */
    @Transactional
    public OnboardingProgressDto markStep(String username, String step) {
        return markStep(username, OnboardingStep.fromWireName(step));
    }

    @Transactional
    public OnboardingProgressDto markStep(String username, OnboardingStep step) {
        if (step == null) {
            throw new IllegalArgumentException("Unknown onboarding step");
        }

        OnboardingProgress progress = findOrCreate(username);
        EnumSet<OnboardingStep> completed = parseCompletedSteps(progress.getCompletedSteps());
        if (completed.add(step)) {
            progress.setCompletedSteps(serializeCompletedSteps(completed));
            onboardingProgressRepository.save(progress);
        }
        return toDto(progress);
    }

    /**
     * First published lesson that links at least one challenge. Selection order
     * comes from {@link LessonRepository#findPublishedLessonsWithLinkedChallenges()}:
     * course order/ID, module order/ID, then lesson order/ID.
     */
    @Transactional(readOnly = true)
    public Optional<OnboardingStarterDto> getStarterLesson() {
        return lessonRepository.findPublishedLessonsWithLinkedChallenges().stream()
                .map(this::toStarterDto)
                .flatMap(Optional::stream)
                .findFirst();
    }

    private OnboardingProgress findOrCreate(String username) {
        return onboardingProgressRepository.findByUsername(username)
                .orElseGet(() -> onboardingProgressRepository.save(new OnboardingProgress(username)));
    }

    private Optional<OnboardingStarterDto> toStarterDto(LessonEntity lesson) {
        String courseSlug = lesson.getModule().getCourse().getSlug();
        String challengeId = lesson.getChallengeIds().stream()
                .filter(Objects::nonNull)
                .filter(id -> !id.isBlank())
                .sorted()
                .findFirst()
                .orElse(null);

        if (courseSlug == null || courseSlug.isBlank() || challengeId == null) {
            return Optional.empty();
        }
        return Optional.of(new OnboardingStarterDto(courseSlug, lesson.getId(), challengeId));
    }

    private OnboardingProgressDto toDto(OnboardingProgress progress) {
        EnumSet<OnboardingStep> completed = parseCompletedSteps(progress.getCompletedSteps());

        List<String> completedWireNames = completed.stream()
                .map(OnboardingStep::getWireName)
                .toList();
        String currentStep = EnumSet.complementOf(completed).stream()
                .map(OnboardingStep::getWireName)
                .findFirst()
                .orElse(null);

        return new OnboardingProgressDto(completedWireNames, currentStep, currentStep == null);
    }

    private EnumSet<OnboardingStep> parseCompletedSteps(String json) {
        EnumSet<OnboardingStep> steps = EnumSet.noneOf(OnboardingStep.class);
        if (json == null || json.isBlank()) {
            return steps;
        }
        try {
            List<String> names = objectMapper.readValue(json, new TypeReference<List<String>>() {});
            for (String name : names) {
                try {
                    steps.add(OnboardingStep.fromWireName(name));
                } catch (IllegalArgumentException ignored) {
                    logger.debug("Ignoring unknown onboarding step in stored progress: {}", name);
                }
            }
        } catch (Exception e) {
            logger.warn("Could not parse stored onboarding steps, treating as empty: {}", e.getMessage());
        }
        return steps;
    }

    private String serializeCompletedSteps(EnumSet<OnboardingStep> steps) {
        List<String> wireNames = steps.stream().map(OnboardingStep::getWireName).toList();
        try {
            return objectMapper.writeValueAsString(wireNames);
        } catch (Exception e) {
            throw new IllegalStateException("Could not serialize onboarding steps", e);
        }
    }
}
