package at.fhtw.ctfbackend.services;

import at.fhtw.ctfbackend.dto.CourseDto;
import at.fhtw.ctfbackend.dto.CourseListDto;
import at.fhtw.ctfbackend.dto.LessonDto;
import at.fhtw.ctfbackend.dto.LessonLinkDto;
import at.fhtw.ctfbackend.dto.ModuleDto;
import at.fhtw.ctfbackend.entity.CourseEntity;
import at.fhtw.ctfbackend.entity.LessonEntity;
import at.fhtw.ctfbackend.entity.ModuleEntity;
import at.fhtw.ctfbackend.repository.CourseRepository;
import at.fhtw.ctfbackend.repository.LessonRepository;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
public class CourseService {
    private final CourseRepository courseRepository;
    private final LessonRepository lessonRepository;

    public CourseService(CourseRepository courseRepository, LessonRepository lessonRepository) {
        this.courseRepository = courseRepository;
        this.lessonRepository = lessonRepository;
    }

    public List<CourseListDto> listPublishedCourses() {
        return courseRepository.findByIsPublishedTrueOrderByOrderIndexAsc().stream()
                .map(this::toListDto)
                .collect(Collectors.toList());
    }

    /** Reverse lookup: lessons of published courses that reference the given challenge. */
    public List<LessonLinkDto> listLessonsForChallenge(String challengeId) {
        return lessonRepository.findByChallengeIdInPublishedCourses(challengeId).stream()
                .map(this::toLessonLinkDto)
                .collect(Collectors.toList());
    }

    public Optional<CourseDto> getCourseBySlug(String slug) {
        return courseRepository.findBySlugWithModulesAndLessons(slug)
                .map(this::toDto);
    }

    public Optional<CourseDto> getCourseById(Long id) {
        return courseRepository.findById(id)
                .map(this::toDto);
    }

    private CourseListDto toListDto(CourseEntity entity) {
        int moduleCount = entity.getModules() != null ? entity.getModules().size() : 0;
        int lessonCount = entity.getModules() != null 
                ? entity.getModules().stream()
                    .mapToInt(m -> m.getLessons() != null ? m.getLessons().size() : 0)
                    .sum() 
                : 0;

        return CourseListDto.builder()
                .id(entity.getId())
                .title(entity.getTitle())
                .titleDe(entity.getTitleDe())
                .description(entity.getDescription())
                .descriptionDe(entity.getDescriptionDe())
                .slug(entity.getSlug())
                .difficulty(entity.getDifficulty())
                .estimatedMinutes(entity.getEstimatedMinutes())
                .moduleCount(moduleCount)
                .lessonCount(lessonCount)
                .build();
    }

    private CourseDto toDto(CourseEntity entity) {
        List<ModuleDto> modules = entity.getModules() != null
                ? entity.getModules().stream()
                    .map(this::toModuleDto)
                    .collect(Collectors.toList())
                : List.of();

        return CourseDto.builder()
                .id(entity.getId())
                .title(entity.getTitle())
                .titleDe(entity.getTitleDe())
                .description(entity.getDescription())
                .descriptionDe(entity.getDescriptionDe())
                .slug(entity.getSlug())
                .difficulty(entity.getDifficulty())
                .estimatedMinutes(entity.getEstimatedMinutes())
                .orderIndex(entity.getOrderIndex())
                .modules(modules)
                .build();
    }

    private ModuleDto toModuleDto(ModuleEntity entity) {
        List<LessonDto> lessons = entity.getLessons() != null
                ? entity.getLessons().stream()
                    .map(this::toLessonDto)
                    .collect(Collectors.toList())
                : List.of();

        return ModuleDto.builder()
                .id(entity.getId())
                .title(entity.getTitle())
                .titleDe(entity.getTitleDe())
                .content(entity.getContent())
                .contentDe(entity.getContentDe())
                .orderIndex(entity.getOrderIndex())
                .lessons(lessons)
                .build();
    }

    private LessonDto toLessonDto(LessonEntity entity) {
        return LessonDto.builder()
                .id(entity.getId())
                .title(entity.getTitle())
                .titleDe(entity.getTitleDe())
                .content(entity.getContent())
                .contentDe(entity.getContentDe())
                .detailedExplanation(entity.getDetailedExplanation())
                .detailedExplanationDe(entity.getDetailedExplanationDe())
                .videoUrl(entity.getVideoUrl())
                .orderIndex(entity.getOrderIndex())
                .challengeIds(entity.getChallengeIds())
                .codeExamplesJson(entity.getCodeExamplesJson())
                .realWorldIncidents(entity.getRealWorldIncidents())
                .realWorldIncidentsDe(entity.getRealWorldIncidentsDe())
                .externalReferences(entity.getExternalReferences())
                .keyTakeaways(entity.getKeyTakeaways())
                .keyTakeawaysDe(entity.getKeyTakeawaysDe())
                .build();
    }

    private LessonLinkDto toLessonLinkDto(LessonEntity entity) {
        ModuleEntity module = entity.getModule();
        CourseEntity course = module.getCourse();

        return LessonLinkDto.builder()
                .lessonId(entity.getId())
                .lessonTitle(entity.getTitle())
                .lessonTitleDe(entity.getTitleDe())
                .moduleId(module.getId())
                .moduleTitle(module.getTitle())
                .moduleTitleDe(module.getTitleDe())
                .courseId(course.getId())
                .courseSlug(course.getSlug())
                .courseTitle(course.getTitle())
                .courseTitleDe(course.getTitleDe())
                .build();
    }
}
