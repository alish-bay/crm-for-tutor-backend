package org.akusher.crmfortutor.repository;

import jakarta.persistence.LockModeType;
import org.akusher.crmfortutor.entity.Lesson;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;

@Repository
public interface LessonRepository extends JpaRepository<Lesson, Long>, JpaSpecificationExecutor<Lesson> {

    Optional<Lesson> findByIdAndTutorId(Long id, Long tutorId);

    default List<Lesson> findByTutorIdAndFilters(Long tutorId, Long studentId, LocalDateTime from, LocalDateTime to) {
        Specification<Lesson> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("tutor").get("id"), tutorId));
            if (studentId != null) {
                predicates.add(cb.equal(root.get("student").get("id"), studentId));
            }
            if (from != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("startTime"), from));
            }
            if (to != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("startTime"), to));
            }
            query.orderBy(cb.asc(root.get("startTime")));
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        return findAll(spec);
    }

    default List<Lesson> findByStudentIdAndFilters(Long studentId, LocalDateTime from, LocalDateTime to) {
        Specification<Lesson> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("student").get("id"), studentId));
            if (from != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("startTime"), from));
            }
            if (to != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("startTime"), to));
            }
            query.orderBy(cb.asc(root.get("startTime")));
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        return findAll(spec);
    }

    @Query("""
        SELECT l FROM Lesson l
        WHERE l.tutor.id = :tutorId
          AND l.startTime >= :from
          AND l.startTime <= :to
        ORDER BY l.startTime ASC
    """)
    List<Lesson> findByTutorIdAndInterval(
            @Param("tutorId") Long tutorId,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to);

    @Query("""
        SELECT l FROM Lesson l
        WHERE l.student.id = :studentId
          AND l.startTime >= :from
          AND l.startTime <= :to
        ORDER BY l.startTime ASC
    """)
    List<Lesson> findByStudentIdAndInterval(
            @Param("studentId") Long studentId,
            @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to);

    @Query("""
        SELECT l.id FROM Lesson l
        WHERE l.status = org.akusher.crmfortutor.entity.LessonStatus.SCHEDULED
          AND l.student.telegramChatId IS NOT NULL
          AND l.student.status = org.akusher.crmfortutor.entity.StudentStatus.ACTIVE
          AND l.reminderSentAt IS NULL
          AND l.startTime BETWEEN :windowStart AND :windowEnd
        ORDER BY l.startTime ASC
    """)
    List<Long> findReminderCandidates(@Param("windowStart") LocalDateTime windowStart,
                                      @Param("windowEnd") LocalDateTime windowEnd);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from Lesson l where l.id = :id")
    Optional<Lesson> lockForReminder(@Param("id") Long id);

    @Query("""
        SELECT COUNT(l) > 0 FROM Lesson l
        WHERE l.student.id = :studentId
          AND l.status NOT IN (org.akusher.crmfortutor.entity.LessonStatus.CANCELLED_BY_STUDENT, org.akusher.crmfortutor.entity.LessonStatus.CANCELLED_BY_TUTOR)
          AND l.startTime < :end
          AND l.endTime > :start
          AND (:excludeId IS NULL OR l.id <> :excludeId)
    """)
    boolean existsConflictingLesson(
            @Param("studentId") Long studentId,
            @Param("start") LocalDateTime start,
            @Param("end") LocalDateTime end,
            @Param("excludeId") Long excludeId);
}
