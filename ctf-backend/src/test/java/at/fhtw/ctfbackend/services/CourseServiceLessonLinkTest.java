package at.fhtw.ctfbackend.services;

import at.fhtw.ctfbackend.dto.LessonLinkDto;
import at.fhtw.ctfbackend.entity.CourseEntity;
import at.fhtw.ctfbackend.entity.LessonEntity;
import at.fhtw.ctfbackend.entity.ModuleEntity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Reverse lookup of lessons that reference a challenge (H2, real JPQL query). */
@DataJpaTest
@ActiveProfiles("test")
@Import(CourseService.class)
class CourseServiceLessonLinkTest {

    private static final String CHALLENGE_ID = "web-xss";

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private CourseService courseService;

    @Test
    void returnsLinkedLessonsOfPublishedCoursesInCourseOrder() {
        CourseEntity courseA = persistCourse("course-a", "Course A", 0, true);
        ModuleEntity moduleA0 = persistModule(courseA, "A0", 0);
        ModuleEntity moduleA1 = persistModule(courseA, "A1", 1);
        LessonEntity a0 = persistLesson(moduleA0, "a0-lesson", 0, List.of(CHALLENGE_ID));
        LessonEntity a1Late = persistLesson(moduleA1, "a1-lesson-late", 5, List.of(CHALLENGE_ID));
        LessonEntity a1Early = persistLesson(moduleA1, "a1-lesson-early", 2, List.of(CHALLENGE_ID));
        persistLesson(moduleA1, "a1-unlinked", 1, List.of("another-challenge"));

        CourseEntity courseB = persistCourse("course-b", "Course B", 1, true);
        ModuleEntity moduleB = persistModule(courseB, "B1", 0);
        LessonEntity b = persistLesson(moduleB, "b-lesson", 0, List.of(CHALLENGE_ID));
        entityManager.flush();
        entityManager.clear();

        List<LessonLinkDto> links = courseService.listLessonsForChallenge(CHALLENGE_ID);

        assertEquals(
                List.of(a0.getId(), a1Early.getId(), a1Late.getId(), b.getId()),
                links.stream().map(LessonLinkDto::getLessonId).toList());

        LessonLinkDto first = links.get(0);
        assertEquals("a0-lesson", first.getLessonTitle());
        assertEquals(moduleA0.getId(), first.getModuleId());
        assertEquals("A0", first.getModuleTitle());
        assertEquals(courseA.getId(), first.getCourseId());
        assertEquals("course-a", first.getCourseSlug());
        assertEquals("Course A", first.getCourseTitle());
    }

    @Test
    void excludesLessonsOfUnpublishedCourses() {
        CourseEntity published = persistCourse("published-course", "Published", 0, true);
        LessonEntity linkedPublished = persistLesson(
                persistModule(published, "P1", 0), "published-lesson", 0, List.of(CHALLENGE_ID));

        CourseEntity unpublished = persistCourse("draft-course", "Draft", 1, false);
        persistLesson(persistModule(unpublished, "D1", 0), "draft-lesson", 0, List.of(CHALLENGE_ID));
        entityManager.flush();
        entityManager.clear();

        List<LessonLinkDto> links = courseService.listLessonsForChallenge(CHALLENGE_ID);

        assertEquals(1, links.size());
        assertEquals(linkedPublished.getId(), links.get(0).getLessonId());
        assertEquals("published-course", links.get(0).getCourseSlug());
    }

    @Test
    void unknownChallengeIdReturnsEmptyList() {
        CourseEntity course = persistCourse("course-a", "Course A", 0, true);
        persistLesson(persistModule(course, "A1", 0), "lesson", 0, List.of(CHALLENGE_ID));
        entityManager.flush();
        entityManager.clear();

        assertTrue(courseService.listLessonsForChallenge("does-not-exist").isEmpty());
    }

    private CourseEntity persistCourse(String slug, String title, int orderIndex, boolean published) {
        return entityManager.persist(CourseEntity.builder()
                .slug(slug)
                .title(title)
                .titleDe(title + " DE")
                .orderIndex(orderIndex)
                .isPublished(published)
                .build());
    }

    private ModuleEntity persistModule(CourseEntity course, String title, int orderIndex) {
        return entityManager.persist(ModuleEntity.builder()
                .course(course)
                .title(title)
                .titleDe(title + " DE")
                .orderIndex(orderIndex)
                .build());
    }

    private LessonEntity persistLesson(ModuleEntity module, String title, int orderIndex, List<String> challengeIds) {
        return entityManager.persist(LessonEntity.builder()
                .module(module)
                .title(title)
                .titleDe(title + " DE")
                .orderIndex(orderIndex)
                .challengeIds(new ArrayList<>(challengeIds))
                .build());
    }
}
