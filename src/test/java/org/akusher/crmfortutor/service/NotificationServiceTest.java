package org.akusher.crmfortutor.service;

import org.akusher.crmfortutor.entity.Lesson;
import org.akusher.crmfortutor.entity.StudentProfile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {
    private final Clock clock = Clock.fixed(Instant.parse("2026-09-20T05:00:00Z"), ZoneId.of("Asia/Almaty"));
    private final LocalDateTime start = LocalDateTime.of(2026, 9, 21, 10, 0);
    @Mock private TelegramService telegram;

    private NotificationService service() {
        return new NotificationService(telegram, clock);
    }

    @Test
    void reminderIncludesDateAndOnlyNonEmptyDetails() {
        Lesson lesson = Lesson.builder().student(StudentProfile.builder().telegramChatId(19L).build())
                .startTime(start).topic("  Алгебра ").meetingUrl(" https://meet.example/abc ").build();
        when(telegram.sendMessage(eq(19L), anyString())).thenReturn(true);

        assertThat(service().sendLessonReminder(lesson)).isTrue();
        verify(telegram).sendMessage(19L, "Напоминание об уроке 21.09.2026 10:00\nТема: Алгебра\nСсылка на звонок: https://meet.example/abc");
    }

    @Test
    void reminderPassesBackTelegramFailure() {
        Lesson lesson = Lesson.builder().student(StudentProfile.builder().telegramChatId(19L).build())
                .startTime(start).topic(" ").build();
        when(telegram.sendMessage(eq(19L), anyString())).thenReturn(false);
        assertThat(service().sendLessonReminder(lesson)).isFalse();
        verify(telegram).sendMessage(19L, "Напоминание об уроке 21.09.2026 10:00");
    }

    @Test
    void missingRecipientOrTimeSkipsDelivery() {
        assertThat(service().sendLessonReminder(null)).isFalse();
        assertThat(service().sendLessonReminder(Lesson.builder().startTime(start).build())).isFalse();
        assertThat(service().sendLessonReminder(Lesson.builder()
                .student(StudentProfile.builder().build()).startTime(start).build())).isFalse();
        assertThat(service().sendLessonReminder(Lesson.builder()
                .student(StudentProfile.builder().telegramChatId(19L).build()).build())).isFalse();
        verifyNoInteractions(telegram);
    }

    @Test
    void creationNoticeWhenScheduled() {
        when(telegram.sendMessage(eq(19L), anyString())).thenReturn(true);
        service().sendLessonNotice(new LessonNotice(1L, 19L, null, start, "Тест", null));
        verify(telegram).sendMessage(19L, "📅 Назначен урок на 21.09.2026 10:00\nТема: Тест");
    }

    @Test
    void evenAShortNoticeMoveIncludesBothTimes() {
        when(telegram.sendMessage(eq(19L), anyString())).thenReturn(true);
        service().sendLessonNotice(new LessonNotice(1L, 19L, start, start.minusHours(23), null, null));
        verify(telegram).sendMessage(19L, "📅 Урок перенесён с 21.09.2026 10:00 на 20.09.2026 11:00");
    }

    @Test
    void pastOrStartedLessonsDoNotTriggerNotifications() {
        service().sendLessonNotice(new LessonNotice(1L, 19L, null, start.minusDays(1), null, null));
        service().sendLessonNotice(new LessonNotice(1L, 19L, start, start.minusDays(2), null, null));
        verifyNoInteractions(telegram);
    }

    @Test
    void telegramExceptionCannotUndoCommittedLesson() {
        when(telegram.sendMessage(eq(19L), anyString())).thenThrow(new RuntimeException("timeout"));
        assertThatCode(() -> service().sendLessonNotice(new LessonNotice(1L, 19L, null, start, null, null)))
                .doesNotThrowAnyException();
    }
}
