package at.fhtw.ctfbackend.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Where a challenge is referenced from the course catalogue (reverse lookup). */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LessonLinkDto {
    private Long lessonId;
    private String lessonTitle;
    private String lessonTitleDe;
    private Long moduleId;
    private String moduleTitle;
    private String moduleTitleDe;
    private Long courseId;
    private String courseSlug;
    private String courseTitle;
    private String courseTitleDe;
}
