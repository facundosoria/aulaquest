package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalAttemptFinalizationClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalCorrectionClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalCorrectionResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.GatewayTheoreticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalCorrectionResponse;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.attempts.integration.CorrectionFact;
import ar.edu.utn.frc.tup.p4.attempts.model.CriterionScore;
import ar.edu.utn.frc.tup.p4.attempts.integration.GatewayPracticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.attempts.integration.GatewayTheoreticalAttemptFactReader;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;

/** Verifies the type-specific Gateway-to-use-case translations. */
class GatewayAttemptFactReadersTest {
    private static final UUID ATTEMPT_ID = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final UUID ORGANIZATION_ID = TestOrganizations.TEST_ORGANIZATION;
    private static final Instant SUBMITTED_AT = Instant.parse("2026-09-27T12:00:00Z");
    private static final BigDecimal QUALITY = new BigDecimal("82.50");
    private static final String PLAN = "{\"items\":["
            + "{\"item_id\":\"tests\",\"weight\":70,\"score\":90},"
            + "{\"item_id\":\"ai\",\"weight\":30,\"score\":65}]}";

    @Test
    void practicalReaderPreservesRequiredAndOptionalSubmissionProtocols() {
        GatewayPracticalAttemptFinalizationClient finalization = mock(GatewayPracticalAttemptFinalizationClient.class);
        GatewayPracticalCorrectionClient corrections = mock(GatewayPracticalCorrectionClient.class);
        when(finalization.submittedAt(ATTEMPT_ID, ORGANIZATION_ID)).thenReturn(SUBMITTED_AT);
        when(finalization.findSubmission(ATTEMPT_ID, ORGANIZATION_ID)).thenReturn(Optional.of(SUBMITTED_AT));
        when(corrections.find(ATTEMPT_ID, ORGANIZATION_ID)).thenReturn(Optional.of(
                new PracticalCorrectionResponse(ATTEMPT_ID, "COMPLETED", QUALITY)));
        GatewayPracticalAttemptFactReader reader = new GatewayPracticalAttemptFactReader(
                finalization, corrections, attempts());

        assertThat(reader.submittedAt(ATTEMPT_ID)).isEqualTo(SUBMITTED_AT);
        assertThat(reader.findSubmission(ATTEMPT_ID)).contains(SUBMITTED_AT);
        assertThat(reader.findCorrection(ATTEMPT_ID)).contains(new CorrectionFact("COMPLETED", QUALITY));
    }

    @Test
    void practicalReaderAsksTema05WhetherTheAttemptIsMissingInItsOrganization() {
        GatewayPracticalAttemptFinalizationClient finalization = mock(GatewayPracticalAttemptFinalizationClient.class);
        when(finalization.isAttemptMissing(ATTEMPT_ID, ORGANIZATION_ID)).thenReturn(true);
        GatewayPracticalAttemptFactReader reader = new GatewayPracticalAttemptFactReader(
                finalization, mock(GatewayPracticalCorrectionClient.class), attempts());

        assertThat(reader.isAttemptMissing(ATTEMPT_ID)).isTrue();
    }

    @Test
    void practicalReaderKeepsTheRecoveredCorrectionReference() {
        GatewayPracticalAttemptFinalizationClient finalization = mock(GatewayPracticalAttemptFinalizationClient.class);
        GatewayPracticalCorrectionClient corrections = mock(GatewayPracticalCorrectionClient.class);
        when(corrections.find(ATTEMPT_ID, ORGANIZATION_ID)).thenReturn(Optional.of(
                new PracticalCorrectionResponse(ATTEMPT_ID, "COMPLETED", QUALITY, "corr-7")));
        GatewayPracticalAttemptFactReader reader = new GatewayPracticalAttemptFactReader(
                finalization, corrections, attempts());

        assertThat(reader.findCorrection(ATTEMPT_ID)).contains(new CorrectionFact("COMPLETED", QUALITY, "corr-7"));
    }

    @Test
    void practicalReaderLeavesTheReferenceEmptyWhenTema05OmitsIt() {
        GatewayPracticalAttemptFinalizationClient finalization = mock(GatewayPracticalAttemptFinalizationClient.class);
        GatewayPracticalCorrectionClient corrections = mock(GatewayPracticalCorrectionClient.class);
        when(corrections.find(ATTEMPT_ID, ORGANIZATION_ID)).thenReturn(Optional.of(
                new PracticalCorrectionResponse(ATTEMPT_ID, "COMPLETED", QUALITY)));
        GatewayPracticalAttemptFactReader reader = new GatewayPracticalAttemptFactReader(
                finalization, corrections, attempts());

        assertThat(reader.findCorrection(ATTEMPT_ID)).hasValueSatisfying(fact ->
                assertThat(fact.correctionId()).isNull());
    }

    @Test
    void practicalReaderRecoversTheWholeGlobalPlanAndOriginalIdentity() {
        var fact = readPlan(PLAN, "COMPLETED", new BigDecimal("99"), false).orElseThrow();
        assertThat(fact.quality()).isEqualByComparingTo(QUALITY);
        assertThat(fact.correctionId()).isEqualTo("corr-plan");
        assertThat(fact.gradeRevision()).isEqualTo(1);
        assertThat(fact.requiredMinimumsMet()).isFalse();
        assertThat(fact.criteria()).containsExactly(
                new CriterionScore("tests", null, new BigDecimal("70"), new BigDecimal("90")),
                new CriterionScore("ai", null, new BigDecimal("30"), new BigDecimal("65")));
    }

    @Test
    void practicalReaderRecoversRoundedEffectiveWeightsWithoutLosingThePlanGrade() {
        String plan = """
                {"items":[
                  {"item_id":"a","weight":20,"effective_weight":33.333333333333,"score":100},
                  {"item_id":"b","weight":20,"effective_weight":33.333333333333,"score":60},
                  {"item_id":"c","weight":20,"effective_weight":33.333333333333,"score":95},
                  {"item_id":"d","weight":40,"effective_weight":0,"not_applicable":true,"score":null}
                ]}
                """;

        var fact = readPlan(plan, "COMPLETED", new BigDecimal("85.00"), true).orElseThrow();

        assertThat(fact.quality()).isEqualByComparingTo("85.00");
        assertThat(fact.criteria().getLast().notApplicable()).isTrue();
        assertThat(fact.criteria().getLast().score()).isZero();
    }

    @Test
    void practicalReaderRoundsTheOriginalWeightedAverageOnlyOnce() {
        String plan = """
                {"items":[
                  {"item_id":"a","weight":5,"effective_weight":83.333333333333,"score":99.99},
                  {"item_id":"b","weight":1,"effective_weight":16.666666666667,"score":0},
                  {"item_id":"c","weight":94,"effective_weight":0,"not_applicable":true,"score":null}
                ]}
                """;

        var fact = readPlan(plan, "COMPLETED", new BigDecimal("83.33"), true).orElseThrow();

        assertThat(fact.quality()).isEqualByComparingTo("83.33");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "true", "[]", "{}", "{\"items\":null}", "{\"items\":[]}", "{\"items\":[true]}",
        "{\"items\":[{\"weight\":100,\"score\":90}]}",
        "{\"items\":[{\"item_id\":\" \",\"weight\":100,\"score\":90}]}",
        "{\"items\":[{\"item_id\":42,\"weight\":100,\"score\":90}]}",
        "{\"items\":[{\"item_id\":\"a\",\"weight\":\"100\",\"score\":90}]}",
        "{\"items\":[{\"item_id\":\"a\",\"weight\":100,\"score\":true}]}",
        "{\"items\":[{\"item_id\":\"a\",\"weight\":100,\"score\":null}]}",
        "{\"items\":[{\"item_id\":\"a\",\"weight\":100,\"score\":101}]}",
        "{\"items\":[{\"item_id\":\"a\",\"weight\":0,\"score\":90}]}",
        "{\"items\":[{\"item_id\":\"a\",\"weight\":90,\"score\":90}]}",
        "{\"items\":[{\"item_id\":\"a\",\"weight\":100,\"effective_weight\":0,\"not_applicable\":true,\"score\":null}]}",
        "{\"items\":[{\"item_id\":\"a\",\"weight\":20,\"not_applicable\":true,\"score\":null},"
                + "{\"item_id\":\"b\",\"weight\":80,\"score\":90}]}",
        "{\"items\":[{\"item_id\":\"a\",\"weight\":20,\"effective_weight\":0,\"not_applicable\":true,\"score\":null},"
                + "{\"item_id\":\"b\",\"weight\":70,\"effective_weight\":100,\"score\":90}]}",
        "{\"items\":[{\"item_id\":\"a\",\"weight\":50,\"score\":90},"
                + "{\"item_id\":\"a\",\"weight\":50,\"score\":80}]}"
    })
    void practicalReaderRejectsMalformedAndIncompleteGlobalPlans(String plan) {
        assertThatThrownBy(() -> readPlan(plan, "COMPLETED", QUALITY, true))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"-1", "101", "82.501"})
    void practicalPlanDoesNotHideAnInvalidReportedQuality(String quality) {
        assertThatThrownBy(() -> readPlan(PLAN, "COMPLETED", new BigDecimal(quality), true))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void practicalPlanDoesNotInventMissingQualityOrMinimumFacts() {
        assertThat(readPlan(PLAN, "COMPLETED", null, true).orElseThrow().quality()).isNull();
        assertThatThrownBy(() -> readPlan(PLAN, "COMPLETED", QUALITY, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void practicalReaderIgnoresUnfinishedPlansAndKeepsLegacyNullPlans() {
        assertThat(readPlan("{}", "PARTIAL_PENDING", null, null))
                .contains(new CorrectionFact("PARTIAL_PENDING", null, "corr-plan"));
        assertThat(readPlan("null", "COMPLETED", QUALITY, null))
                .contains(new CorrectionFact("COMPLETED", QUALITY, "corr-plan"));
    }

    private Optional<CorrectionFact> readPlan(String plan, String status, BigDecimal quality, Boolean minimums) {
        ObjectMapper mapper = new ObjectMapper().rebuild()
                .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
        GatewayPracticalCorrectionClient corrections = mock(GatewayPracticalCorrectionClient.class);
        var response = new PracticalCorrectionResponse(ATTEMPT_ID, status, quality, "corr-plan",
                minimums == null ? null : mapper.valueToTree(minimums), mapper.readTree(plan));
        when(corrections.find(ATTEMPT_ID, ORGANIZATION_ID)).thenReturn(Optional.of(response));
        return new GatewayPracticalAttemptFactReader(
                mock(GatewayPracticalAttemptFinalizationClient.class), corrections, attempts())
                .findCorrection(ATTEMPT_ID);
    }

    private static AttemptRepository attempts() {
        AttemptRepository repository = mock(AttemptRepository.class);
        when(repository.findById(ATTEMPT_ID)).thenReturn(Optional.of(AttemptEntity.builder()
                .id(ATTEMPT_ID).organizationId(ORGANIZATION_ID).build()));
        return repository;
    }

    @Test
    void theoreticalReaderTranslatesItsTransportRecord() {
        GatewayTheoreticalChallengeClient client = mock(GatewayTheoreticalChallengeClient.class);
        AttemptRepository attempts = mock(AttemptRepository.class);
        UUID organizationId = UUID.randomUUID();
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(AttemptEntity.builder()
                .id(ATTEMPT_ID).organizationId(organizationId).build()));
        when(client.findSubmission(ATTEMPT_ID, organizationId)).thenReturn(Optional.of(SUBMITTED_AT));
        when(client.findCorrection(ATTEMPT_ID, organizationId)).thenReturn(Optional.of(
                new TheoreticalCorrectionResponse(ATTEMPT_ID, "COMPLETED", QUALITY)));
        GatewayTheoreticalAttemptFactReader reader = new GatewayTheoreticalAttemptFactReader(client, attempts);

        assertThat(reader.findSubmission(ATTEMPT_ID)).contains(SUBMITTED_AT);
        assertThat(reader.findCorrection(ATTEMPT_ID)).contains(new CorrectionFact("COMPLETED", QUALITY));
    }

    @Test
    void theoreticalReaderAsksTema04WhetherTheAttemptIsMissingInItsOrganization() {
        GatewayTheoreticalChallengeClient client = mock(GatewayTheoreticalChallengeClient.class);
        AttemptRepository attempts = mock(AttemptRepository.class);
        UUID organizationId = UUID.randomUUID();
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(AttemptEntity.builder()
                .id(ATTEMPT_ID).organizationId(organizationId).build()));
        when(client.isAttemptMissing(ATTEMPT_ID, organizationId)).thenReturn(true);
        GatewayTheoreticalAttemptFactReader reader = new GatewayTheoreticalAttemptFactReader(client, attempts);

        assertThat(reader.isAttemptMissing(ATTEMPT_ID)).isTrue();
    }

    @Test
    void theoreticalReaderReportsAHeldAttemptAsNotMissing() {
        GatewayTheoreticalChallengeClient client = mock(GatewayTheoreticalChallengeClient.class);
        when(client.isAttemptMissing(ATTEMPT_ID, ORGANIZATION_ID)).thenReturn(false);
        GatewayTheoreticalAttemptFactReader reader = new GatewayTheoreticalAttemptFactReader(client, attempts());

        assertThat(reader.isAttemptMissing(ATTEMPT_ID)).isFalse();
    }

    @Test
    void theoreticalReaderReadsAMissingRevisionAsTheFirstCorrection() {
        GatewayTheoreticalChallengeClient client = mock(GatewayTheoreticalChallengeClient.class);
        AttemptRepository attempts = mock(AttemptRepository.class);
        UUID organizationId = UUID.randomUUID();
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(AttemptEntity.builder()
                .id(ATTEMPT_ID).organizationId(organizationId).build()));
        when(client.findCorrection(ATTEMPT_ID, organizationId)).thenReturn(Optional.of(
                new TheoreticalCorrectionResponse(ATTEMPT_ID, "COMPLETED", QUALITY)));
        GatewayTheoreticalAttemptFactReader reader = new GatewayTheoreticalAttemptFactReader(client, attempts);

        assertThat(reader.findCorrection(ATTEMPT_ID)).hasValueSatisfying(fact -> {
            assertThat(fact.gradeRevision()).isEqualTo(1);
            assertThat(fact.rectified()).isFalse();
        });
    }

    @Test
    void theoreticalReaderKeepsTheRevisionOfARectifiedGrade() {
        GatewayTheoreticalChallengeClient client = mock(GatewayTheoreticalChallengeClient.class);
        AttemptRepository attempts = mock(AttemptRepository.class);
        UUID organizationId = UUID.randomUUID();
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(AttemptEntity.builder()
                .id(ATTEMPT_ID).organizationId(organizationId).build()));
        when(client.findCorrection(ATTEMPT_ID, organizationId)).thenReturn(Optional.of(
                new TheoreticalCorrectionResponse(ATTEMPT_ID, "COMPLETED", QUALITY, 3)));
        GatewayTheoreticalAttemptFactReader reader = new GatewayTheoreticalAttemptFactReader(client, attempts);

        assertThat(reader.findCorrection(ATTEMPT_ID)).hasValueSatisfying(fact -> {
            assertThat(fact.gradeRevision()).isEqualTo(3);
            assertThat(fact.rectified()).isTrue();
        });
    }
}
