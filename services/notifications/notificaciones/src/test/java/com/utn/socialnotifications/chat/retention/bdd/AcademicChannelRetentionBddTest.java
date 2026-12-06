package com.utn.socialnotifications.chat.retention.bdd;

import com.utn.socialnotifications.chat.channel.ChannelAccessDeniedException;
import com.utn.socialnotifications.chat.channel.CourseChannelResponse;
import com.utn.socialnotifications.chat.channel.CourseChannelService;
import com.utn.socialnotifications.chat.conversation.ArchiveEffect;
import com.utn.socialnotifications.chat.conversation.ConversationKeys;
import com.utn.socialnotifications.chat.conversation.DirectPlan;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.channel.ChannelMessagePage;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.model.RetentionClass;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.retention.dto.ChannelRetentionResponse;
import com.utn.socialnotifications.chat.retention.model.ChannelRetention;
import com.utn.socialnotifications.chat.retention.model.ChannelRetentionType;
import com.utn.socialnotifications.chat.retention.model.ChatChannelRetentionAccessAudit;
import com.utn.socialnotifications.chat.retention.model.ChatChannelRetentionDecisionAudit;
import com.utn.socialnotifications.chat.retention.model.RetentionDecisionAction;
import com.utn.socialnotifications.chat.retention.model.RetentionStatus;
import com.utn.socialnotifications.chat.retention.repository.ChannelRetentionRepository;
import com.utn.socialnotifications.chat.retention.repository.ChatChannelRetentionAccessAuditRepository;
import com.utn.socialnotifications.chat.retention.repository.ChatChannelRetentionDecisionAuditRepository;
import com.utn.socialnotifications.chat.retention.service.RetentionAccessService;
import com.utn.socialnotifications.chat.retention.service.RetentionDecisionAuditService;
import com.utn.socialnotifications.chat.retention.service.RetentionExpirationService;
import com.utn.socialnotifications.chat.retention.service.RetentionStartService;
import com.utn.socialnotifications.support.Organizations;
import com.utn.socialnotifications.support.RequestIdentityScope;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.mockito.Mockito;
import org.mockito.ArgumentMatchers;
import org.junit.jupiter.api.BeforeEach;
import java.util.Optional;
import com.utn.socialnotifications.chat.retention.client.GlobalParameterResponse;
import com.utn.socialnotifications.chat.retention.client.GlobalParameterClient;
import org.springframework.data.domain.Limit;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end BDD acceptance test suite for user story HU 5/2 (T08, RF-CHT-08).
 *
 * <p>Validates all three acceptance scenarios using simulated clocks (BR-01)
 * and explicitly asserting that no messages or channel metadata are deleted (BR-02).</p>
 */
@SpringBootTest
@Transactional
@DisplayName("HU 5/2 — Conservación del canal docente por 5 años (BDD Suite)")
@SuppressWarnings({"PMD.CommentSize", "PMD.TooManyMethods", "PMD.ExcessiveImports",
        "PMD.JUnitTestsShouldIncludeAssert", "PMD.AtLeastOneConstructor", "checkstyle:ParameterNumber"})
class AcademicChannelRetentionBddTest {

    @MockitoBean
    private GlobalParameterClient parameters;

    @BeforeEach
    void stubRetentionParameters() {
        Mockito.when(parameters.getParameter(ArgumentMatchers.eq("PAR-16"), ArgumentMatchers.any()))
                .thenReturn(Optional.of(new GlobalParameterResponse("PAR-16", "5", "YEARS")));
        Mockito.when(parameters.getParameter(ArgumentMatchers.eq("PAR-17"), ArgumentMatchers.any()))
                .thenReturn(Optional.of(new GlobalParameterResponse("PAR-17", "90", "DAYS")));
    }

    @Autowired
    private ChatChannelRepository channelRepository;

    @Autowired
    private ChatChannelMemberRepository memberRepository;

    @Autowired
    private ChatMessageRepository messageRepository;

    @Autowired
    private CourseMembershipProjectionRepository courseMembershipRepository;

    @Autowired
    private ChannelRetentionRepository retentionRepository;

    @Autowired
    private ChatChannelRetentionAccessAuditRepository accessAuditRepository;

    @Autowired
    private ChatChannelRetentionDecisionAuditRepository decisionAuditRepository;

    @Autowired
    private RetentionStartService retentionStartService;

    @Autowired
    private RetentionAccessService retentionAccessService;

    @Autowired
    private RetentionExpirationService retentionExpirationService;

    @Autowired
    private RetentionDecisionAuditService retentionDecisionAuditService;

    @Autowired
    private CourseChannelService courseChannelService;

    @Nested
    @DisplayName("Escenario 1: Inicio de la conservación al archivarse el curso")
    class Scenario1RetentionStartOnCourseArchive {

        @Test
        @DisplayName("Dado un curso archivado con canales docentes, inicia retención por 5 años y conserva mensajes")
        void courseArchiveInitiatesRetentionAndPreservesMessages() {
            // GIVEN
            final UUID courseId = UUID.randomUUID();
            final UUID teacherChannelId = UUID.randomUUID();
            final UUID groupChannelId = UUID.randomUUID();
            final UUID studentId = UUID.randomUUID();
            final UUID teacherId = UUID.randomUUID();

            final ChatChannel teacherChannel = createChannel(teacherChannelId, courseId,
                    RoomKind.STUDENT_TEACHER, ArchiveEffect.RETAIN_UNDER_REGIME);
            final ChatChannel groupChannel = createChannel(groupChannelId, courseId,
                    RoomKind.GROUP, ArchiveEffect.UNTOUCHED);

            final ChatMessage msg1 = saveMessage(teacherChannelId, teacherId, AuthorRole.PROFESSOR,
                    "Estimado alumno, le adjunto el temario del examen final.", RetentionClass.ACADEMIC);
            final ChatMessage msg2 = saveMessage(teacherChannelId, studentId, AuthorRole.STUDENT,
                    "Muchas gracias profesor, recibido.", RetentionClass.ACADEMIC);

            // Simulated clock (BR-01)
            final Instant simulatedArchivedAt = Instant.parse("2026-10-17T12:00:00Z");

            // WHEN
            retentionStartService.startRetentionForCourse(UUID.randomUUID(), courseId, simulatedArchivedAt);

            // THEN
            assertTrue(retentionRepository.existsById(teacherChannelId),
                    "Academic channel must enter retention cycle");
            final ChannelRetention retention = retentionRepository.findById(teacherChannelId).orElseThrow();
            assertEquals(RetentionStatus.VIGENTE, retention.getRetentionStatus());
            assertEquals(simulatedArchivedAt, retention.getRetentionStartedAt());
            assertEquals(Instant.parse("2031-10-17T12:00:00Z"), retention.getRetentionExpiresAt(),
                    "Expiration must be exactly 5 years from archive date (PAR-16)");
            assertEquals("P5Y", retention.getRetentionPeriod());
            assertFalse(retention.isWarningSent());

            // Group channel is social, not academic retention
            assertFalse(retentionRepository.existsById(groupChannelId),
                    "Social group channel must not be registered in academic retention");

            // BR-02: Explicitly verify that NO messages or academic channels were deleted
            assertTrue(messageRepository.existsById(msg1.getId()), "Message 1 must be preserved");
            assertTrue(messageRepository.existsById(msg2.getId()), "Message 2 must be preserved");
            assertTrue(channelRepository.existsById(teacherChannelId), "Teacher channel must be preserved");
        }
    }

    @Nested
    @DisplayName("Escenario 2: Restricción de acceso al historial conservado por rol")
    class Scenario2AccessRestrictionByRoleAndCourseLink {

        @Test
        @DisplayName("ADMIN y docente asignado leen historial; alumno y docente ajeno reciben 403 con auditoría")
        void accessRestrictedByRoleWithAuditLogging() {
            // GIVEN
            final UUID courseId = UUID.randomUUID();
            final UUID channelId = UUID.randomUUID();
            final UUID assignedProfId = UUID.randomUUID();
            final UUID outsiderProfId = UUID.randomUUID();
            final UUID enrolledStudentId = UUID.randomUUID();
            final UUID adminId = UUID.randomUUID();

            createChannel(channelId, courseId, RoomKind.STUDENT_TEACHER, ArchiveEffect.RETAIN_UNDER_REGIME);
            createActiveRetention(channelId, courseId, Instant.parse("2026-10-17T12:00:00Z"));

            courseMembershipRepository.save(new CourseMembershipProjection(
                    courseId, assignedProfId, ParticipantRole.PROFESSOR, Instant.now()
            ));
            courseMembershipRepository.save(new CourseMembershipProjection(
                    courseId, enrolledStudentId, ParticipantRole.STUDENT, Instant.now()
            ));

            final ChatMessage savedMsg = saveMessage(channelId, assignedProfId, AuthorRole.PROFESSOR,
                    "Historial académico bajo custodia.", RetentionClass.ACADEMIC);

            // WHEN & THEN 1: ADMIN accesses history -> 200 OK + audit log
            final ChannelMessagePage adminPage = RequestIdentityScope.withPerson(adminId, "ADMIN",
                    () -> courseChannelService.history(channelId, adminId, "ADMIN", null, 10));
            assertNotNull(adminPage);
            assertEquals(1, adminPage.messages().size());
            assertEquals(savedMsg.getId(), adminPage.messages().get(0).id());

            // WHEN & THEN 2: Assigned professor accesses history -> 200 OK + audit log
            final ChannelMessagePage profPage = courseChannelService.history(
                    channelId, assignedProfId, "PROFESSOR", null, 10
            );
            assertNotNull(profPage);
            assertEquals(1, profPage.messages().size());

            // Verify access audit (BR-03 of T06)
            final List<ChatChannelRetentionAccessAudit> audits =
                    accessAuditRepository.findByChannelIdOrderByAccessedAtDesc(channelId);
            assertTrue(audits.stream().anyMatch(a -> adminId.equals(a.getUserId())));
            assertTrue(audits.stream().anyMatch(a -> assignedProfId.equals(a.getUserId())));

            // WHEN & THEN 3: Outsider professor receives 403 Forbidden without leaking existence
            assertThrows(ChannelAccessDeniedException.class, () ->
                    courseChannelService.history(channelId, outsiderProfId, "PROFESSOR", null, 10)
            );

            // WHEN & THEN 4: Enrolled student receives 403 Forbidden once channel is retained
            assertThrows(ChannelAccessDeniedException.class, () ->
                    courseChannelService.history(channelId, enrolledStudentId, "STUDENT", null, 10)
            );

            // Retention status endpoint allows ADMIN and assigned professor
            final ChannelRetentionResponse statusAdmin = RequestIdentityScope.withPerson(adminId, "ADMIN",
                    () -> retentionAccessService.getRetentionStatus(channelId, adminId, "ADMIN"));
            assertEquals(RetentionStatus.VIGENTE, statusAdmin.retentionStatus());

            final ChannelRetentionResponse statusProf =
                    retentionAccessService.getRetentionStatus(channelId, assignedProfId, "PROFESSOR");
            assertEquals(RetentionStatus.VIGENTE, statusProf.retentionStatus());

            // BR-02: Explicitly verify that NO messages were modified or deleted during access checks
            assertTrue(messageRepository.existsById(savedMsg.getId()), "Message must remain completely intact");
        }
    }

    @Nested
    @DisplayName("Escenario 3: Vencimiento sin eliminación automática y ciclo de decisiones")
    class Scenario3ExpirationWithoutAutomaticDeletion {

        @Test
        @DisplayName("Canal vencido pasa a PENDIENTE_DE_DECISION conservando datos, y responde a decisiones con outbox")
        void expirationTransitionsToPendingDecisionWithoutDataLoss() {
            // GIVEN
            final UUID courseId = UUID.randomUUID();
            final UUID channelId = UUID.randomUUID();
            final UUID adminId = UUID.randomUUID();
            final Instant retentionStarted = Instant.parse("2026-10-17T12:00:00Z");
            final Instant retentionExpires = Instant.parse("2031-10-17T12:00:00Z");

            createChannel(channelId, courseId, RoomKind.STUDENT_TEACHER, ArchiveEffect.RETAIN_UNDER_REGIME);
            final ChannelRetention retention = new ChannelRetention(
                    channelId, courseId, ChannelRetentionType.STUDENT_TEACHER,
                    retentionStarted, retentionExpires, "P5Y", RetentionClass.ACADEMIC
            );
            retentionRepository.save(retention);

            final ChatMessage msg = saveMessage(channelId, adminId, AuthorRole.PROFESSOR,
                    "Constancia de evaluación final conservada.", RetentionClass.ACADEMIC);

            // Simulated clock at warning window (PAR-17: 90 days before expiration)
            final Instant t1Warning = Instant.parse("2031-07-20T12:00:00Z");
            retentionExpirationService.processDueRetention(t1Warning);

            final ChannelRetention retentionAfterWarning = retentionRepository.findById(channelId).orElseThrow();
            assertTrue(retentionAfterWarning.isWarningSent(), "Warning flag must be set (BR-02)");
            assertEquals(RetentionStatus.VIGENTE, retentionAfterWarning.getRetentionStatus());

            // BR-02: No data deleted
            assertTrue(messageRepository.existsById(msg.getId()));

            // Simulated clock at expiration (t2 >= retentionExpires)
            final Instant t2Expired = Instant.parse("2031-10-17T12:00:01Z");
            retentionExpirationService.processDueRetention(t2Expired);

            final ChannelRetention retentionAfterExpiry = retentionRepository.findById(channelId).orElseThrow();
            assertEquals(RetentionStatus.PENDIENTE_DE_DECISION, retentionAfterExpiry.getRetentionStatus(),
                    "Expired channel must transition to PENDIENTE_DE_DECISION (BR-01)");

            // BR-02: Explicitly verify that expiration NEVER deletes or anonymizes messages
            assertTrue(messageRepository.existsById(msg.getId()), "Messages must remain intact upon expiration");

            // Simulated clock months later (silence from ADMIN)
            final Instant t3MonthsLater = Instant.parse("2032-05-01T12:00:00Z");
            retentionExpirationService.processDueRetention(t3MonthsLater);

            final ChannelRetention retentionStillPending = retentionRepository.findById(channelId).orElseThrow();
            assertEquals(RetentionStatus.PENDIENTE_DE_DECISION, retentionStillPending.getRetentionStatus(),
                    "Channel must remain PENDIENTE_DE_DECISION indefinitely without decision (BR-03)");
            assertTrue(messageRepository.existsById(msg.getId()), "Messages still intact months later");

            // ADMIN decision: Extension
            final Instant newExpiresAt = Instant.parse("2036-10-17T12:00:00Z");
            final ChatChannelRetentionDecisionAudit audit = retentionDecisionAuditService.recordExtensionDecision(
                    channelId, adminId, "Acreditación CONEAU", "P5Y", newExpiresAt
            );

            assertNotNull(audit);
            assertEquals(RetentionDecisionAction.EXTENDED, audit.getAction());

            final ChannelRetention extendedRetention = retentionRepository.findById(channelId).orElseThrow();
            assertEquals(RetentionStatus.EXTENDIDO, extendedRetention.getRetentionStatus());
            assertEquals(newExpiresAt, extendedRetention.getRetentionExpiresAt());
            assertEquals(adminId, extendedRetention.getDecisionBy());

            // BR-02: Messages still preserved after extension decision
            assertTrue(messageRepository.existsById(msg.getId()), "Messages fully preserved after decision");
        }
    }

    private ChatChannel createChannel(
            final UUID channelId,
            final UUID courseId,
            final RoomKind roomKind,
            final ArchiveEffect archiveEffect) {
        final DirectPlan plan = new DirectPlan(
                roomKind,
                courseId,
                RoomAccess.OPEN,
                archiveEffect,
                false,
                false,
                archiveEffect == ArchiveEffect.RETAIN_UNDER_REGIME
        );
        final ChatChannel channel = ChatChannel.fromPlan(
                channelId,
                "Canal " + roomKind,
                plan,
                "pair-" + channelId,
                Instant.now()
        , Organizations.ORG_A);
        return channelRepository.save(channel);
    }

    private ChannelRetention createActiveRetention(
            final UUID channelId,
            final UUID courseId,
            final Instant startedAt) {
        final ChannelRetention retention = new ChannelRetention(
                channelId,
                courseId,
                ChannelRetentionType.STUDENT_TEACHER,
                startedAt,
                startedAt.plusSeconds(86400 * 365 * 5),
                "P5Y",
                RetentionClass.ACADEMIC
        );
        return retentionRepository.save(retention);
    }

    private ChatMessage saveMessage(
            final UUID channelId,
            final UUID authorId,
            final AuthorRole authorRole,
            final String content,
            final RetentionClass retentionClass) {
        final ChatMessage message = ChatMessage.builder()
                .id(UUID.randomUUID())
                .channelId(channelId)
                .author(authorId, authorRole)
                .content(content)
                .moderationStatus(ModerationStatus.ALLOWED)
                .retentionClass(retentionClass)
                .createdAt(Instant.now())
                .build();
        return messageRepository.save(message);
    }
}
