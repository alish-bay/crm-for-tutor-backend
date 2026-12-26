package org.akusher.crmfortutor.service;

import java.time.LocalDateTime;

/** Snapshot taken before the persistence context closes. A null previousStart means creation. */
record LessonNotice(Long lessonId, Long chatId, LocalDateTime previousStart,
                    LocalDateTime start, String topic, String meetingUrl) {
}
