package at.fhtw.ctfbackend.services;

import java.util.Arrays;
import java.util.List;

/**
 * Ordered onboarding tour steps. The declaration order is the canonical tour
 * order, so {@link #values()} and {@link EnumSet} iteration are always safe to
 * use for progression.
 */
public enum OnboardingStep {

    WELCOME("welcome"),
    COURSES("courses"),
    LESSON("lesson"),
    CHALLENGE("challenge"),
    HINTS("hints"),
    FLAG("flag"),
    PROFILE("profile");

    private final String wireName;

    OnboardingStep(String wireName) {
        this.wireName = wireName;
    }

    /** Lowercase name used by the API and stored in {@code completedSteps}. */
    public String getWireName() {
        return wireName;
    }

    /** Resolves a wire name; throws {@link IllegalArgumentException} for unknown values. */
    public static OnboardingStep fromWireName(String wireName) {
        if (wireName != null) {
            for (OnboardingStep step : values()) {
                if (step.wireName.equals(wireName)) {
                    return step;
                }
            }
        }
        throw new IllegalArgumentException("Unknown onboarding step: " + wireName);
    }

    /** Canonical tour order as wire names. */
    public static List<String> wireNamesInOrder() {
        return Arrays.stream(values()).map(OnboardingStep::getWireName).toList();
    }
}
