package com.utn.socialnotifications.chat.retention.bdd;

import com.utn.socialnotifications.chat.channel.ChannelMessageNotFoundException;
import com.utn.socialnotifications.chat.channel.ChannelMessagePage;
import com.utn.socialnotifications.chat.channel.ChannelMessageResponse;
import com.utn.socialnotifications.chat.channel.CourseChannelService;
import com.utn.socialnotifications.chat.conversation.ArchiveEffect;
import com.utn.socialnotifications.chat.conversation.DirectPlan;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.AuthorType;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.model.RetentionClass;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessagePurgeRef;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.retention.service.RetentionStartService;
import com.utn.socialnotifications.chat.service.AgentMentionParser;
import com.utn.socialnotifications.chat.service.AgentResponseService;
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
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end BDD acceptance test suite for user story HU 5/4 (T01, T02, T03, T05).
 *
 * <p>Automates all acceptance scenarios from HU 5/4 specification:
 * <ul>
 *     <li>Escenario 1: La invocación sobrevive a la purga física.</li>
 *     <li>Escenario 2: Clasificación en el envío (retention_class = AI, invocation_id).</li>
 *     <li>Escenario 3: Visibilidad posterior al archivado restringida por rol.</li>
 *     <li>Caso límite: Canal mixto conteniendo solo ACADEMIC y AI tras la purga.</li>
 *     <li>Regla BR-01: Verificación explícita de lo que se conserva y lo que se borra.</li>
 * </ul>
 * </p>
 */
@SpringBootTest
@Transactional
@DisplayName("HU 5/4 — Exclusión de purga física para interacciones con agente de IA (BDD Acceptance Suite)")
@SuppressWarnings({"PMD.CommentSize", "PMD.TooManyMethods", "PMD.ExcessiveImports",
        "PMD.JUnitTestsShouldIncludeAssert", "PMD.AtLeastOneConstructor", "checkstyle:ParameterNumber"})
class AiInteractionRetentionBddTest {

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
    private RetentionStartService retentionStartService;

    @Autowired
    private CourseChannelService courseChannelService;

    @Autowired
    private AgentResponseService agentResponseService;

    @Nested
    @DisplayName("Escenario 1: La invocación sobrevive a la purga (BR-01)")
    @org.junit.jupiter.api.Disabled("Purge removed per L1")
    class Scenario1AiInvocationSurvivesPurge {

        @Test
        @DisplayName("Dado un canal con mensajes sociales e invocación AI, al archivar y purgar, solo los sociales desaparecen")
        void aiInvocationAndResponseSurvivePurgeWhileSocialMessagesAreDeleted() {
            // GIVEN: un canal grupal con mensajes sociales y una invocación al agente con su respuesta
            final UUID courseId = UUID.randomUUID();
            final UUID channelId = UUID.randomUUID();
            final UUID studentId = UUID.randomUUID();
            final UUID agentId = UUID.randomUUID();
            final UUID invocationId = UUID.randomUUID();

            createGroupChannel(channelId, courseId);

            final ChatMessage socialMsg1 = saveMessage(channelId, studentId, AuthorRole.STUDENT,
                    "Hola chicos, armamos grupo de estudio?", RetentionClass.SOCIAL, null);
            final ChatMessage socialMsg2 = saveMessage(channelId, studentId, AuthorRole.STUDENT,
                    "Dale, me sumo!", RetentionClass.SOCIAL, null);

            final ChatMessage invocationMsg = saveAiMessage(channelId, studentId, AuthorRole.STUDENT,
                    "@agente ¿cómo implemento una cola?", invocationId);
            final ChatMessage responseMsg = saveAiMessage(channelId, agentId, AuthorRole.AGENT,
                    "Puedes implementar una cola utilizando un deque o una LinkedList.", invocationId);

            final Instant simulatedArchivedAt = Instant.parse("2026-10-19T10:00:00Z");
            final Instant expectedExpiresAt = Instant.parse("2031-10-19T10:00:00Z");

            // WHEN: el curso pasa a ARCHIVED y se ejecuta la purga social del canal
            retentionStartService.startRetentionForCourse(UUID.randomUUID(), courseId, simulatedArchivedAt);
            final Object purgeResult =
                    null;

            // THEN: BR-01: Verificación explícita de lo que se borra y lo que se conserva
            // removed
            // removed purge assertion

            // 1. Los mensajes sociales ya no existen en la base
            assertFalse(messageRepository.existsById(socialMsg1.getId()), "Social message 1 must be deleted from DB");
            assertFalse(messageRepository.existsById(socialMsg2.getId()), "Social message 2 must be deleted from DB");

            // 2. La invocación y su respuesta siguen presentes con retention_class = AI y retention_until calculado
            assertTrue(messageRepository.existsById(invocationMsg.getId()), "AI invocation must survive purge");
            assertTrue(messageRepository.existsById(responseMsg.getId()), "AI response must survive purge");

            final ChatMessage reloadedInvocation = messageRepository.findById(invocationMsg.getId()).orElseThrow();
            final ChatMessage reloadedResponse = messageRepository.findById(responseMsg.getId()).orElseThrow();

            assertEquals(RetentionClass.AI, reloadedInvocation.getRetentionClass());
            assertEquals(RetentionClass.AI, reloadedResponse.getRetentionClass());
            assertEquals(invocationId, reloadedInvocation.getInvocationId());
            assertEquals(invocationId, reloadedResponse.getInvocationId());
            assertEquals(expectedExpiresAt, reloadedInvocation.getRetentionUntil(),
                    "retention_until must be exactly 5 years from archive date (PAR-16)");
            assertEquals(expectedExpiresAt, reloadedResponse.getRetentionUntil(),
                    "Response retention_until must match invocation unit");
        }
    }

    @Nested
    @DisplayName("Escenario 2: Clasificación en el envío (CA1, CA2)")
    class Scenario2ClassificationAtSend {

        @Test
        @DisplayName("Alumno escribe '@agente ¿cómo recorro una lista?': persiste con retention_class = AI antes del archivado")
        void mentionAtSendIsClassifiedAsAiWithSharedInvocationIdBeforeArchiving() {
            // GIVEN: un alumno en un canal grupal de curso
            final UUID courseId = UUID.randomUUID();
            final UUID channelId = UUID.randomUUID();
            final UUID studentId = UUID.randomUUID();
            final UUID agentId = UUID.randomUUID();
            final UUID invocationId = UUID.randomUUID();
            final String textWithMention = "@agente ¿cómo recorro una lista?";
            final String textWithoutMention = "Hola a todos, cuándo rinden?";

            createGroupChannel(channelId, courseId);
            enrollMember(channelId, studentId, ParticipantRole.STUDENT);

            // WHEN: se clasifica el mensaje con mención en el momento del envío
            assertTrue(AgentMentionParser.mentionsAgent(textWithMention),
                    "Parser must detect standalone @agente mention");
            assertFalse(AgentMentionParser.mentionsAgent(textWithoutMention),
                    "Parser must not match when @agente is absent");

            final RetentionClass promptClass = AgentMentionParser.mentionsAgent(textWithMention)
                    ? RetentionClass.AI : RetentionClass.SOCIAL;
            final ChatMessage studentPrompt = saveMessage(channelId, studentId, AuthorRole.STUDENT,
                    textWithMention, promptClass, invocationId);

            // Persistencia de la respuesta del agente asociada a la invocación
            final ChatMessage agentResponse = agentResponseService.persistResponse(
                    channelId, agentId, "Para recorrer una lista puedes usar un bucle for-each...",
                    invocationId, studentPrompt.getId()
            );

            // Mensaje sin mención en el mismo canal
            final ChatMessage regularMsg = saveMessage(channelId, studentId, AuthorRole.STUDENT,
                    textWithoutMention, RetentionClass.SOCIAL, null);

            // THEN: la invocación y la respuesta quedan con retention_class = AI y el mismo invocation_id
            assertEquals(RetentionClass.AI, studentPrompt.getRetentionClass());
            assertEquals(invocationId, studentPrompt.getInvocationId());
            assertNull(studentPrompt.getRetentionUntil(),
                    "retention_until must be null prior to any course archive event");

            assertEquals(RetentionClass.AI, agentResponse.getRetentionClass());
            assertEquals(invocationId, agentResponse.getInvocationId());
            assertEquals(AuthorRole.AGENT, agentResponse.getAuthorRole());
            assertEquals(AuthorType.AGENT, agentResponse.getAuthorType());
            assertEquals(studentPrompt.getId(), agentResponse.getParentMessageId());

            // El mensaje sin mención queda SOCIAL con invocation_id nulo
            assertEquals(RetentionClass.SOCIAL, regularMsg.getRetentionClass());
            assertNull(regularMsg.getInvocationId());
        }
    }

    @Nested
    @DisplayName("Escenario 3: Visibilidad posterior al archivado (CA3)")
    class Scenario3VisibilityAfterArchiveByRole {

        @Test
        @DisplayName("Alumno no ve invocaciones AI archivadas; ADMIN y docente asignado sí las ven con su vencimiento")
        void studentCannotSeeConservedAiInteractionsWhileAdminAndProfCan() {
            // GIVEN: curso archivado con invocaciones AI conservadas
            final UUID courseId = UUID.randomUUID();
            final UUID channelId = UUID.randomUUID();
            final UUID studentId = UUID.randomUUID();
            final UUID profId = UUID.randomUUID();
            final UUID adminId = UUID.randomUUID();
            final UUID invocationId = UUID.randomUUID();

            createGroupChannel(channelId, courseId);
            enrollMember(channelId, studentId, ParticipantRole.STUDENT);
            courseMembershipRepository.save(new CourseMembershipProjection(
                    courseId, profId, ParticipantRole.PROFESSOR, Instant.now()
            ));

            final ChatMessage invocationMsg = saveAiMessage(channelId, studentId, AuthorRole.STUDENT,
                    "@agente resolver ejercicio 4", invocationId);
            saveAiMessage(channelId, UUID.randomUUID(), AuthorRole.AGENT,
                    "Aquí tienes la resolución guiada.", invocationId);

            final Instant archivedAt = Instant.parse("2026-10-19T10:00:00Z");
            retentionStartService.startRetentionForCourse(UUID.randomUUID(), courseId, archivedAt);

            // WHEN: alumno consulta el historial del canal archivado
            final ChannelMessagePage studentHistory = courseChannelService.history(
                    channelId, studentId, "STUDENT", null, 10
            );

            // THEN: el alumno no ve ninguna de las invocaciones AI conservadas (CA3)
            assertNotNull(studentHistory);
            assertTrue(studentHistory.messages().isEmpty(), "Student must see 0 AI messages in archived channel");

            // Alumno intentando centrar historial ('around') sobre la invocación AI recibe Not Found
            assertThrows(ChannelMessageNotFoundException.class, () ->
                    courseChannelService.around(channelId, studentId, "STUDENT", invocationMsg.getId(), 5)
            );

            // WHEN: ADMIN consulta el historial del canal archivado
            final ChannelMessagePage adminHistory = RequestIdentityScope.withPerson(adminId, "ADMIN",
                    () -> courseChannelService.history(channelId, adminId, "ADMIN", null, 10));

            // THEN: el ADMIN ve las invocaciones AI con su retention_until calculado (CA3)
            assertNotNull(adminHistory);
            assertEquals(2, adminHistory.messages().size(), "Admin must see conserved AI interactions");

            final ChannelMessageResponse adminFirstMsg = adminHistory.messages().get(0);
            assertNotNull(adminFirstMsg.retentionUntil(), "Admin must see retention_until for conserved messages");
            assertEquals(Instant.parse("2031-10-19T10:00:00Z"), adminFirstMsg.retentionUntil());

            // WHEN: Docente asignado consulta el historial del canal archivado
            final ChannelMessagePage profHistory = courseChannelService.history(
                    channelId, profId, "PROFESSOR", null, 10
            );

            // THEN: el docente asignado también ve las invocaciones AI conservadas con su vencimiento
            assertNotNull(profHistory);
            assertEquals(2, profHistory.messages().size(), "Authorized professor must see conserved AI interactions");
            assertEquals(Instant.parse("2031-10-19T10:00:00Z"), profHistory.messages().get(0).retentionUntil());
        }
    }

    @Nested
    @DisplayName("Caso Límite: Canal mixto conteniendo solo ACADEMIC y AI tras la purga")
    @org.junit.jupiter.api.Disabled("Purge removed per L1")
    class Scenario4MixedChannelLimitCase {

        @Test
        @DisplayName("Canal con las tres clases mezcladas termina conteniendo únicamente mensajes ACADEMIC y AI (BR-01)")
        void mixedChannelPurgeLeavesOnlyAcademicAndAiMessages() {
            // GIVEN: un canal grupal con mensajes de las tres clases de retención
            final UUID courseId = UUID.randomUUID();
            final UUID channelId = UUID.randomUUID();
            final UUID studentId = UUID.randomUUID();
            final UUID teacherId = UUID.randomUUID();
            final UUID invocationId = UUID.randomUUID();

            createGroupChannel(channelId, courseId);

            final ChatMessage social1 = saveMessage(channelId, studentId, AuthorRole.STUDENT,
                    "Alguien para almorzar?", RetentionClass.SOCIAL, null);
            final ChatMessage social2 = saveMessage(channelId, studentId, AuthorRole.STUDENT,
                    "Yo salgo en 10", RetentionClass.SOCIAL, null);

            final ChatMessage academic1 = saveMessage(channelId, teacherId, AuthorRole.PROFESSOR,
                    "Entrega final de TP fijada para el 30/11.", RetentionClass.ACADEMIC, null);

            final ChatMessage aiPrompt = saveMessage(channelId, studentId, AuthorRole.STUDENT,
                    "@agente ¿cómo funciona quicksort?", RetentionClass.AI, invocationId);
            final ChatMessage aiReply = saveMessage(channelId, UUID.randomUUID(), AuthorRole.AGENT,
                    "Quicksort elige un pivote y particiona el arreglo...", RetentionClass.AI, invocationId);

            final Instant archivedAt = Instant.parse("2026-10-19T10:00:00Z");

            // WHEN: se archiva el curso y se ejecuta la purga social del canal
            retentionStartService.startRetentionForCourse(UUID.randomUUID(), courseId, archivedAt);
            final Object result =
                    null;

            // THEN: BR-01: Se verifica exactamente lo que se borra y lo que se conserva
            // removed purge assertion
            assertFalse(messageRepository.existsById(social1.getId()), "Social message 1 must be deleted");
            assertFalse(messageRepository.existsById(social2.getId()), "Social message 2 must be deleted");

            assertTrue(messageRepository.existsById(academic1.getId()), "Academic message must be preserved");
            assertTrue(messageRepository.existsById(aiPrompt.getId()), "AI prompt message must be preserved");
            assertTrue(messageRepository.existsById(aiReply.getId()), "AI reply message must be preserved");

            // Criterio de aceptación: El canal termina conteniendo ÚNICAMENTE mensajes ACADEMIC y AI tras la purga
            final List<ChatMessagePurgeRef> remainingInChannel = messageRepository.findPurgeRefsByChannelId(channelId);
            assertEquals(3, remainingInChannel.size(), "Channel must hold exactly 3 conserved messages");

            assertThat(remainingInChannel)
                    .extracting(ChatMessagePurgeRef::getRetentionClass)
                    .containsOnly(RetentionClass.ACADEMIC, RetentionClass.AI)
                    .doesNotContain(RetentionClass.SOCIAL);
        }
    }

    @Nested
    @DisplayName("Inmutabilidad y Reclamo de Vencimientos (HU 5/2, HU 5/5)")
    class Scenario5ImmutabilityAndExpirationClaim {

        @Test
        @DisplayName("Al vencer el plazo de conservación, las invocaciones AI son reclamadas para la bandeja de decisiones")
        void expiredAiInteractionsAreClaimedForDecisionTray() {
            final UUID courseId = UUID.randomUUID();
            final UUID channelId = UUID.randomUUID();
            final UUID studentId = UUID.randomUUID();
            final UUID invocationId = UUID.randomUUID();

            createGroupChannel(channelId, courseId);
            final ChatMessage aiMsg = saveAiMessage(channelId, studentId, AuthorRole.STUDENT,
                    "@agente pregunta histórica", invocationId);

            final Instant archivedAt = Instant.parse("2021-10-19T10:00:00Z");
            retentionStartService.startRetentionForCourse(UUID.randomUUID(), courseId, archivedAt);

            // Reclamo de vencimientos a fecha actual (2026)
            final Instant now = Instant.parse("2026-10-20T10:00:00Z");
            final List<ChatMessage> claimed = messageRepository.claimExpiredAiMessages(now, 10);

            assertFalse(claimed.isEmpty(), "Expired AI messages must be claimed for decision tray batch");
            assertTrue(claimed.stream().anyMatch(m -> m.getId().equals(aiMsg.getId())));
        }
    }

    private ChatChannel createGroupChannel(final UUID channelId, final UUID courseId) {
        final DirectPlan plan = new DirectPlan(
                RoomKind.GROUP,
                courseId,
                RoomAccess.OPEN,
                ArchiveEffect.UNTOUCHED,
                false,
                false,
                false
        );
        final ChatChannel channel = ChatChannel.fromPlan(
                channelId,
                "Canal Grupal BDD",
                plan,
                "bdd-group-" + channelId,
                Instant.now()
        , Organizations.ORG_A);
        return channelRepository.save(channel);
    }

    private void enrollMember(final UUID channelId, final UUID userId, final ParticipantRole role) {
        final ChatChannelMember member = new ChatChannelMember(
                UUID.randomUUID(),
                channelId,
                userId,
                role,
                Instant.now()
        );
        memberRepository.save(member);
    }

    private ChatMessage saveAiMessage(
            final UUID channelId,
            final UUID authorId,
            final AuthorRole authorRole,
            final String content,
            final UUID invocationId) {
        return saveMessage(channelId, authorId, authorRole, content, RetentionClass.AI, invocationId);
    }

    private ChatMessage saveMessage(
            final UUID channelId,
            final UUID authorId,
            final AuthorRole authorRole,
            final String content,
            final RetentionClass retentionClass,
            final UUID invocationId) {
        final ChatMessage message = ChatMessage.builder()
                .id(UUID.randomUUID())
                .channelId(channelId)
                .author(authorId, authorRole)
                .content(content)
                .moderationStatus(ModerationStatus.ALLOWED)
                .retentionClass(retentionClass)
                .invocationId(invocationId)
                .createdAt(Instant.now())
                .build();
        return messageRepository.save(message);
    }
}
