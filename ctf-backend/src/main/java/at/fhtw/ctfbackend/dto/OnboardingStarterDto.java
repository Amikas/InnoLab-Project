package at.fhtw.ctfbackend.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** First published lesson that has a linked challenge, plus that challenge. */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class OnboardingStarterDto {
    private String courseSlug;
    private Long lessonId;
    private String challengeId;
}
