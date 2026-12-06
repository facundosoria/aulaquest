package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.hu16.ClosureDispatchRequest;
import ar.edu.utn.frc.tup.p4.dtos.hu16.ContentBindingDto;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.DraftAttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.AttemptResultStatus;
import ar.edu.utn.frc.tup.p4.models.CorrectionMode;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.DraftAttemptRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** HU33: correccion parcial persistida, sin nota final ni evento prematuro. */
@SpringBootTest
@Transactional
class DeferredGradingIntegrationTest {

    @Autowired private EvaluationService service;
    @Autowired private ContentRepository contents;
    @Autowired private ItemRepository items;
    @Autowired private DraftAttemptRepository drafts;
    @Autowired private EvaluationRepository evaluations;
    @Autowired private EvaluationItemRepository details;
    @Autowired private OutboxEventRepository outbox;
    @Autowired private ManualGradingService manual;
    @Autowired private JsonMapper mapper;

    @Test
    void lastManualScoreFinalizesOnceAndRetriesDoNotPublishAgain() {
        final UUID attempt = seed(true);
        service.submit("student", attempt);
        final var evaluation = evaluations.findByDeliveryId(attempt).orElseThrow();
        final var pending = details.findByEvaluationId(evaluation.getId()).stream()
                .filter(item -> item.getPointsObtained() == null).findFirst().orElseThrow();

        manual.recordScore(evaluation.getId(), pending.getContentItemId(), new BigDecimal("20.00"));
        manual.recordScore(evaluation.getId(), pending.getContentItemId(), new BigDecimal("20.0"));

        assertThat(service.result("student", attempt).status()).isEqualTo(AttemptResultStatus.GRADED);
        assertThat(service.result("student", attempt).grade()).isEqualByComparingTo("95.00");
        assertThat(service.correction(attempt).quality()).isEqualByComparingTo("95.00");
        assertThat(evaluations.findByDeliveryId(attempt).orElseThrow().getStatus()).isEqualTo("FINAL");
        assertThat(outbox.findByAggregateTypeAndAggregateId("EVALUATION", evaluation.getId().toString()))
                .filteredOn(event -> event.getEventType().equals("CHALLENGE_CORRECTED")).hasSize(1);
    }

    @Test
    void anotherPendingQuestionPreventsFinalizationAndZeroIsAValidScore() {
        final UUID attempt = seed(true, 2);
        service.submit("student", attempt);
        final var evaluation = evaluations.findByDeliveryId(attempt).orElseThrow();
        final var pending = details.findByEvaluationId(evaluation.getId()).stream()
                .filter(item -> item.getPointsObtained() == null).toList();

        manual.recordScore(evaluation.getId(), pending.getFirst().getContentItemId(), BigDecimal.ZERO);
        assertThat(service.result("student", attempt).grade()).isNull();
        assertThat(evaluation.getStatus()).isEqualTo("PENDING");
        assertThat(outbox.findByAggregateTypeAndAggregateId("EVALUATION", evaluation.getId().toString()))
                .noneMatch(event -> event.getEventType().equals("CHALLENGE_CORRECTED"));

        manual.recordScore(evaluation.getId(), pending.getLast().getContentItemId(), new BigDecimal("25.00"));
        assertThat(service.result("student", attempt).grade()).isEqualByComparingTo("75.00");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"-1", "25.01", "1.001"})
    void invalidManualPointsAreRejected(final String raw) {
        final UUID attempt = seed(true);
        service.submit("student", attempt);
        final var evaluation = evaluations.findByDeliveryId(attempt).orElseThrow();
        final var pending = details.findByEvaluationId(evaluation.getId()).stream()
                .filter(item -> item.getPointsObtained() == null).findFirst().orElseThrow();
        assertThatThrownBy(() -> manual.recordScore(evaluation.getId(), pending.getContentItemId(),
                raw == null ? null : new BigDecimal(raw)))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode().value()).isEqualTo(400));
        assertThat(pending.getPointsObtained()).isNull();
    }

    @Test
    void finalizedScoresCannotBeOverwrittenOrReemitted() {
        final UUID attempt = seed(true);
        service.submit("student", attempt);
        final var evaluation = evaluations.findByDeliveryId(attempt).orElseThrow();
        final var pending = details.findByEvaluationId(evaluation.getId()).stream()
                .filter(item -> item.getPointsObtained() == null).findFirst().orElseThrow();
        manual.recordScore(evaluation.getId(), pending.getContentItemId(), BigDecimal.TEN);
        assertThatThrownBy(() -> manual.recordScore(evaluation.getId(), pending.getContentItemId(), BigDecimal.ONE))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode().value()).isEqualTo(409));
        assertThat(outbox.findByAggregateTypeAndAggregateId("EVALUATION", evaluation.getId().toString()))
                .filteredOn(event -> event.getEventType().equals("CHALLENGE_CORRECTED")).hasSize(1);
    }

    @Test
    void mixedSubmissionKeepsThreeObjectiveScoresAndOnePendingQuestion() {
        final UUID attempt = seed(true);

        final var result = service.submit("student", attempt);

        assertThat(result.status()).isEqualTo(AttemptResultStatus.UNDER_REVIEW);
        assertThat(result.grade()).isNull();
        // HU74: el alumno no recibe el detalle antes de la nota final; los puntajes quedan guardados igual.
        assertThat(result.items()).isEmpty();
        final var evaluation = evaluations.findByDeliveryId(attempt).orElseThrow();
        assertThat(details.findByEvaluationId(evaluation.getId())).hasSize(4)
                .filteredOn(item -> item.getPointsObtained() != null)
                .allSatisfy(item -> assertThat(item.getPointsObtained()).isEqualByComparingTo("25.00"))
                .hasSize(3);
        assertThat(evaluation.getStatus()).isEqualTo("PENDING");
        assertThat(details.findByEvaluationId(evaluation.getId()))
                .filteredOn(item -> item.getPointsObtained() == null)
                .extracting(EvaluationItemEntity::getStatus).containsExactly("PENDING");
        service.submit("student", attempt);
        assertThat(outbox.findByAggregateTypeAndAggregateId("EVALUATION", evaluation.getId().toString()))
                .extracting(event -> event.getEventType()).containsExactly("ATTEMPT_FINALIZED");
        assertThatThrownBy(() -> service.correction(attempt))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode().value()).isEqualTo(404));
        assertThatThrownBy(() -> service.result("another-student", attempt))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode().value()).isEqualTo(403));
    }

    @Test
    void engineDispatchAlsoLeavesTheOpenQuestionPendingWithoutACorrectionEvent() {
        final UUID attempt = seed(true);
        final var draft = drafts.findByDeliveryId(attempt).orElseThrow();
        final var response = service.dispatch(new ClosureDispatchRequest(attempt, null,
                new ContentBindingDto(draft.getContentId(), 1)));

        assertThat(response.getStatus()).isEqualTo("FINAL");
        assertThat(evaluations.findById(response.getEvaluationId()).orElseThrow().getStatus()).isEqualTo("PENDING");
        assertThat(service.dispatch(new ClosureDispatchRequest(attempt, null,
                new ContentBindingDto(draft.getContentId(), 1))).getStatus()).isEqualTo("FINAL");
        assertThat(outbox.findByAggregateTypeAndAggregateId("EVALUATION", response.getEvaluationId().toString()))
                .isEmpty();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"[]", " [ \n\t ] "})
    void emptyDeferredSubmissionScoresZeroAndPublishesOnce(final String answers) {
        final UUID attempt = seed(false);
        final var draft = drafts.findByDeliveryId(attempt).orElseThrow();
        draft.setAnswers(answers);
        assertThat(service.submit("student", attempt).status()).isEqualTo(AttemptResultStatus.NO_ANSWERS);
        service.submit("student", attempt);
        assertThat(service.expire(attempt)).isFalse();
        assertEmptyClosure(attempt);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"[]", " [ \n\t ] "})
    void emptyDeferredExpirationScoresZeroAndPublishesOnce(final String answers) {
        final UUID attempt = seed(false);
        drafts.findByDeliveryId(attempt).orElseThrow().setAnswers(answers);
        assertThat(service.expire(attempt)).isTrue();
        assertThat(service.expire(attempt)).isFalse();
        service.submit("student", attempt);
        assertEmptyClosure(attempt);
    }

    private void assertEmptyClosure(final UUID attempt) {
        final var evaluation = evaluations.findByDeliveryId(attempt).orElseThrow();
        assertThat(evaluation.getGrade()).isEqualByComparingTo("0.00");
        assertThat(evaluation.getStatus()).isEqualTo("NO_ANSWERS");
        assertThat(details.findByEvaluationId(evaluation.getId())).isEmpty();
        assertThat(drafts.findByDeliveryId(attempt).orElseThrow().isClosed()).isTrue();
        assertThat(service.correction(attempt).quality()).isEqualByComparingTo("0.00");
        assertThat(service.correction(attempt).status()).isEqualTo("COMPLETED");
        final var events = outbox.findByAggregateTypeAndAggregateId("EVALUATION", evaluation.getId().toString());
        assertThat(events).filteredOn(event -> event.getEventType().equals("ATTEMPT_FINALIZED")).hasSize(1);
        assertThat(events).filteredOn(event -> event.getEventType().equals("CHALLENGE_CORRECTED"))
                .singleElement().satisfies(event -> {
                    final var payload = mapper.readTree(event.getPayload()).path("payload");
                    assertThat(payload.path("quality").decimalValue()).isEqualByComparingTo("0.00");
                    assertThat(payload.path("status").asText()).isEqualTo("COMPLETED");
                });
    }

    private UUID seed(final boolean withAnswers) {
        return seed(withAnswers, 1);
    }

    private UUID seed(final boolean withAnswers, final int openQuestions) {
        final Instant now = Instant.now();
        final ContentEntity content = new ContentEntity(TestOrganizations.PRIMARY, UUID.randomUUID(), "teacher", now);
        content.setCorrection(CorrectionMode.DEFERRED);
        content.setTotalPoints(new BigDecimal("100.00"));
        final StringBuilder answers = new StringBuilder("[");
        for (int index = 1; index <= 4; index++) {
            final boolean open = index > 4 - openQuestions;
            final ItemEntity item = new ItemEntity(TestOrganizations.PRIMARY, "teacher", now);
            item.addVersion("Pregunta " + index, open ? ItemType.OPEN_ANSWER : ItemType.TRUE_FALSE,
                    open ? "{\"instructions\":\"Explica\"}" : "{}",
                    open ? "{}" : "{\"correct_value\":true}", now);
            final var version = items.saveAndFlush(item).getLatestVersion();
            content.addItem(version, index, new BigDecimal("25.00"));
            if (index > 1) {
                answers.append(',');
            }
            answers.append("{\"item_version_id\":").append(version.getId())
                    .append(",\"response\":{\"value\":true}}");
        }
        answers.append(']');
        contents.saveAndFlush(content);
        final UUID attempt = UUID.randomUUID();
        drafts.saveAndFlush(DraftAttemptEntity.builder().correctionDeadlineHours(72).deliveryId(attempt).contentId(content.getId())
                .studentId("student").answers(withAnswers ? answers.toString() : null)
                .closed(false).createdAt(now).updatedAt(now).build());
        return attempt;
    }
}
