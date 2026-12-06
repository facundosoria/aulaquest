package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.services.impl.IntegrityAccessGuard;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.json.JsonMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Pruebas del detalle auditado de HU115. */
@ExtendWith(MockitoExtension.class)
class IntegrityReviewServiceTest {
    private static final String ACTOR_ID = "teacher-hu115";
    private static final Instant NOW = Instant.parse("2026-10-22T05:00:00Z");
    private static final UUID EVALUATION_ID = UUID.randomUUID();
    private static final UUID CONTENT_ID = UUID.randomUUID();
    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final long FLAGGED_VERSION = 501L;

    @Mock
    private NamedParameterJdbcTemplate jdbc;
    @Mock
    private IntegrityAccessGuard guard;
    @Mock
    private G01Port users;

    @Test
    @DisplayName("HU115 CA auditoría: leer detalle inserta actor, evaluación e instante")
    void detailAuditsTheReadBeforeReturningEvidence() {
        final EvaluationEntity evaluation = evaluation();
        when(guard.requireReviewable(TestOrganizations.PRIMARY, EVALUATION_ID, ACTOR_ID, false)).thenReturn(evaluation);
        when(jdbc.queryForObject(anyString(), any(Map.class), eq(UUID.class))).thenReturn(CHALLENGE_ID);
        when(jdbc.queryForObject(anyString(), any(Map.class), eq(String.class))).thenReturn("student-115");
        doNothing().when(jdbc).query(anyString(), any(Map.class), any(RowCallbackHandler.class));
        final IntegrityReviewService service = service();

        final var detail = service.detail(TestOrganizations.PRIMARY, EVALUATION_ID, ACTOR_ID, false);
        final ArgumentCaptor<SqlParameterSource> audit = ArgumentCaptor.forClass(SqlParameterSource.class);

        assertThat(detail.evaluationId()).isEqualTo(EVALUATION_ID);
        assertThat(detail.questions()).isEmpty();
        assertThat(detail.studentName()).isNull();
        verify(jdbc).update(anyString(), audit.capture());
        assertThat(audit.getValue().getValue("evaluation")).isEqualTo(EVALUATION_ID);
        assertThat(audit.getValue().getValue("actor")).isEqualTo(ACTOR_ID);
        assertThat(audit.getValue().getValue("at")).isEqualTo(NOW.atOffset(ZoneOffset.UTC));
        verify(jdbc).queryForObject(anyString(), any(Map.class), eq(UUID.class));
    }

    @Test
    @DisplayName("HU115 CA nombre ante sospecha: el nombre público aparece en el detalle cuando hay alertas y Usuarios responde")
    void detailIncludesThePublicNameWhenUsersResponds() throws SQLException {
        givenAFlaggedQuestion("{\"seqs\":[4,9]}");
        when(users.displayNameOf(TestOrganizations.PRIMARY, "student-115")).thenReturn(Optional.of("Ana Pérez"));

        final var detail = service().detail(TestOrganizations.PRIMARY, EVALUATION_ID, ACTOR_ID, false);

        assertThat(detail.studentName()).isEqualTo("Ana Pérez");
        assertThat(detail.questions().getFirst().flags().getFirst().evidenceSeqs()).containsExactly(4L, 9L);
    }

    @Test
    @DisplayName("HU115 CA nombre ante sospecha: una evaluación sin alertas no pide ni devuelve el nombre del alumno")
    void detailWithoutFlagsNeverAsksForTheName() {
        when(guard.requireReviewable(TestOrganizations.PRIMARY, EVALUATION_ID, ACTOR_ID, false)).thenReturn(evaluation());
        when(jdbc.queryForObject(anyString(), any(Map.class), eq(UUID.class))).thenReturn(CHALLENGE_ID);
        when(jdbc.queryForObject(anyString(), any(Map.class), eq(String.class))).thenReturn("student-115");
        doNothing().when(jdbc).query(anyString(), any(Map.class), any(RowCallbackHandler.class));

        assertThat(service().detail(TestOrganizations.PRIMARY, EVALUATION_ID, ACTOR_ID, false).studentName()).isNull();
        verify(users, never()).displayNameOf(any(UUID.class), anyString());
    }

    @Test
    @DisplayName("HU118 CA5: el detalle dice cuándo se vaciaron las fotos del texto por retención")
    void detailTellsWhenTheSnapshotsWerePurged() {
        final OffsetDateTime purgedAt = NOW.minusSeconds(3600).atOffset(ZoneOffset.UTC);
        when(guard.requireReviewable(TestOrganizations.PRIMARY, EVALUATION_ID, ACTOR_ID, false)).thenReturn(evaluation());
        when(jdbc.queryForObject(anyString(), any(Map.class), eq(UUID.class))).thenReturn(CHALLENGE_ID);
        when(jdbc.queryForObject(anyString(), any(Map.class), eq(String.class))).thenReturn("student-115");
        when(jdbc.queryForObject(contains("max(deleted_at)"), any(Map.class), eq(OffsetDateTime.class)))
                .thenReturn(purgedAt);
        when(jdbc.queryForObject(anyString(), any(Map.class), eq(Integer.class))).thenReturn(1);
        doNothing().when(jdbc).query(anyString(), any(Map.class), any(RowCallbackHandler.class));

        assertThat(service().detail(TestOrganizations.PRIMARY, EVALUATION_ID, ACTOR_ID, false).snapshotsPurgedAt())
                .isEqualTo(purgedAt.toInstant());
    }

    @Test
    @DisplayName("HU118 CA5: un intento que conserva sus fotos no trae fecha de vaciado")
    void detailWithoutPurgeHasNoPurgeDate() {
        when(guard.requireReviewable(TestOrganizations.PRIMARY, EVALUATION_ID, ACTOR_ID, false)).thenReturn(evaluation());
        when(jdbc.queryForObject(anyString(), any(Map.class), eq(UUID.class))).thenReturn(CHALLENGE_ID);
        when(jdbc.queryForObject(anyString(), any(Map.class), eq(String.class))).thenReturn("student-115");
        doNothing().when(jdbc).query(anyString(), any(Map.class), any(RowCallbackHandler.class));

        assertThat(service().detail(TestOrganizations.PRIMARY, EVALUATION_ID, ACTOR_ID, false).snapshotsPurgedAt()).isNull();
    }

    @Test
    @DisplayName("HU115 CA1: una evidencia ilegible deja la alerta sin secuencias y no rompe el detalle")
    void unreadableEvidenceDoesNotBreakTheDetail() throws SQLException {
        givenAFlaggedQuestion("{no es json");

        final var detail = service().detail(TestOrganizations.PRIMARY, EVALUATION_ID, ACTOR_ID, false);

        assertThat(detail.questions().getFirst().flags()).singleElement()
                .satisfies(flag -> assertThat(flag.evidenceSeqs()).isEmpty());
    }

    /** Una pregunta con una alerta OPEN y la evidencia dada; sin telemetría. */
    private void givenAFlaggedQuestion(final String evidence) throws SQLException {
        when(guard.requireReviewable(TestOrganizations.PRIMARY, EVALUATION_ID, ACTOR_ID, false)).thenReturn(evaluation());
        when(jdbc.queryForObject(anyString(), any(Map.class), eq(UUID.class))).thenReturn(CHALLENGE_ID);
        when(jdbc.queryForObject(anyString(), any(Map.class), eq(String.class))).thenReturn("student-115");
        final ResultSet flag = mock(ResultSet.class);
        when(flag.getLong("item_version_id")).thenReturn(FLAGGED_VERSION);
        when(flag.getObject("id", UUID.class)).thenReturn(UUID.randomUUID());
        when(flag.getString("code")).thenReturn("EXTERNAL_PASTE");
        when(flag.getString("severity")).thenReturn("REVIEW");
        when(flag.getString("status")).thenReturn("OPEN");
        when(flag.getObject("created_at", OffsetDateTime.class)).thenReturn(NOW.atOffset(ZoneOffset.UTC));
        when(flag.getString("evidence")).thenReturn(evidence);
        final ResultSet question = mock(ResultSet.class);
        when(question.getLong("item_version_id")).thenReturn(FLAGGED_VERSION);
        when(question.getInt("item_order")).thenReturn(1);
        when(question.getString("type")).thenReturn("OPEN_ANSWER");
        when(question.getString("statement")).thenReturn("Explicá la fotosíntesis");
        doAnswer(call -> {
            call.getArgument(2, RowCallbackHandler.class).processRow(flag);
            return null;
        }).when(jdbc).query(contains("FROM teoricos.integrity_flag"), any(Map.class), any(RowCallbackHandler.class));
        doNothing().when(jdbc).query(contains("FROM teoricos.attempt_telemetry_event"), any(Map.class),
                any(RowCallbackHandler.class));
        doAnswer(call -> {
            call.getArgument(2, RowCallbackHandler.class).processRow(question);
            return null;
        }).when(jdbc).query(contains("FROM teoricos.content_items"), any(Map.class), any(RowCallbackHandler.class));
    }

    @Test
    @DisplayName("HU115 CA auditoría: si falla el asiento no se devuelve un detalle")
    void auditFailureStopsDetailResponse() {
        when(guard.requireReviewable(TestOrganizations.PRIMARY, EVALUATION_ID, ACTOR_ID, false)).thenReturn(evaluation());
        when(jdbc.update(anyString(), any(SqlParameterSource.class)))
                .thenThrow(new DataAccessResourceFailureException("falló auditoría"));

        assertThatThrownBy(() -> service().detail(TestOrganizations.PRIMARY, EVALUATION_ID, ACTOR_ID, false))
                .isInstanceOf(DataAccessResourceFailureException.class);
        verify(jdbc, never()).queryForObject(anyString(), any(Map.class), eq(UUID.class));
    }

    @Test
    @DisplayName("el titulo cuenta el intento real del alumno en el desafio, no el numero del despacho")
    void detailNumbersTheAttemptAmongTheStudentsOnTheChallenge() {
        // El despacho dice 3 (attemptNumber de evaluation()), pero el alumno tiene una entrega anterior en el desafio: es el 2.
        when(guard.requireReviewable(TestOrganizations.PRIMARY, EVALUATION_ID, ACTOR_ID, false)).thenReturn(evaluation());
        when(jdbc.queryForObject(anyString(), any(Map.class), eq(UUID.class))).thenReturn(CHALLENGE_ID);
        when(jdbc.queryForObject(anyString(), any(Map.class), eq(String.class))).thenReturn("student-115");
        when(jdbc.queryForObject(contains("row_number() OVER"), any(Map.class), eq(Integer.class))).thenReturn(2);
        doNothing().when(jdbc).query(anyString(), any(Map.class), any(RowCallbackHandler.class));

        assertThat(service().detail(TestOrganizations.PRIMARY, EVALUATION_ID, ACTOR_ID, false).attemptLabel())
                .isEqualTo("Intento 2");
    }

    @Test
    @DisplayName("la lista acota la CTE de numeros por desafio y curso, y sin filtros no la acota")
    void listNarrowsTheAttemptNumbersOnlyByChallengeAndCohort() {
        final UUID cohort = UUID.randomUUID();
        final IntegrityReviewService service = service();
        when(jdbc.queryForObject(anyString(), any(SqlParameterSource.class), eq(Long.class))).thenReturn(0L);
        final ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);

        service.list(TestOrganizations.PRIMARY, ACTOR_ID, false, cohort, CHALLENGE_ID, "OPEN", PageRequest.of(0, 10));
        service.list(TestOrganizations.PRIMARY, ACTOR_ID, false, null, null, "OPEN", PageRequest.of(0, 10));

        verify(jdbc, times(2)).query(sql.capture(), any(SqlParameterSource.class), any(RowMapper.class));
        final String filtered = sql.getAllValues().get(0);
        final String unfiltered = sql.getAllValues().get(1);
        assertThat(filtered.substring(0, filtered.indexOf("SELECT e.id evaluation_id")))
                .contains("AND c.challenge_id=:challenge ").contains("AND c2.course_cohort_id=:cohort");
        assertThat(unfiltered.substring(0, unfiltered.indexOf("SELECT e.id evaluation_id")))
                .doesNotContain(":challenge").doesNotContain(":cohort");
    }

    private IntegrityReviewService service() {
        return new IntegrityReviewService(jdbc, guard, users, Clock.fixed(NOW, ZoneOffset.UTC),
                JsonMapper.builder().build(), new TransactionTemplate(mock(PlatformTransactionManager.class)));
    }

    private static EvaluationEntity evaluation() {
        return EvaluationEntity.builder().id(EVALUATION_ID).deliveryId(ATTEMPT_ID).contentId(CONTENT_ID)
                .closedAt(NOW).attemptNumber(3).build();
    }
}
