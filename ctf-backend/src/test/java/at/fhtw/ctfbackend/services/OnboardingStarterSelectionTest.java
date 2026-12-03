package at.fhtw.ctfbackend.services;

import at.fhtw.ctfbackend.dto.OnboardingStarterDto;
import at.fhtw.ctfbackend.entity.CourseEntity;
import at.fhtw.ctfbackend.entity.LessonEntity;
import at.fhtw.ctfbackend.entity.ModuleEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.*;

/** Starter selection against H2 and the real JPQL query. */
@DataJpaTest
@ActiveProfiles("test")
@Import(OnboardingProgressService.class)
class OnboardingStarterSelectionTest {

    @Autowired
    private TestEntityManager entityManager;

    @Autowired
    private OnboardingProgressService onboardingProgressService;

    @Test
    void picksFirstPublishedLessonWithLinkedChallengeInCourseModuleLessonOrder() {
        // Draft course with the lowest order index: must never qualify.
        CourseEntity draft = persistCourse("draft-course", -1, false);
        persistLesson(persistModule(draft, "D1", 0), "draft-lesson", 0, List.of("a-challenge"));

        // Published but later course, inserted first to prove orderIndex beats ID.
        CourseEntity laterCourse = persistCourse("later-course", 5, true);
        LessonEntity laterLesson = persistLesson(
                persistModule(laterCourse, "L1", 0), "later-lesson", 0, List.of("a-challenge"));

        // Earlier course, inserted second. Module order dominates lesson order.
        CourseEntity starterCourse = persistCourse("starter-course", 1, true);
        ModuleEntity lateModule = persistModule(starterCourse, "M-late", 2);
        persistLesson(lateModule, "late-module-early-lesson", 0, List.of("a-challenge"));
        ModuleEntity earlyModule = persistModule(starterCourse, "M-early", 0);
        persistLesson(earlyModule, "unlinked", 0, List.of());
        persistLesson(earlyModule, "early-module-late-lesson", 9, List.of("z-challenge"));
        LessonEntity expected = persistLesson(
                earlyModule, "early-module-early-lesson", 3, List.of("z-challenge", "a-challenge"));

        entityManager.flush();
        entityManager.clear();

        Optional<OnboardingStarterDto> starter = onboardingProgressService.getStarterLesson();

        assertTrue(starter.isPresent());
        assertEquals("starter-course", starter.get().getCourseSlug());
        assertEquals(expected.getId(), starter.get().getLessonId());
        // Linked IDs have no ordering column, so the alphabetically first one is stable.
        assertEquals("a-challenge", starter.get().getChallengeId());

        // Sanity check that the other fixtures were persisted and merely not selected.
        assertNotNull(laterLesson.getId());
    }

    @Test
    void ignoresUnpublishedCoursesAndLessonsWithoutChallenges() {
        CourseEntity draft = persistCourse("draft-course", 0, false);
        persistLesson(persistModule(draft, "D1", 0), "draft-linked", 0, List.of("a-challenge"));

        CourseEntity published = persistCourse("published-course", 1, true);
        persistLesson(persistModule(published, "P1", 0), "published-unlinked", 0, List.of());

        entityManager.flush();
        entityManager.clear();

        assertTrue(onboardingProgressService.getStarterLesson().isEmpty());
    }

    @Test
    void returnsEmptyWhenThereAreNoLessons() {
        assertTrue(onboardingProgressService.getStarterLesson().isEmpty());
    }

    private CourseEntity persistCourse(String slug, int orderIndex, boolean published) {
        return entityManager.persist(CourseEntity.builder()
                .slug(slug)
                .title(slug)
                .orderIndex(orderIndex)
                .isPublished(published)
                .build());
    }

    private ModuleEntity persistModule(CourseEntity course, String title, int orderIndex) {
        return entityManager.persist(ModuleEntity.builder()
                .course(course)
                .title(title)
                .orderIndex(orderIndex)
                .build());
    }

    private LessonEntity persistLesson(ModuleEntity module, String title, int orderIndex, List<String> challengeIds) {
        return entityManager.persist(LessonEntity.builder()
                .module(module)
                .title(title)
                .orderIndex(orderIndex)
                .challengeIds(new ArrayList<>(challengeIds))
                .build());
    }
}
