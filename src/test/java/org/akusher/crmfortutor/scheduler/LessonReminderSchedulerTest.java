package org.akusher.crmfortutor.scheduler;

import org.akusher.crmfortutor.entity.Lesson;
import org.akusher.crmfortutor.entity.LessonStatus;
import org.akusher.crmfortutor.entity.StudentProfile;
import org.akusher.crmfortutor.entity.StudentStatus;
import org.akusher.crmfortutor.repository.LessonRepository;
import org.akusher.crmfortutor.service.NotificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LessonReminderSchedulerTest {
    private final Clock clock = Clock.fixed(Instant.parse("2026-09-20T05:00:00Z"), ZoneId.of("Asia/Almaty"));
    private final LocalDateTime now = LocalDateTime.now(clock);
    private final LocalDateTime target = LocalDateTime.of(2026, 9, 21, 10, 0);
    private final LocalDateTime from = target.minusMinutes(30);
    private final LocalDateTime to = target.plusMinutes(30);
    @Mock private LessonRepository lessons;
    @Mock private NotificationService notifications;
    private LessonReminderScheduler scheduler;

    @BeforeEach
    void setUp() {
        scheduler = new LessonReminderScheduler(lessons, new ReminderDelivery(lessons, notifications, clock), clock);
    }

    private Lesson lesson(long id, LocalDateTime start) {
        Lesson lesson = Lesson.builder().id(id).startTime(start).status(LessonStatus.SCHEDULED)
                .student(StudentProfile.builder().status(StudentStatus.ACTIVE).telegramChatId(7L).build()).build();
        when(lessons.lockForReminder(id)).thenReturn(Optional.of(lesson));
        return lesson;
    }

    @Test
    void sendsAtBothEdgesOfAlmatyWindowAndSkipsDuplicates() {
        when(lessons.findReminderCandidates(from, to)).thenReturn(List.of(1L, 2L));
        Lesson a = lesson(1L, from);
        Lesson b = lesson(2L, to);
        when(notifications.sendLessonReminder(a)).thenReturn(true);
        when(notifications.sendLessonReminder(b)).thenReturn(true);

        scheduler.sendScheduledLessonReminders();
        assertThat(scheduler.processRemindersForTime(now, 30)).isZero();

        assertThat(a.getReminderSentAt()).isEqualTo(clock.instant());
        assertThat(b.getReminderSentAt()).isEqualTo(clock.instant());
        verify(notifications).sendLessonReminder(a);
        verify(notifications).sendLessonReminder(b);
    }

    @Test
    void leavesFailureRetryableAndContinuesWithOtherStudents() {
        when(lessons.findReminderCandidates(from, to)).thenReturn(List.of(1L, 2L, 3L));
        Lesson a = lesson(1L, target);
        Lesson b = lesson(2L, target);
        Lesson c = lesson(3L, target);
        when(notifications.sendLessonReminder(a)).thenThrow(new RuntimeException("network")).thenReturn(true);
        when(notifications.sendLessonReminder(b)).thenReturn(false, true);
        when(notifications.sendLessonReminder(c)).thenReturn(true);

        assertThat(scheduler.processRemindersForTime(now, 30)).isOne();
        assertThat(a.getReminderSentAt()).isNull();
        assertThat(b.getReminderSentAt()).isNull();
        assertThat(c.getReminderSentAt()).isNotNull();
        assertThat(scheduler.processRemindersForTime(now, 30)).isEqualTo(2);
        verify(notifications, times(2)).sendLessonReminder(a);
        verify(notifications, times(2)).sendLessonReminder(b);
        verify(notifications).sendLessonReminder(c);
    }

    @Test
    void rechecksMovedDeletedPausedCancelledAndAlreadySentLessons() {
        when(lessons.findReminderCandidates(from, to)).thenReturn(List.of(1L, 2L, 3L, 4L, 5L, 6L));
        lesson(1L, from.minusMinutes(1));
        lesson(2L, to.plusMinutes(1));
        lesson(3L, target).setStatus(LessonStatus.CANCELLED_BY_STUDENT);
        lesson(4L, target).getStudent().setStatus(StudentStatus.PAUSED);
        lesson(5L, target).setReminderSentAt(Instant.EPOCH);
        when(lessons.lockForReminder(6L)).thenReturn(Optional.empty());

        assertThat(scheduler.processRemindersForTime(now, 30)).isZero();
        verifyNoInteractions(notifications);
    }
}
