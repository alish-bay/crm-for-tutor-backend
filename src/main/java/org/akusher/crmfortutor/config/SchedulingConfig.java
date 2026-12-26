package org.akusher.crmfortutor.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;
import java.time.ZoneId;

@Configuration
@EnableScheduling
public class SchedulingConfig {
    // Lessons are stored as the tutor's wall time, independently of the server timezone.
    @Bean
    Clock lessonClock(@Value("${lessons.zone:Asia/Almaty}") String zone) {
        return Clock.system(ZoneId.of(zone));
    }
}
