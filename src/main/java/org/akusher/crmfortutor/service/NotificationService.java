package org.akusher.crmfortutor.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.akusher.crmfortutor.entity.Lesson;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationService {

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    private final TelegramService telegramService;
    private final Clock lessonClock;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void sendLessonNotice(LessonNotice event) {
        if (!event.start().isAfter(LocalDateTime.now(lessonClock))) {
            return;
        }
        String title = event.previousStart() == null
                ? "📅 Назначен урок на " + DATE_TIME.format(event.start())
                : "📅 Урок перенесён с " + DATE_TIME.format(event.previousStart())
                  + " на " + DATE_TIME.format(event.start());
        try {
            if (!telegramService.sendMessage(event.chatId(), message(title, event.topic(), event.meetingUrl()))) {
                log.warn("Could not deliver lesson update for lesson {}", event.lessonId());
            }
        } catch (RuntimeException e) {
            // The schedule has already been committed. Do not make clients repeat the change.
            log.warn("Lesson update failed for lesson {} ({})", event.lessonId(), e.getClass().getSimpleName());
        }
    }

    public boolean sendLessonReminder(Lesson lesson) {
        if (lesson == null || lesson.getStudent() == null || lesson.getStartTime() == null
                || lesson.getStudent().getTelegramChatId() == null) {
            return false;
        }
        // An explicit date is unambiguous even when a retry runs after midnight.
        String title = "Напоминание об уроке " + DATE_TIME.format(lesson.getStartTime());
        return telegramService.sendMessage(lesson.getStudent().getTelegramChatId(),
                message(title, lesson.getTopic(), lesson.getMeetingUrl()));
    }

    private String message(String title, String topic, String meetingUrl) {
        StringBuilder text = new StringBuilder(title);
        if (StringUtils.hasText(topic)) {
            text.append("\nТема: ").append(topic.trim());
        }
        if (StringUtils.hasText(meetingUrl)) {
            text.append("\nСсылка на звонок: ").append(meetingUrl.trim());
        }
        return text.toString();
    }
}
