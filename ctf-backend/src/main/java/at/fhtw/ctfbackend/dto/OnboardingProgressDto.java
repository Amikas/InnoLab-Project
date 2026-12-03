package at.fhtw.ctfbackend.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class OnboardingProgressDto {
    /** Completed step wire names, always in canonical tour order. */
    private List<String> completedSteps;
    /** Wire name of the first incomplete step, {@code null} when the tour is complete. */
    private String currentStep;
    private boolean allDone;
}
