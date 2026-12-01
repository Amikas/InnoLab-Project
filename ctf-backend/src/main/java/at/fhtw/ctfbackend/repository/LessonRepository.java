package at.fhtw.ctfbackend.repository;

import at.fhtw.ctfbackend.entity.LessonEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface LessonRepository extends JpaRepository<LessonEntity, Long> {

    List<LessonEntity> findByModuleIdOrderByOrderIndexAsc(Long moduleId);

    @Query("SELECT l FROM LessonEntity l JOIN l.challengeIds cid JOIN FETCH l.module m JOIN FETCH m.course c WHERE cid = :challengeId AND c.isPublished = true ORDER BY c.orderIndex ASC, m.orderIndex ASC, l.orderIndex ASC")
    List<LessonEntity> findByChallengeIdInPublishedCourses(@Param("challengeId") String challengeId);

    void deleteByModuleId(Long moduleId);
}
