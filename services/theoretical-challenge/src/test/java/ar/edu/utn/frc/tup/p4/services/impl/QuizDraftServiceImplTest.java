package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.configs.QuizDraftLimits;
import ar.edu.utn.frc.tup.p4.dtos.contents.QuizDraftResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.QuizDraftSummary;
import ar.edu.utn.frc.tup.p4.entities.QuizDraftEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.repositories.QuizDraftRepository;
import ar.edu.utn.frc.tup.p4.security.AgentContext;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Borrador del creador de desafios teoricos: cada profesor tiene a lo sumo uno por curso, se actualiza en cada
 * guardado y solo se da de baja al borrarlo. Los de cursos distintos no se mezclan; el tope de tamano se valida aca.
 */
class QuizDraftServiceImplTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String TEACHER = "teacher-quiz-draft-unit";
    private static final UUID COURSE = UUID.fromString("3c9d2f1e-6a4b-4c8d-9e0f-1a2b3c4d5e6f");
    private static final UUID OTHER_COURSE = UUID.fromString("7a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d");
    private static final Instant NOW = Instant.parse("2026-10-20T12:00:00Z");
    private static final Instant EARLIER = Instant.parse("2026-10-01T09:00:00Z");

    private final QuizDraftRepository drafts = mock(QuizDraftRepository.class);
    private final CourseBankGuard courseGuard = mock(CourseBankGuard.class);
    private QuizDraftServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new QuizDraftServiceImpl(drafts, MAPPER, new QuizDraftLimits(200),
                Clock.fixed(NOW, ZoneOffset.UTC), courseGuard);
        when(drafts.saveAndFlush(any(QuizDraftEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    private static JsonNode content(final String text) {
        return MAPPER.createObjectNode().put("answer", text);
    }

    private void theTeacherHas(final QuizDraftEntity draft) {
        when(drafts.findByOrganizationIdAndProfessorIdAndCourseCohortIdAndDeletedAtIsNull(TestOrganizations.PRIMARY,
                TEACHER, COURSE))
                .thenReturn(Optional.ofNullable(draft));
    }

    private static QuizDraftEntity existing() {
        return new QuizDraftEntity(TestOrganizations.PRIMARY, TEACHER, COURSE,
                MAPPER.writeValueAsString(content("viejo")), EARLIER);
    }

    @Test
    @DisplayName("Si el profesor no tiene borrador, el primer guardado lo crea con curso, autor y contenido")
    void firstSaveCreatesTheDraft() {
        theTeacherHas(null);

        final QuizDraftSummary summary = service.save(TestOrganizations.PRIMARY, TEACHER, COURSE, content("hola"));

        final ArgumentCaptor<QuizDraftEntity> saved = ArgumentCaptor.forClass(QuizDraftEntity.class);
        verify(drafts).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getOrganizationId()).isEqualTo(TestOrganizations.PRIMARY);
        assertThat(saved.getValue().getProfessorId()).isEqualTo(TEACHER);
        assertThat(saved.getValue().getCourseCohortId()).isEqualTo(COURSE);
        assertThat(saved.getValue().getContent()).isEqualTo(MAPPER.writeValueAsString(content("hola")));
        assertThat(saved.getValue().getCreatedAt()).isEqualTo(NOW);
        assertThat(summary).isEqualTo(new QuizDraftSummary(COURSE, NOW, NOW));
    }

    @Test
    @DisplayName("Si ya tiene borrador, guardar lo actualiza con lo ultimo y conserva createdAt: nunca hay dos")
    void savingAgainUpdatesTheSameDraft() {
        final QuizDraftEntity existing = existing();
        theTeacherHas(existing);

        final QuizDraftSummary summary = service.save(TestOrganizations.PRIMARY, TEACHER, COURSE,
                content("nuevo"));

        verify(drafts).saveAndFlush(existing);
        assertThat(existing.getContent()).isEqualTo(MAPPER.writeValueAsString(content("nuevo")));
        assertThat(existing.getCreatedAt()).isEqualTo(EARLIER);
        assertThat(existing.getUpdatedAt()).isEqualTo(NOW);
        assertThat(summary).isEqualTo(new QuizDraftSummary(COURSE, EARLIER, NOW));
    }

    @Test
    @DisplayName("Guardar en otro curso crea otro borrador y no toca el del primero")
    void savingInAnotherCourseDoesNotTouchTheFirstCoursesDraft() {
        final QuizDraftEntity inFirstCourse = existing();
        theTeacherHas(inFirstCourse);

        final QuizDraftSummary summary = service.save(TestOrganizations.PRIMARY, TEACHER, OTHER_COURSE, content("otro"));

        final ArgumentCaptor<QuizDraftEntity> saved = ArgumentCaptor.forClass(QuizDraftEntity.class);
        verify(drafts).saveAndFlush(saved.capture());
        assertThat(saved.getValue()).isNotSameAs(inFirstCourse);
        assertThat(saved.getValue().getCourseCohortId()).isEqualTo(OTHER_COURSE);
        assertThat(inFirstCourse.getContent()).isEqualTo(MAPPER.writeValueAsString(content("viejo")));
        assertThat(summary).isEqualTo(new QuizDraftSummary(OTHER_COURSE, NOW, NOW));
    }

    @Test
    @DisplayName("Un contenido JSON null explicito da 400 y no se guarda")
    void anExplicitNullContentIsRejectedWithoutSaving() {
        assertThatThrownBy(() -> service.save(TestOrganizations.PRIMARY, TEACHER, COURSE, MAPPER.nullNode()))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        rejected -> assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        verify(drafts, never()).saveAndFlush(any(QuizDraftEntity.class));
    }

    @Test
    @DisplayName("Un borrador que supera el tope de caracteres da 400 y no se guarda")
    void aDraftOverTheCapIsRejectedWithoutSaving() {
        assertThatThrownBy(() -> service.save(TestOrganizations.PRIMARY, TEACHER, COURSE, content("x".repeat(300))))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        rejected -> assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
        verify(drafts, never()).saveAndFlush(any(QuizDraftEntity.class));
    }

    @Test
    @DisplayName("Un borrador justo en el tope de caracteres se guarda: el tope es inclusivo")
    void aDraftExactlyAtTheCapIsSaved() {
        theTeacherHas(null);
        final int emptyLength = MAPPER.writeValueAsString(content("")).length();

        service.save(TestOrganizations.PRIMARY, TEACHER, COURSE, content("x".repeat(200 - emptyLength)));

        verify(drafts).saveAndFlush(any(QuizDraftEntity.class));
    }

    @Test
    @DisplayName("Leer devuelve curso, fechas y contenido del borrador del profesor en ese curso")
    void gettingReturnsTheDraft() {
        theTeacherHas(existing());

        final QuizDraftResponse response = service.get(TestOrganizations.PRIMARY, TEACHER, COURSE);

        assertThat(response.courseCohortId()).isEqualTo(COURSE);
        assertThat(response.createdAt()).isEqualTo(EARLIER);
        assertThat(response.content()).isEqualTo(content("viejo"));
    }

    @Test
    @DisplayName("Leer sin tener borrador en ese curso da 404")
    void gettingWithoutADraftIsNotFound() {
        theTeacherHas(null);

        assertThatThrownBy(() -> service.get(TestOrganizations.PRIMARY, TEACHER, COURSE))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        rejected -> assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    @DisplayName("Borrar es una baja logica: deletedAt queda en el instante actual")
    void deletingIsASoftDeleteAtTheCurrentInstant() {
        final QuizDraftEntity mine = existing();
        theTeacherHas(mine);

        service.delete(TestOrganizations.PRIMARY, TEACHER, COURSE);

        assertThat(mine.getDeletedAt()).isEqualTo(NOW);
        verify(drafts).saveAndFlush(mine);
    }

    @Test
    @DisplayName("Borrar sin tener borrador en ese curso da 404 y no guarda nada")
    void deletingWithoutADraftIsNotFound() {
        theTeacherHas(null);

        assertThatThrownBy(() -> service.delete(TestOrganizations.PRIMARY, TEACHER, COURSE))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        rejected -> assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        verify(drafts, never()).saveAndFlush(any(QuizDraftEntity.class));
    }

    @AfterEach
    void clearAgent() {
        AgentContext.clear();
    }

    @Test
    @DisplayName("A human request never asks the course guard: behavior is unchanged")
    void aHumanRequestSkipsTheGuard() {
        theTeacherHas(null);

        service.save(TestOrganizations.PRIMARY, TEACHER, COURSE, content("mine"));

        verifyNoInteractions(courseGuard);
    }

    @Test
    @DisplayName("An agent of another course cannot read, save or delete a draft: 403 and nothing is touched")
    void aForeignCourseIsRejectedOnEveryOperationForAnAgent() {
        AgentContext.set("claude-code");
        final TheoryException rejection = new TheoryException(TheoryErrorCode.FORBIDDEN,
                CourseBankGuard.REJECTION);
        doThrow(rejection).when(courseGuard).requireReader(TestOrganizations.PRIMARY, OTHER_COURSE, TEACHER);

        assertThatThrownBy(() -> service.get(TestOrganizations.PRIMARY, TEACHER, OTHER_COURSE))
                .isSameAs(rejection);
        assertThatThrownBy(() -> service.save(TestOrganizations.PRIMARY, TEACHER, OTHER_COURSE, content("x")))
                .isSameAs(rejection);
        assertThatThrownBy(() -> service.delete(TestOrganizations.PRIMARY, TEACHER, OTHER_COURSE))
                .isSameAs(rejection);
        verifyNoInteractions(drafts);
    }

    @Test
    @DisplayName("An agent request asks the guard with the caller organization and id")
    void anAgentAsksTheGuardWithTheCaller() {
        AgentContext.set("claude-code");
        theTeacherHas(null);

        service.save(TestOrganizations.PRIMARY, TEACHER, COURSE, content("mine"));

        verify(courseGuard).requireReader(TestOrganizations.PRIMARY, COURSE, TEACHER);
    }
}
