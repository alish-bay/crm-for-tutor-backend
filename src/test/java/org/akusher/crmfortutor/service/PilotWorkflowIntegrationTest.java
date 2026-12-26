package org.akusher.crmfortutor.service;

import org.akusher.crmfortutor.dto.request.LessonCreateRequest;
import org.akusher.crmfortutor.dto.request.LessonStatusUpdateRequest;
import org.akusher.crmfortutor.dto.request.LessonUpdateRequest;
import org.akusher.crmfortutor.dto.request.PaymentCreateRequest;
import org.akusher.crmfortutor.dto.request.StudentCreateRequest;
import org.akusher.crmfortutor.dto.request.StudentUpdateRequest;
import org.akusher.crmfortutor.entity.LessonStatus;
import org.akusher.crmfortutor.entity.Role;
import org.akusher.crmfortutor.entity.SignupPlan;
import org.akusher.crmfortutor.entity.StudentProfile;
import org.akusher.crmfortutor.entity.User;
import org.akusher.crmfortutor.repository.LessonRepository;
import org.akusher.crmfortutor.repository.PaymentRepository;
import org.akusher.crmfortutor.repository.StudentProfileRepository;
import org.akusher.crmfortutor.repository.UserRepository;
import org.akusher.crmfortutor.scheduler.LessonReminderScheduler;
import org.akusher.crmfortutor.security.CurrentUserProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// A separate database runs the real migration chain. No test transaction around the
// class: success, rollback and after-commit delivery must be observable independently.
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:pilot;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.liquibase.enabled=true",
        "spring.liquibase.change-log=classpath:db/changelog/db.changelog-master.xml",
        // Liquibase owns the schema. H2 maps PostgreSQL TEXT to CLOB during validation.
        "spring.jpa.hibernate.ddl-auto=none",
        "reminders.cron=-"
})
class PilotWorkflowIntegrationTest {
    @Autowired private WebApplicationContext context;
    @Autowired private UserRepository users;
    @Autowired private StudentProfileRepository students;
    @Autowired private PaymentRepository payments;
    @Autowired private LessonRepository lessons;
    @Autowired private StudentService studentService;
    @Autowired private PaymentService paymentService;
    @Autowired private LessonService lessonService;
    @Autowired private LessonReminderScheduler scheduler;
    @Autowired private TransactionTemplate transactions;
    @Autowired private Clock lessonClock;
    @MockitoBean private TelegramService telegram;
    @MockitoBean private CurrentUserProvider currentUser;

    private Long studentId;

    @BeforeEach
    void createTutorAndStudent() {
        User tutor = users.save(User.builder().email(UUID.randomUUID() + "@example.org")
                .password("unused").role(Role.ROLE_TUTOR).build());
        when(currentUser.getCurrentTutorId()).thenReturn(tutor.getId());
        studentId = studentService.createStudent(StudentCreateRequest.builder()
                .firstName("Демо").hourlyRate(new BigDecimal("4000")).build()).getId();
    }

    @Test
    void signupIntentIsOptionalAndDoesNotChangeRole() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"pro@example.org","password":"example-123","signupPlan":"PRO_MONTHLY"}
                                """))
                .andExpect(status().isCreated());
        User tutor = users.findByEmail("pro@example.org").orElseThrow();
        assertThat(tutor.getRole()).isEqualTo(Role.ROLE_TUTOR);
        assertThat(tutor.getSignupPlan()).isEqualTo(SignupPlan.PRO_MONTHLY);

        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"legacy@example.org","password":"example-123"}
                                """))
                .andExpect(status().isCreated());
        assertThat(users.findByEmail("legacy@example.org").orElseThrow().getSignupPlan()).isNull();

        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"invalid@example.org","password":"example-123","signupPlan":"UNKNOWN"}
                                """))
                .andExpect(status().isBadRequest());
        assertThat(users.existsByEmail("invalid@example.org")).isFalse();
    }

    @Test
    void boughtEightUsedSixRateChangeKeepsTwoAndOriginalPayment() {
        Long paymentId = paymentService.createPayment(PaymentCreateRequest.builder()
                .studentId(studentId).amount(new BigDecimal("32000")).lessonsCount(8)
                .paymentDate(LocalDate.now(lessonClock)).build()).getId();
        LocalDateTime start = LocalDate.now(lessonClock).minusDays(8).atTime(10, 0);
        Long lessonId = null;
        for (int i = 0; i < 6; i++) {
            lessonId = createLesson(start.plusDays(i));
            changeStatus(lessonId, LessonStatus.COMPLETED);
        }
        changeStatus(lessonId, LessonStatus.COMPLETED);
        assertThat(balance()).isEqualTo(2);
        studentService.updateStudent(studentId, StudentUpdateRequest.builder()
                .firstName("Демо").hourlyRate(new BigDecimal("5000")).build());

        assertThat(balance()).isEqualTo(2);
        var payment = payments.findById(paymentId).orElseThrow();
        assertThat(payment.getLessonsCount()).isEqualTo(8);
        assertThat(payment.getAmount()).isEqualByComparingTo("32000");
        changeStatus(lessonId, LessonStatus.SCHEDULED);
        assertThat(balance()).isEqualTo(3);
        changeStatus(lessonId, LessonStatus.CANCELLED_BY_TUTOR);
        assertThat(balance()).isEqualTo(3);
        verifyNoInteractions(telegram);
    }

    @Test
    void movementRearmsOnlyTheNewTimeAndRollbackDoesNotSend() {
        StudentProfile student = students.findById(studentId).orElseThrow();
        student.setTelegramChatId(19L);
        students.save(student);
        when(telegram.sendMessage(eq(19L), anyString())).thenReturn(true);
        LocalDateTime start = LocalDate.now(lessonClock).plusDays(2).atTime(11, 0);
        transactions.executeWithoutResult(tx -> {
            createLesson(start);
            verifyNoInteractions(telegram);
            tx.setRollbackOnly();
        });
        verifyNoInteractions(telegram);

        Long id = createLesson(start);
        verify(telegram).sendMessage(eq(19L), contains("Назначен урок"));
        assertThat(scheduler.processRemindersForTime(start.minusDays(1), 30)).isOne();
        assertThat(lessons.findById(id).orElseThrow().getReminderSentAt()).isNotNull();
        assertThat(scheduler.processRemindersForTime(start.minusDays(1), 30)).isZero();
        LocalDateTime moved = start.plusDays(3);
        lessonService.updateLesson(id, LessonUpdateRequest.builder()
                .startTime(moved).endTime(moved.plusHours(1)).build());
        verify(telegram).sendMessage(eq(19L), contains("Урок перенесён"));
        assertThat(lessons.findById(id).orElseThrow().getReminderSentAt()).isNull();
        assertThat(scheduler.processRemindersForTime(start.minusDays(1), 30)).isZero();
        assertThat(scheduler.processRemindersForTime(moved.minusDays(1), 30)).isOne();
        assertThat(scheduler.processRemindersForTime(moved.minusDays(1), 30)).isZero();
        verify(telegram, times(2)).sendMessage(eq(19L), contains("Напоминание"));
        assertThat(balance()).isZero();
    }

    @Test
    void simultaneousEditsCannotOverwritePaidLessons() {
        StudentProfile stale = students.findById(studentId).orElseThrow();
        paymentService.createPayment(PaymentCreateRequest.builder()
                .studentId(studentId).amount(new BigDecimal("8000")).lessonsCount(2)
                .paymentDate(LocalDate.now(lessonClock)).build());
        stale.setFirstName("Stale data");
        assertThatThrownBy(() -> students.saveAndFlush(stale))
                .isInstanceOf(OptimisticLockingFailureException.class);
        assertThat(balance()).isEqualTo(2);
    }

    private int balance() {
        return students.findById(studentId).orElseThrow().getLessonBalance();
    }

    private Long createLesson(LocalDateTime start) {
        return lessonService.createLesson(LessonCreateRequest.builder().studentId(studentId)
                .startTime(start).endTime(start.plusHours(1)).build()).getId();
    }

    private void changeStatus(Long id, LessonStatus status) {
        lessonService.updateLessonStatus(id, LessonStatusUpdateRequest.builder().status(status).build());
    }
}
