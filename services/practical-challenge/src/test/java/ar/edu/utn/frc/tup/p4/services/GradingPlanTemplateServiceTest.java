package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanTemplateViews;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanTemplateEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.GradingPlanTemplateNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRubricException;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanTemplateJpaRepository;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanLimits;
import org.hibernate.StaleStateException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Ownership, naming, cap and validation rules of the grading plan template library, without a database. */
class GradingPlanTemplateServiceTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String OWNER = "professor-1";
    private static final GradingPlanDocument DOCUMENT = JSON.readValue("""
            {"schema_version":1,"language":"JAVA","passing_threshold":70,"items":[
              {"item_id":"tests","source":"DETERMINISTIC","ref_type":"DIMENSION","ref_id":"CORRECTNESS",
               "weight":100,"priority":100,"minimum":null,"configuration":{}}
            ],"instruction_sections":[]}
            """, GradingPlanDocument.class);

    private GradingPlanTemplateJpaRepository templates;
    private GradingPlanNormalizer normalizer;
    private GradingPlanTemplateService service;

    @BeforeEach
    void setUp() {
        templates = mock(GradingPlanTemplateJpaRepository.class);
        normalizer = mock(GradingPlanNormalizer.class);
        when(normalizer.normalize(any())).thenAnswer(call -> call.getArgument(0));
        when(templates.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        service = new GradingPlanTemplateService(templates, normalizer);
    }

    @Test
    void createsATrimmedTemplateFromTheNormalizedDocumentAndTheDocumentLanguage() {
        var normalized = JSON.readValue(JSON.writeValueAsString(DOCUMENT).replace("\"weight\":100", "\"weight\":100.00"),
                GradingPlanDocument.class);
        when(normalizer.normalize(DOCUMENT)).thenReturn(normalized);

        var saved = service.create(OWNER, new GradingPlanTemplateViews.WriteRequest("  Algorithms  ", DOCUMENT));

        var stored = ArgumentCaptor.forClass(GradingPlanTemplateEntity.class);
        verify(templates).saveAndFlush(stored.capture());
        assertThat(stored.getValue().getOwnerProfessorId()).isEqualTo(OWNER);
        assertThat(stored.getValue().getName()).isEqualTo("Algorithms");
        assertThat(stored.getValue().getLanguage()).isEqualTo(ProgrammingLanguage.JAVA);
        assertThat(stored.getValue().getDocumentContent()).contains("100.00");
        assertThat(saved.templateId()).isEqualTo(stored.getValue().getId());
        assertThat(saved.name()).isEqualTo("Algorithms");
        assertThat(saved.language()).isEqualTo(ProgrammingLanguage.JAVA);
        assertThat(saved.document().items().getFirst().weight()).isEqualByComparingTo("100");
        assertThat(saved.createdAt()).isEqualTo(saved.updatedAt());
    }

    @Test
    void rejectsMissingBlankAndTooLongNamesAndMissingDocumentsBeforeTouchingStorage() {
        for (var request : new GradingPlanTemplateViews.WriteRequest[]{null,
                new GradingPlanTemplateViews.WriteRequest("Name", null),
                new GradingPlanTemplateViews.WriteRequest(null, DOCUMENT),
                new GradingPlanTemplateViews.WriteRequest("   ", DOCUMENT),
                new GradingPlanTemplateViews.WriteRequest("x".repeat(101), DOCUMENT)}) {
            assertThatThrownBy(() -> service.create(OWNER, request)).isInstanceOf(InvalidEvaluationRubricException.class);
        }
        verify(templates, never()).saveAndFlush(any());
        service.create(OWNER, new GradingPlanTemplateViews.WriteRequest(" " + "x".repeat(100) + " ", DOCUMENT));
    }

    @Test
    void anInvalidDocumentIsRejectedByTheSameNormalizerAsAPlanSave() {
        var rejection = new InvalidEvaluationRubricException("The grading plan has invalid weights");
        when(normalizer.normalize(DOCUMENT)).thenThrow(rejection);

        assertThatThrownBy(() -> service.create(OWNER, new GradingPlanTemplateViews.WriteRequest("Name", DOCUMENT)))
                .isSameAs(rejection);
        verify(templates, never()).saveAndFlush(any());
    }

    @Test
    void rejectsADuplicateNameIgnoringCaseAndTheFiftyFirstTemplate() {
        when(templates.existsByOwnerProfessorIdAndNameIgnoreCase(OWNER, "Taken")).thenReturn(true);
        assertThatThrownBy(() -> service.create(OWNER, new GradingPlanTemplateViews.WriteRequest(" Taken ", DOCUMENT)))
                .isInstanceOf(InvalidEvaluationRubricException.class).hasMessageContaining("'Taken'");

        when(templates.countByOwnerProfessorId(OWNER)).thenReturn(49L);
        service.create(OWNER, new GradingPlanTemplateViews.WriteRequest("Fiftieth", DOCUMENT));
        when(templates.countByOwnerProfessorId(OWNER)).thenReturn(50L);
        assertThatThrownBy(() -> service.create(OWNER, new GradingPlanTemplateViews.WriteRequest("Fifty-first", DOCUMENT)))
                .isInstanceOf(InvalidEvaluationRubricException.class).hasMessageContaining("at most 50");
        verify(templates).saveAndFlush(any());
    }

    @Test
    void aConcurrentDuplicateInsertAnswersLikeThePreCheckAndOtherViolationsAreNotHidden() {
        when(templates.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("write failed",
                new IllegalStateException("duplicate key value violates unique constraint \"uq_grading_plan_template_name\"")));
        assertThatThrownBy(() -> service.create(OWNER, new GradingPlanTemplateViews.WriteRequest("Raced", DOCUMENT)))
                .isInstanceOf(InvalidEvaluationRubricException.class).hasMessageContaining("'Raced'")
                .hasCauseInstanceOf(DataIntegrityViolationException.class);

        var other = new DataIntegrityViolationException("write failed", new IllegalStateException("another constraint"));
        doThrow(other).when(templates).saveAndFlush(any());
        // Another integrity failure is a server fault (generic 500), never the shared "already exists" 409.
        assertThatThrownBy(() -> service.create(OWNER, new GradingPlanTemplateViews.WriteRequest("Raced", DOCUMENT)))
                .isExactlyInstanceOf(IllegalStateException.class).hasCause(other);
        var silent = new DataIntegrityViolationException("write failed", new IllegalStateException((String) null));
        doThrow(silent).when(templates).saveAndFlush(any());
        assertThatThrownBy(() -> service.create(OWNER, new GradingPlanTemplateViews.WriteRequest("Raced", DOCUMENT)))
                .isExactlyInstanceOf(IllegalStateException.class).hasCause(silent);

        var entity = new GradingPlanTemplateEntity(OWNER, "Mine", ProgrammingLanguage.JAVA, "{}");
        when(templates.findByIdAndOwnerProfessorId(entity.getId(), OWNER)).thenReturn(Optional.of(entity));
        assertThatThrownBy(() -> service.update(OWNER, entity.getId(),
                new GradingPlanTemplateViews.WriteRequest("Mine", DOCUMENT)))
                .isExactlyInstanceOf(IllegalStateException.class).hasCause(silent);
    }

    @Test
    void aConcurrentDeleteDuringUpdateOrDeleteAnswersLikeAnUnknownId() {
        var entity = new GradingPlanTemplateEntity(OWNER, "Mine", ProgrammingLanguage.JAVA, "{}");
        when(templates.findByIdAndOwnerProfessorId(entity.getId(), OWNER)).thenReturn(Optional.of(entity));
        var request = new GradingPlanTemplateViews.WriteRequest("Mine", DOCUMENT);

        doThrow(new ObjectOptimisticLockingFailureException(GradingPlanTemplateEntity.class, entity.getId()))
                .when(templates).saveAndFlush(any());
        assertThatThrownBy(() -> service.update(OWNER, entity.getId(), request))
                .isInstanceOf(GradingPlanTemplateNotFoundException.class);
        doThrow(new StaleStateException("Batch update returned unexpected row count")).when(templates).saveAndFlush(any());
        assertThatThrownBy(() -> service.update(OWNER, entity.getId(), request))
                .isInstanceOf(GradingPlanTemplateNotFoundException.class);

        doThrow(new ObjectOptimisticLockingFailureException(GradingPlanTemplateEntity.class, entity.getId()))
                .when(templates).flush();
        assertThatThrownBy(() -> service.delete(OWNER, entity.getId()))
                .isInstanceOf(GradingPlanTemplateNotFoundException.class);
    }

    @Test
    void aDocumentBeyondTheSerializedSizeLimitIsRejectedOnBothVerbsAndTheLimitItselfIsAccepted() {
        int limit = GradingPlanLimits.MAX_TEMPLATE_DOCUMENT_LENGTH;
        int base = JSON.writeValueAsString(withGuidance("")).length();
        var exact = withGuidance("x".repeat(limit - base));
        var over = withGuidance("x".repeat(limit - base + 1));
        assertThat(JSON.writeValueAsString(exact)).hasSize(limit);
        assertThat(JSON.writeValueAsString(over)).hasSize(limit + 1);

        assertThat(service.create(OWNER, new GradingPlanTemplateViews.WriteRequest("Exact", exact)).name())
                .isEqualTo("Exact");
        assertThatThrownBy(() -> service.create(OWNER, new GradingPlanTemplateViews.WriteRequest("Over", over)))
                .isInstanceOf(InvalidEvaluationRubricException.class).hasMessageContaining("too large")
                .hasMessageContaining("100000");
        verify(templates, org.mockito.Mockito.times(1)).saveAndFlush(any());

        var entity = new GradingPlanTemplateEntity(OWNER, "Mine", ProgrammingLanguage.JAVA, "{}");
        when(templates.findByIdAndOwnerProfessorId(entity.getId(), OWNER)).thenReturn(Optional.of(entity));
        assertThatThrownBy(() -> service.update(OWNER, entity.getId(), new GradingPlanTemplateViews.WriteRequest("Mine", over)))
                .isInstanceOf(InvalidEvaluationRubricException.class).hasMessageContaining("too large");
        assertThat(entity.getDocumentContent()).isEqualTo("{}");
        verify(templates, org.mockito.Mockito.times(1)).saveAndFlush(any());
        assertThat(service.update(OWNER, entity.getId(), new GradingPlanTemplateViews.WriteRequest("Mine", exact)).name())
                .isEqualTo("Mine");
    }

    @Test
    void listSkipsRowsWhoseDocumentCannotBeReadAndKeepsTheRest() {
        var good = new GradingPlanTemplateEntity(OWNER, "Good", ProgrammingLanguage.JAVA, JSON.writeValueAsString(DOCUMENT));
        var corrupt = new GradingPlanTemplateEntity(OWNER, "Corrupt", ProgrammingLanguage.JAVA, "{not json");
        var obsolete = new GradingPlanTemplateEntity(OWNER, "Obsolete", ProgrammingLanguage.JAVA, "{\"schema_version\":\"old\"}");
        when(templates.findAllByOwnerProfessorIdOrderByUpdatedAtDescCreatedAtDesc(OWNER))
                .thenReturn(List.of(corrupt, good, obsolete));

        assertThat(service.list(OWNER, null)).extracting(GradingPlanTemplateViews.Template::name).containsExactly("Good");
    }

    private static GradingPlanDocument withGuidance(String content) {
        return JSON.readValue(JSON.writeValueAsString(DOCUMENT).replace("\"instruction_sections\":[]",
                "\"instruction_sections\":[{\"section_id\":\"guidance\",\"title\":\"Guidance\",\"content\":"
                        + JSON.writeValueAsString(content) + "}]"), GradingPlanDocument.class);
    }

    @Test
    void listsOnlyTheCallersTemplatesAndParsesTheLanguageFilterIgnoringCase() {
        var entity = new GradingPlanTemplateEntity(OWNER, "Mine", ProgrammingLanguage.JAVA, JSON.writeValueAsString(DOCUMENT));
        when(templates.findAllByOwnerProfessorIdOrderByUpdatedAtDescCreatedAtDesc(OWNER)).thenReturn(List.of(entity));
        when(templates.findAllByOwnerProfessorIdAndLanguageOrderByUpdatedAtDescCreatedAtDesc(OWNER, ProgrammingLanguage.JAVA))
                .thenReturn(List.of(entity));

        assertThat(service.list(OWNER, null)).extracting(GradingPlanTemplateViews.Template::name).containsExactly("Mine");
        assertThat(service.list(OWNER, " java ")).extracting(GradingPlanTemplateViews.Template::templateId)
                .containsExactly(entity.getId());
        assertThat(service.list(OWNER, "SQL")).isEmpty();
        assertThat(service.list("professor-2", null)).isEmpty();
        for (String unknown : new String[]{"COBOL", "", " "}) {
            assertThatThrownBy(() -> service.list(OWNER, unknown)).isInstanceOf(InvalidEvaluationRubricException.class)
                    .hasMessageContaining("JAVA");
        }
    }

    @Test
    void updateRewritesNameDocumentAndTimestampOfTheCallersTemplateOnly() {
        var entity = new GradingPlanTemplateEntity(OWNER, "Old", ProgrammingLanguage.SQL, "{}");
        var created = entity.getCreatedAt();
        when(templates.findByIdAndOwnerProfessorId(entity.getId(), OWNER)).thenReturn(Optional.of(entity));

        var updated = service.update(OWNER, entity.getId(), new GradingPlanTemplateViews.WriteRequest(" New ", DOCUMENT));

        assertThat(updated.templateId()).isEqualTo(entity.getId());
        assertThat(updated.name()).isEqualTo("New");
        assertThat(updated.language()).isEqualTo(ProgrammingLanguage.JAVA);
        assertThat(updated.createdAt()).isEqualTo(created);
        assertThat(updated.updatedAt()).isAfter(created);
        verify(templates).existsByOwnerProfessorIdAndNameIgnoreCaseAndIdNot(OWNER, "New", entity.getId());
    }

    @Test
    void updateAnswersNotFoundForUnknownOrForeignIdsWithoutLookingAtTheBody() {
        UUID id = UUID.randomUUID();
        when(templates.findByIdAndOwnerProfessorId(id, "professor-2")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.update("professor-2", id, new GradingPlanTemplateViews.WriteRequest("X", DOCUMENT)))
                .isInstanceOf(GradingPlanTemplateNotFoundException.class).hasMessage("Grading plan template not found");
        verify(normalizer, never()).normalize(any());
        verify(templates, never()).saveAndFlush(any());
    }

    @Test
    void updateRejectsANameUsedByAnotherTemplateAndAConcurrentRename() {
        var entity = new GradingPlanTemplateEntity(OWNER, "Mine", ProgrammingLanguage.JAVA, "{}");
        when(templates.findByIdAndOwnerProfessorId(entity.getId(), OWNER)).thenReturn(Optional.of(entity));
        when(templates.existsByOwnerProfessorIdAndNameIgnoreCaseAndIdNot(OWNER, "Taken", entity.getId())).thenReturn(true);
        assertThatThrownBy(() -> service.update(OWNER, entity.getId(), new GradingPlanTemplateViews.WriteRequest("Taken", DOCUMENT)))
                .isInstanceOf(InvalidEvaluationRubricException.class).hasMessageContaining("'Taken'");
        verify(templates, never()).saveAndFlush(any());

        when(templates.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("write failed",
                new IllegalStateException("violates unique constraint \"uq_grading_plan_template_name\"")));
        assertThatThrownBy(() -> service.update(OWNER, entity.getId(), new GradingPlanTemplateViews.WriteRequest("Raced", DOCUMENT)))
                .isInstanceOf(InvalidEvaluationRubricException.class).hasMessageContaining("'Raced'");
    }

    @Test
    void deleteRemovesOnlyTheCallersTemplate() {
        var entity = new GradingPlanTemplateEntity(OWNER, "Mine", ProgrammingLanguage.JAVA, "{}");
        when(templates.findByIdAndOwnerProfessorId(entity.getId(), OWNER)).thenReturn(Optional.of(entity));

        service.delete(OWNER, entity.getId());
        verify(templates).delete(entity);

        assertThatThrownBy(() -> service.delete("professor-2", entity.getId()))
                .isInstanceOf(GradingPlanTemplateNotFoundException.class);
        verify(templates, never()).deleteById(any());
        verify(templates, never()).existsByOwnerProfessorIdAndNameIgnoreCase(anyString(), anyString());
    }
}
