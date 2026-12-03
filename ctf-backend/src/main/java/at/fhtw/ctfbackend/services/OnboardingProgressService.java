package at.fhtw.ctfbackend.services;

import at.fhtw.ctfbackend.dto.OnboardingProgressDto;
import at.fhtw.ctfbackend.entity.OnboardingProgress;
import at.fhtw.ctfbackend.repository.OnboardingProgressRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OnboardingProgressService {

    private final OnboardingProgressRepository onboardingProgressRepository;

    public OnboardingProgressService(OnboardingProgressRepository onboardingProgressRepository) {
        this.onboardingProgressRepository = onboardingProgressRepository;
    }

    @Transactional
    public OnboardingProgressDto getProgress(String username) {
        return toDto(findOrCreate(username));
    }

    @Transactional
    public OnboardingProgressDto markStep(String username, String step) {
        if (step == null) {
            throw new IllegalArgumentException("Unknown onboarding step");
        }

        OnboardingProgress progress = findOrCreate(username);
        boolean changed = switch (step) {
            case "profile" -> markProfile(progress);
            case "firstFlag" -> markFirstFlag(progress);
            case "firstLesson" -> markFirstLesson(progress);
            default -> throw new IllegalArgumentException("Unknown onboarding step: " + step);
        };

        if (changed) {
            onboardingProgressRepository.save(progress);
        }
        return toDto(progress);
    }

    private OnboardingProgress findOrCreate(String username) {
        return onboardingProgressRepository.findByUsername(username)
                .orElseGet(() -> onboardingProgressRepository.save(new OnboardingProgress(username)));
    }

    private boolean markProfile(OnboardingProgress progress) {
        if (progress.isProfileDone()) {
            return false;
        }
        progress.setProfileDone(true);
        return true;
    }

    private boolean markFirstFlag(OnboardingProgress progress) {
        if (progress.isFirstFlagDone()) {
            return false;
        }
        progress.setFirstFlagDone(true);
        return true;
    }

    private boolean markFirstLesson(OnboardingProgress progress) {
        if (progress.isFirstLessonDone()) {
            return false;
        }
        progress.setFirstLessonDone(true);
        return true;
    }

    private OnboardingProgressDto toDto(OnboardingProgress progress) {
        return new OnboardingProgressDto(
                progress.isProfileDone(),
                progress.isFirstFlagDone(),
                progress.isFirstLessonDone()
        );
    }
}
