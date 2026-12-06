package ar.edu.utn.frc.tup.p4.events;

import ar.edu.utn.frc.tup.p4.entities.CourseCohortStateEntity;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEventException;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortStateRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * HU51 #4841 (CI-54): la proyeccion del archivado de cohortes desde {@code courses.events}, con el sobre de
 * {@code contratos-kafka} v10.
 */
@ExtendWith(MockitoExtension.class)
class CourseCohortArchivedHandlerTest {

    private static final Instant NOW = Instant.parse("2026-12-16T03:00:00Z");

    private static final UUID COHORT = UUID.fromString("786b5411-3abe-42a7-a49d-f42f64d6d001");

    private static final String ENVELOPE = """
            {"event_id": "%s", "event_type": "%s", "event_version": %s, "timestamp": "2026-12-16T00:00:00Z",
             "producer": "tema-02-cursos-matricula",
             "payload": {"course_cohort_id": %s, "course_base_id": "3207945e-0256-48ce-bf44-07b84d722d8a",
                         "archived_at": %s}}
            """;

    @Mock
    private CourseCohortStateRepository states;

    private CourseCohortArchivedHandler handler;

    @BeforeEach
    void setUp() {
        handler = handlerAt(NOW);
    }

    private CourseCohortArchivedHandler handlerAt(final Instant now) {
        final Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        return new CourseCohortArchivedHandler(JsonMapper.builder().build(), new PlatformEventProperties(), states,
                clock, new EventOrganizationCheck());
    }

    @Test
    @DisplayName("HU51 (CI-54): COURSE_COHORT_ARCHIVED deja la cohorte archivada con su fecha")
    void anArchivedCohortIsProjected() {
        assertThat(handler.handle(envelope("COURSE_COHORT_ARCHIVED", "1", "\"" + COHORT + "\"",
                "\"2026-12-16T00:00:00Z\""))).isTrue();

        final ArgumentCaptor<CourseCohortStateEntity> saved = ArgumentCaptor.forClass(CourseCohortStateEntity.class);
        verify(states).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getCourseCohortId()).isEqualTo(COHORT);
        assertThat(saved.getValue().getArchivedAt()).isEqualTo(Instant.parse("2026-12-16T00:00:00Z"));
        assertThat(saved.getValue().getReceivedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("HU51: el mismo archivado dos veces es idempotente")
    void aRepeatedArchiveChangesNothing() {
        when(states.existsByCourseCohortIdAndOrganizationIdAndDeletedAtIsNull(COHORT, TestOrganizations.PRIMARY))
                .thenReturn(true);

        assertThat(handler.handle(envelope("COURSE_COHORT_ARCHIVED", "1", "\"" + COHORT + "\"",
                "\"2026-12-16T00:00:00Z\""))).isFalse();
        verify(states, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU51: dos consumidores con el mismo archivado: el segundo choca con la clave y no falla")
    void aConcurrentDuplicateIsIgnored() {
        when(states.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicada"));

        assertThat(handler.handle(envelope("COURSE_COHORT_ARCHIVED", "1", "\"" + COHORT + "\"",
                "\"2026-12-16T00:00:00Z\""))).isFalse();
    }

    @ParameterizedTest(name = "HU51: {0} del dominio Cursos no es para nosotros")
    @ValueSource(strings = {"COURSE_COHORT_ACTIVATED", "STUDENT_ENROLLED", "PROFESSOR_ASSIGNED", ""})
    void otherCourseEventsAreIgnored(final String type) {
        assertThat(handler.handle(envelope(type, "1", "\"" + COHORT + "\"", "\"2026-12-16T00:00:00Z\""))).isFalse();
        verify(states, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU51 (contratos-kafka v10): un sobre con event_version distinto de 1 se descarta")
    void anotherVersionIsDiscarded() {
        assertThat(handler.handle(envelope("COURSE_COHORT_ARCHIVED", "2", "\"" + COHORT + "\"",
                "\"2026-12-16T00:00:00Z\""))).isFalse();
        verify(states, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU51: sin cohorte valida o sin fecha, el archivado va a la DLT sin reintentos")
    void anInvalidPayloadGoesToTheDeadLetterTopic() {
        assertThatThrownBy(() -> handler.handle(envelope("COURSE_COHORT_ARCHIVED", "1", "\"no-es-uuid\"",
                "\"2026-12-16T00:00:00Z\""))).isInstanceOf(InvalidEventException.class);
        assertThatThrownBy(() -> handler.handle(envelope("COURSE_COHORT_ARCHIVED", "1", "\"" + COHORT + "\"", "null")))
                .isInstanceOf(InvalidEventException.class);
        assertThatThrownBy(() -> handler.handle(envelope("COURSE_COHORT_ARCHIVED", "1", "\"" + COHORT + "\"",
                "\"ayer\""))).isInstanceOf(InvalidEventException.class);
        verify(states, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU51: un texto que no es JSON, o vacio, no se puede atribuir y se descarta")
    void aMessageThatIsNotJsonIsDiscarded() {
        assertThat(handler.handle("no es json")).isFalse();
        assertThat(handler.handle(null)).isFalse();
        verify(states, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU51: solo Cursos archiva: otro producer, o ninguno, se descarta")
    void anotherProducerIsDiscarded() {
        final String valid = envelope("COURSE_COHORT_ARCHIVED", "1", "\"" + COHORT + "\"", "\"2026-12-16T00:00:00Z\"");

        assertThat(handler.handle(valid.replace("tema-02-cursos-matricula", "tema-03-challenges-service"))).isFalse();
        assertThat(handler.handle(valid.replace("\"producer\": \"tema-02-cursos-matricula\",", ""))).isFalse();
        verify(states, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU51: un sobre sin event_id UUID va a la DLT sin reintentos")
    void anEnvelopeWithoutIdentityGoesToTheDeadLetterTopic() {
        final String valid = envelope("COURSE_COHORT_ARCHIVED", "1", "\"" + COHORT + "\"", "\"2026-12-16T00:00:00Z\"");

        assertThatThrownBy(() -> handler.handle(valid.replaceFirst("\"event_id\": \"[^\"]+\"", "\"event_id\": \"x\"")))
                .isInstanceOf(InvalidEventException.class);
        verify(states, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU51 (snake_case): un payload con claves en camelCase no se lee")
    void camelCaseKeysAreNotRead() {
        assertThat(handler.handle("""
                {"event_id": "%s", "event_type": "COURSE_COHORT_ARCHIVED", "event_version": 1,
                 "payload": {"courseCohortId": "%s", "archivedAt": "2026-12-16T00:00:00Z"}}
                """.formatted(UUID.randomUUID(), COHORT))).isFalse();
    }

    @Test
    @DisplayName("HU112 CA7: un archivado de la organizacion A sobre una cohorte que usan filas de B se descarta")
    void anArchiveOfAnotherOrganizationIsDropped() {
        when(states.findContentOrganizations(COHORT)).thenReturn(List.of(TestOrganizations.OTHER));

        assertThat(handler.handle(withOrganization(TestOrganizations.PRIMARY))).isFalse();
        verify(states, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU112 CA7: el archivado de la organizacion de las filas se guarda con esa organizacion")
    void anArchiveOfTheRowsOrganizationIsProjectedWithIt() {
        when(states.findItemOrganizations(COHORT)).thenReturn(List.of(TestOrganizations.OTHER));

        assertThat(handler.handle(withOrganization(TestOrganizations.OTHER))).isTrue();
        final ArgumentCaptor<CourseCohortStateEntity> saved = ArgumentCaptor.forClass(CourseCohortStateEntity.class);
        verify(states).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getOrganizationId()).isEqualTo(TestOrganizations.OTHER);
    }

    @Test
    @DisplayName("HU112: un archivado ya proyectado para la organizacion primaria no impide el archivado real de la organizacion de las filas")
    void anArchiveOfAnotherOrganizationDoesNotHideTheRealOne() {
        // The primary test projection must not be read for an archive of the second organization.
        lenient().when(states.existsByCourseCohortIdAndOrganizationIdAndDeletedAtIsNull(COHORT, TestOrganizations.PRIMARY))
                .thenReturn(true);
        when(states.findContentOrganizations(COHORT)).thenReturn(List.of(TestOrganizations.OTHER));

        assertThat(handler.handle(withOrganization(TestOrganizations.OTHER))).isTrue();
        final ArgumentCaptor<CourseCohortStateEntity> saved = ArgumentCaptor.forClass(CourseCohortStateEntity.class);
        verify(states).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getOrganizationId()).isEqualTo(TestOrganizations.OTHER);
    }

    @Test
    @DisplayName("HU112 CA7: a Kafka header that disagrees with the envelope is rejected")
    void aHeaderThatDisagreesIsRejected() {
        assertThatThrownBy(() -> handler.handle(withOrganization(TestOrganizations.OTHER),
                TestOrganizations.PRIMARY_HEADER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Event organization_id differs between envelope and header");
        verify(states, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU112: una cohorte que todavia nadie usa toma la organizacion que afirma el evento")
    void anUnusedCohortTakesTheAssertedOrganization() {
        assertThat(handler.handle(withOrganization(TestOrganizations.OTHER))).isTrue();
        final ArgumentCaptor<CourseCohortStateEntity> saved = ArgumentCaptor.forClass(CourseCohortStateEntity.class);
        verify(states).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getOrganizationId()).isEqualTo(TestOrganizations.OTHER);
    }

    @Test
    @DisplayName("HU112 CA7: an archive event without organization is rejected for retry")
    void anArchiveWithoutOrganizationIsRejectedForRetry() {
        final String missingOrganization = withoutOrganization(envelope("COURSE_COHORT_ARCHIVED", "1",
                "\"" + COHORT + "\"", "\"2026-12-16T00:00:00Z\""));

        assertThatThrownBy(() -> handler.handle(missingOrganization))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Event organization_id is required");
        verify(states, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("HU112: una cohorte usada por dos organizaciones no se puede atribuir y el archivado se descarta")
    void aCohortOfTwoOrganizationsIsDropped() {
        when(states.findContentOrganizations(COHORT)).thenReturn(List.of(TestOrganizations.PRIMARY));
        when(states.findItemOrganizations(COHORT)).thenReturn(List.of(TestOrganizations.OTHER));

        assertThat(handler.handle(withOrganization(TestOrganizations.PRIMARY))).isFalse();
        verify(states, never()).saveAndFlush(any());
    }

    private static String withOrganization(final UUID organization) {
        return envelope("COURSE_COHORT_ARCHIVED", "1", "\"" + COHORT + "\"", "\"2026-12-16T00:00:00Z\"")
                .replace("\"organization_id\": \"" + TestOrganizations.PRIMARY + "\",",
                        "\"organization_id\": \"" + organization + "\",");
    }

    private static String withoutOrganization(final String event) {
        return event.replace("\"organization_id\": \"" + TestOrganizations.PRIMARY + "\",", "");
    }

    private static String envelope(final String type, final String version, final String cohort,
                                   final String archivedAt) {
        return ENVELOPE.formatted(UUID.randomUUID(), type, version, cohort, archivedAt)
                .replaceFirst("[{]", "{\"organization_id\": \"" + TestOrganizations.PRIMARY + "\", ");
    }
}
