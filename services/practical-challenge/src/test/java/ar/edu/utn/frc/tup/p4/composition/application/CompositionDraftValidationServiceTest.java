package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.Baseline;
import ar.edu.utn.frc.tup.p4.composition.application.CanonicalTemplateSource.CanonicalTemplate;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionDraftValidationRequest;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionDraftValidationResponse;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingSuites;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.TemplateSyncRequest.TemplateRefExpectation;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Judging an editor draft: the stateless verdict plus whether the editor is still on the current refs. */
class CompositionDraftValidationServiceTest {

    private static final String MAIN = "a".repeat(40);
    private static final String TESTS = "b".repeat(40);
    private static final CompositionLimits LIMITS = new CompositionLimits(6);

    private static CompositionDraftValidationService service(Baseline baseline) {
        return service(baseline, List.of());
    }

    private static CompositionDraftValidationService service(Baseline baseline, List<WorkspaceFile> files) {
        CompositionValidationService validation = new CompositionValidationService(
                new CompositionCapabilityService(definition -> Optional.empty(), LIMITS), LIMITS);
        validation.setScoringSuites(new GradingSuites());
        return new CompositionDraftValidationService((challengeId, professorId) ->
                new CanonicalTemplate(baseline, files), validation);
    }

    private static String fixture(String name) {
        return CompositionParserTest.fixture(name);
    }

    private static Baseline fresh() {
        return new Baseline(UUID.fromString("00000000-0000-0000-0000-000000000001"), MAIN, TESTS);
    }

    private static List<TemplateRefExpectation> refs(String main, String tests) {
        return List.of(new TemplateRefExpectation("refs/heads/main", main),
                new TemplateRefExpectation("refs/heads/tests", tests));
    }

    private static String console() {
        return CompositionParserTest.fixture("java-angular-v1-isomorphic.json");
    }

    @Test
    void aValidDraftOnTheCurrentRefsIsValidAndCurrent() {
        CompositionDraftValidationResponse response = service(fresh()).validate("c1", "p1",
                new CompositionDraftValidationRequest(refs(MAIN, TESTS), console(), null));

        assertThat(response.baselineCurrent()).isTrue();
        assertThat(response.validation().status()).isEqualTo("VALID");
        assertThat(response.baseline().mainSha()).isEqualTo(MAIN);
    }

    @Test
    void aStaleEditorIsToldSoButItsDraftIsStillJudged() {
        CompositionDraftValidationResponse response = service(fresh()).validate("c1", "p1",
                new CompositionDraftValidationRequest(refs("c".repeat(40), TESTS), console(), null));

        assertThat(response.baselineCurrent()).isFalse();
        assertThat(response.validation().status()).isEqualTo("VALID");
    }

    @Test
    void missingExpectedRefsCountAsNotCurrentInsteadOfFailing() {
        CompositionDraftValidationResponse response = service(fresh()).validate("c1", "p1",
                new CompositionDraftValidationRequest(null, console(), null));

        assertThat(response.baselineCurrent()).isFalse();
    }

    @Test
    void anInvalidDraftAnswersWithDiagnosticsAndNeverEchoesHiddenReferences() throws Exception {
        String evaluation = CompositionParserTest.fixture("two-java-backends.evaluation.json");

        CompositionDraftValidationResponse response = service(fresh()).validate("c1", "p1",
                new CompositionDraftValidationRequest(refs(MAIN, TESTS), console(), evaluation));

        assertThat(response.validation().status()).isEqualTo("INVALID");
        assertThat(new ObjectMapper().writeValueAsString(response)).doesNotContain("SecretOrdersTest")
                .doesNotContain("api-b-secret-orders").doesNotContain("tests/components");
    }

    @Test
    void aTemplateWithoutASavedRevisionHasNoBaselineAndIsNeverCurrent() {
        CompositionDraftValidationResponse response = service(null).validate("c1", "p1",
                new CompositionDraftValidationRequest(refs(MAIN, TESTS), console(), null));

        assertThat(response.baseline()).isNull();
        assertThat(response.baselineCurrent()).isFalse();
        assertThat(response.validation().status()).isEqualTo("VALID");
    }

    @Test
    void theDraftVerdictReadsTheGradingFileSoAComponentNoSuiteScoresIsWarned() {
        String evaluation = fixture("two-java-backends.evaluation.json").replace("\"api-a\", ", "");
        String withoutSuites = "schemaVersion: 1\nprofile: java21-junit\nsuites: []\n";
        CompositionDraftValidationService service = service(fresh(),
                List.of(new WorkspaceFile("tests/grading.yml", withoutSuites)));

        CompositionDraftValidationResponse response = service.validate("c1", "p1",
                new CompositionDraftValidationRequest(refs(MAIN, TESTS),
                        fixture("two-java-backends.json").replace("HTTP_SERVICE", "CONSOLE"),
                        evaluation));

        assertThat(response.validation().publishable()).isTrue();
        assertThat(response.validation().warnings()).extracting(item -> item.code() + ":" + item.componentId())
                .containsExactly("COMPONENT_NOT_SCORED:api-b");
    }
}


