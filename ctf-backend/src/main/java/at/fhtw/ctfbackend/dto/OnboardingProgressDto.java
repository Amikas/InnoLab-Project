package at.fhtw.ctfbackend.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class OnboardingProgressDto {
    private boolean profileDone;
    private boolean firstFlagDone;
    private boolean firstLessonDone;
}
