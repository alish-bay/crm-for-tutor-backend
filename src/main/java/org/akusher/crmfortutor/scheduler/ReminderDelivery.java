package org.akusher.crmfortutor.scheduler;

import lombok.RequiredArgsConstructor;
import org.akusher.crmfortutor.entity.Lesson;
import org.akusher.crmfortutor.entity.LessonStatus;
import org.akusher.crmfortutor.entity.StudentStatus;
import org.akusher.crmfortutor.repository.LessonRepository;
import org.akusher.crmfortutor.service.NotificationService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class ReminderDelivery {
    private final LessonRepository lessonRepository;
    private final NotificationService notifications;
    private final Clock lessonClock;

    // One short transaction per lesson. A second scheduler must see the committed
    // marker, and a move/cancellation since candidate selection must be respected.
    @Transactional
    public boolean deliver(Long id, LocalDateTime from, LocalDateTime to) {
        Lesson lesson = lessonRepository.lockForReminder(id).orElse(null);
        if (lesson == null || lesson.getReminderSentAt() != null
                || lesson.getStatus() != LessonStatus.SCHEDULED
                || lesson.getStartTime().isBefore(from) || lesson.getStartTime().isAfter(to)
                || lesson.getStudent().getStatus() != StudentStatus.ACTIVE) {
            return false;
        }
        if (!notifications.sendLessonReminder(lesson)) {
            return false;
        }
        lesson.setReminderSentAt(lessonClock.instant());
        return true;
    }
}
