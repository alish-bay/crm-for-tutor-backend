package org.akusher.crmfortutor.scheduler;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.akusher.crmfortutor.repository.LessonRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;

@Slf4j
@Component
@RequiredArgsConstructor
public class LessonReminderScheduler {

    private final LessonRepository lessonRepository;
    private final ReminderDelivery delivery;
    private final Clock lessonClock;

    @Value("${reminders.interval-minutes:30}")
    private int intervalMinutes = 30;

    @Scheduled(cron = "${reminders.cron:0 */30 * * * *}")
    public void sendScheduledLessonReminders() {
        processRemindersForTime(LocalDateTime.now(lessonClock), intervalMinutes);
    }

    public int processRemindersForTime(LocalDateTime now, int interval) {
        LocalDateTime target = now.plusHours(24);
        LocalDateTime from = target.minusMinutes(interval);
        LocalDateTime to = target.plusMinutes(interval);
        int sent = 0;
        for (Long id : lessonRepository.findReminderCandidates(from, to)) {
            try {
                if (delivery.deliver(id, from, to)) {
                    sent++;
                }
            } catch (RuntimeException e) {
                log.warn("Reminder failed for lesson {} ({})", id, e.getClass().getSimpleName());
            }
        }
        return sent;
    }
}
