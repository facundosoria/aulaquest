package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.configs.IntegrityContactSettings;
import ar.edu.utn.frc.tup.p4.dtos.integrity.contact.IntegrityContactHistoryItem;
import ar.edu.utn.frc.tup.p4.dtos.integrity.contact.IntegrityContactResponse;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.entities.IntegrityContactEntity;
import ar.edu.utn.frc.tup.p4.entities.IntegrityFlagEntity;
import ar.edu.utn.frc.tup.p4.events.IntegrityReviewRequestedPayload;
import ar.edu.utn.frc.tup.p4.events.OutboxEventWriter;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.models.IntegrityFlagCode;
import ar.edu.utn.frc.tup.p4.models.IntegrityFlagStatus;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.IntegrityContactRepository;
import ar.edu.utn.frc.tup.p4.repositories.IntegrityFlagRepository;
import ar.edu.utn.frc.tup.p4.services.impl.IntegrityAccessGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.TreeSet;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * HU117 - El contacto del profesor con el alumno desde una alerta de integridad: el estado de la alerta, el
 * historial, la autorizacion por evaluacion y el aviso al alumno.
 */
@ExtendWith(MockitoExtension.class)
class IntegrityContactServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-22T14:05:00Z");
    private static final String TEACHER = "8f14e45f-ceea-467a-9575-1a2b3c4d5e6f";
    private static final String STUDENT = "3fa85f64-5717-4562-b3fc-2c963f66afa6";
    private static final String MESSAGE = "Pasa por mi consulta el jueves.";
    private static final UUID EVALUATION = UUID.randomUUID();
    private static final UUID CONTENT = UUID.randomUUID();
    private static final UUID ATTEMPT = UUID.randomUUID();
    private static final UUID CHALLENGE = UUID.randomUUID();
    private static final UUID FLAG = UUID.randomUUID();
    private static final String TOPIC = "notifications.events";

    @Mock
    private IntegrityAccessGuard guard;
    @Mock
    private IntegrityFlagRepository flags;
    @Mock
    private IntegrityContactRepository contacts;
    @Mock
    private DraftAttemptRepository drafts;
    @Mock
    private ContentRepository contentRepository;
    @Mock
    private OutboxEventWriter outbox;

    private IntegrityContactService service;
    private IntegrityFlagEntity flag;

    @BeforeEach
    void setUp() {
        service = build(false);
        flag = new IntegrityFlagEntity(FLAG, ATTEMPT, EVALUATION, 56L, IntegrityFlagCode.EXTERNAL_PASTE, "{}", NOW);
        lenient().when(guard.requireCorrector(TestOrganizations.PRIMARY, EVALUATION, TEACHER)).thenReturn(evaluation());
        lenient().when(guard.requireReviewable(TestOrganizations.PRIMARY, EVALUATION, TEACHER, false)).thenReturn(evaluation());
    }

    @Test
    @DisplayName("HU117 CA2 - una alerta OPEN pasa a CONTACTED y el contacto queda registrado en el historial")
    void openFlagBecomesContacted() {
        stubFlagAndStudent();

        final IntegrityContactResponse response = service.contact(TestOrganizations.PRIMARY, TEACHER, EVALUATION, FLAG, MESSAGE);

        assertThat(response.flagStatus()).isEqualTo(IntegrityFlagStatus.CONTACTED);
        assertThat(flag.getStatus()).isEqualTo(IntegrityFlagStatus.CONTACTED);
        final ArgumentCaptor<IntegrityContactEntity> saved = ArgumentCaptor.forClass(IntegrityContactEntity.class);
        verify(contacts).save(saved.capture());
        assertThat(saved.getValue().getId()).isEqualTo(response.contactId());
        assertThat(saved.getValue().getFlagId()).isEqualTo(FLAG);
        assertThat(saved.getValue().getEvaluationId()).isEqualTo(EVALUATION);
        assertThat(saved.getValue().getActorId()).isEqualTo(TEACHER);
        assertThat(saved.getValue().getMessage()).isEqualTo(MESSAGE);
        assertThat(saved.getValue().getCreatedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("HU117 CA2 - una alerta ya CONTACTED admite otro contacto y sigue CONTACTED")
    void contactedFlagAcceptsAnotherContact() {
        flag.setStatus(IntegrityFlagStatus.CONTACTED);
        stubFlagAndStudent();

        final IntegrityContactResponse response = service.contact(TestOrganizations.PRIMARY, TEACHER, EVALUATION, FLAG, "Segundo aviso");

        assertThat(response.flagStatus()).isEqualTo(IntegrityFlagStatus.CONTACTED);
        verify(contacts).save(any(IntegrityContactEntity.class));
    }

    @ParameterizedTest
    @EnumSource(value = IntegrityFlagStatus.class, names = {"DISMISSED", "CONFIRMED"})
    @DisplayName("HU117 CA2 - una alerta descartada o confirmada da 409 y no guarda ni avisa nada")
    void resolvedFlagIsConflict(final IntegrityFlagStatus resolved) {
        flag.setStatus(resolved);
        when(flags.lockByIdAndEvaluationIdAndOrganizationId(FLAG, EVALUATION, TestOrganizations.PRIMARY)).thenReturn(Optional.of(flag));

        assertThatThrownBy(() -> service.contact(TestOrganizations.PRIMARY, TEACHER, EVALUATION, FLAG, MESSAGE))
                .isInstanceOfSatisfying(TheoryException.class, error -> {
                    assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(error.code()).isEqualTo(TheoryErrorCode.THEORY_INTEGRITY_FLAG_RESOLVED);
                });
        verify(contacts, never()).save(any());
        verify(outbox, never()).write(any(), anyString());
    }

    @Test
    @DisplayName("HU117 CA4 - una evaluacion de un profesor ajeno o inexistente da 404 y no se guarda nada")
    void foreignEvaluationIsNotFound() {
        when(guard.requireCorrector(TestOrganizations.PRIMARY, EVALUATION, "otro-profesor"))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "no existe la evaluacion"));

        assertThatThrownBy(() -> service.contact(TestOrganizations.PRIMARY, "otro-profesor", EVALUATION, FLAG, MESSAGE))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(contacts, never()).save(any());
    }

    @Test
    @DisplayName("HU117 CA4 - una alerta de otra evaluacion da 404: no se contacta por una alerta ajena")
    void flagFromAnotherEvaluationIsNotFound() {
        when(flags.lockByIdAndEvaluationIdAndOrganizationId(FLAG, EVALUATION, TestOrganizations.PRIMARY)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.contact(TestOrganizations.PRIMARY, TEACHER, EVALUATION, FLAG, MESSAGE))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(contacts, never()).save(any());
    }

    @Test
    @DisplayName("HU117 CA1 - con los avisos apagados el contacto queda registrado y notified es false")
    void disabledNoticesStillRegisterTheContact() {
        stubFlagAndStudent();

        final IntegrityContactResponse response = service.contact(TestOrganizations.PRIMARY, TEACHER, EVALUATION, FLAG, MESSAGE);

        assertThat(response.notified()).isFalse();
        verify(contacts).save(any(IntegrityContactEntity.class));
        verify(outbox, never()).write(any(), anyString());
    }

    @Test
    @DisplayName("HU117 CA1 - con los avisos encendidos el alumno del borrador recibe el evento por la outbox")
    void enabledNoticesWriteTheEventForTheStudentOfTheDraft() {
        service = build(true);
        stubFlagAndStudent();
        when(contentRepository.findByIdAndOrganizationIdAndDeletedAtIsNull(CONTENT, TestOrganizations.PRIMARY)).thenReturn(Optional.of(content()));

        final IntegrityContactResponse response = service.contact(TestOrganizations.PRIMARY, TEACHER, EVALUATION, FLAG, MESSAGE);

        assertThat(response.notified()).isTrue();
        final ArgumentCaptor<OutboxEventWriter.PendingEvent> event = ArgumentCaptor.forClass(OutboxEventWriter.PendingEvent.class);
        verify(outbox).write(event.capture(), eq(TOPIC));
        assertThat(event.getValue().eventType()).isEqualTo("INTEGRITY_REVIEW_REQUESTED");
        assertThat(event.getValue().key()).isEqualTo(STUDENT);
        assertThat(event.getValue().aggregateId()).isEqualTo(FLAG.toString());
        final IntegrityReviewRequestedPayload payload = (IntegrityReviewRequestedPayload) event.getValue().payload();
        assertThat(payload.studentId()).isEqualTo(STUDENT);
        assertThat(payload.challengeId()).isEqualTo(CHALLENGE.toString());
        assertThat(payload.teacherId()).isEqualTo(TEACHER);
        assertThat(payload.message()).isEqualTo(MESSAGE);
        assertThat(payload.requestedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("HU117 CA1 - un alumno que no es UUID no recibe aviso: el contacto queda y notified es false")
    void studentThatIsNotAnUuidGetsNoNotice() {
        service = build(true);
        draftFor("no-es-uuid");
        when(flags.lockByIdAndEvaluationIdAndOrganizationId(FLAG, EVALUATION, TestOrganizations.PRIMARY)).thenReturn(Optional.of(flag));

        final IntegrityContactResponse response = service.contact(TestOrganizations.PRIMARY, TEACHER, EVALUATION, FLAG, MESSAGE);

        assertThat(response.notified()).isFalse();
        verify(contacts).save(any(IntegrityContactEntity.class));
        verify(outbox, never()).write(any(), anyString());
    }

    @Test
    @DisplayName("HU117 CA1 - una alerta sin borrador vivo (inexistente o dado de baja) no tiene alumno al que contactar: 404")
    void flagWithoutDraftHasNoStudent() {
        when(flags.lockByIdAndEvaluationIdAndOrganizationId(FLAG, EVALUATION, TestOrganizations.PRIMARY)).thenReturn(Optional.of(flag));
        when(drafts.findByDeliveryIdAndOrganizationIdAndDeletedAtIsNull(ATTEMPT, TestOrganizations.PRIMARY)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.contact(TestOrganizations.PRIMARY, TEACHER, EVALUATION, FLAG, MESSAGE))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(contacts, never()).save(any());
    }

    @Test
    @DisplayName("HU117 CA3 - el payload viaja con las claves exactas del pedido al Tema 11")
    void payloadKeysMatchTheRequestToTheTeamEleven() {
        final JsonMapper mapper = JsonMapper.builder().build();
        final JsonNode node = mapper.valueToTree(new IntegrityReviewRequestedPayload(STUDENT, null, CHALLENGE.toString(),
                null, TEACHER, null, MESSAGE, NOW));

        assertThat(new TreeSet<>(node.propertyNames())).containsExactly("challenge_id", "challenge_title", "course_id",
                "message", "requested_at", "student_id", "teacher_id", "teacher_name");
        assertThat(IntegrityContactService.EVENT_TYPE).isEqualTo("INTEGRITY_REVIEW_REQUESTED");
    }

    @Test
    @DisplayName("HU117 CA2 - el historial de una alerta lista sus contactos del mas viejo al mas nuevo")
    void historyListsTheContactsOfTheFlagInOrder() {
        final IntegrityContactEntity first = new IntegrityContactEntity(UUID.randomUUID(), FLAG, EVALUATION, TEACHER,
                "Primero", NOW);
        final IntegrityContactEntity second = new IntegrityContactEntity(UUID.randomUUID(), FLAG, EVALUATION, TEACHER,
                "Segundo", NOW.plusSeconds(60));
        when(flags.findByIdAndEvaluationIdAndOrganizationIdAndDeletedAtIsNull(FLAG, EVALUATION, TestOrganizations.PRIMARY)).thenReturn(Optional.of(flag));
        when(contacts.findByFlagIdAndOrganizationIdAndDeletedAtIsNullOrderByCreatedAtAscIdAsc(FLAG, TestOrganizations.PRIMARY)).thenReturn(List.of(first, second));

        final List<IntegrityContactHistoryItem> history = service.history(TestOrganizations.PRIMARY, TEACHER, false, EVALUATION, FLAG);

        assertThat(history).containsExactly(
                new IntegrityContactHistoryItem(first.getId(), TEACHER, "Primero", NOW),
                new IntegrityContactHistoryItem(second.getId(), TEACHER, "Segundo", NOW.plusSeconds(60)));
    }

    @Test
    @DisplayName("HU117 CA4 - el historial de una evaluacion ajena da 404 y no se lee ningun contacto")
    void foreignTeacherCannotReadTheHistory() {
        when(guard.requireReviewable(TestOrganizations.PRIMARY, EVALUATION, "otro-profesor", false))
                .thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "no existe la evaluacion"));

        assertThatThrownBy(() -> service.history(TestOrganizations.PRIMARY, "otro-profesor", false, EVALUATION, FLAG))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(contacts, never()).findByFlagIdAndOrganizationIdAndDeletedAtIsNullOrderByCreatedAtAscIdAsc(any(), any());
    }

    @Test
    @DisplayName("HU117 CA4 - una alerta de otra evaluacion da 404 aunque la evaluacion sea del profesor")
    void historyOfAFlagFromAnotherEvaluationIsNotFound() {
        when(flags.findByIdAndEvaluationIdAndOrganizationIdAndDeletedAtIsNull(FLAG, EVALUATION, TestOrganizations.PRIMARY)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.history(TestOrganizations.PRIMARY, TEACHER, false, EVALUATION, FLAG))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(contacts, never()).findByFlagIdAndOrganizationIdAndDeletedAtIsNullOrderByCreatedAtAscIdAsc(any(), any());
    }

    private void stubFlagAndStudent() {
        when(flags.lockByIdAndEvaluationIdAndOrganizationId(FLAG, EVALUATION, TestOrganizations.PRIMARY)).thenReturn(Optional.of(flag));
        draftFor(STUDENT);
    }

    private void draftFor(final String studentId) {
        when(drafts.findByDeliveryIdAndOrganizationIdAndDeletedAtIsNull(ATTEMPT, TestOrganizations.PRIMARY)).thenReturn(Optional.of(DraftAttemptEntity.builder().correctionDeadlineHours(72)
                .deliveryId(ATTEMPT).contentId(CONTENT).studentId(studentId).build()));
    }

    private IntegrityContactService build(final boolean enabled) {
        return new IntegrityContactService(guard, flags, contacts, drafts, contentRepository, outbox,
                new IntegrityContactSettings(enabled, TOPIC), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static EvaluationEntity evaluation() {
        return EvaluationEntity.builder().id(EVALUATION).contentId(CONTENT).build();
    }

    private static ContentEntity content() {
        final ContentEntity content = new ContentEntity();
        content.setId(CONTENT);
        content.setChallengeId(CHALLENGE);
        return content;
    }
}
