package ar.edu.utn.frc.tup.p4.publication.domain;

import ar.edu.utn.frc.tup.p4.publication.domain.PublicationEvidence.ComponentEvidence;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationEvidence.TemplatePin;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PublicationFreezerTest {

    private static final String MAIN = "a".repeat(40);
    private static final String TESTS = "b".repeat(40);
    private static final String ZERO = "0".repeat(40);
    private static final String RAW = "1".repeat(64);
    private static final String CANONICAL = "2".repeat(64);
    private static final String EVALUATION = "3".repeat(64);
    private static final UUID VERSION = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private static PublicationRequest request(String operationId) {
        return new PublicationRequest("challenge-1", operationId, "draft-rev-1", MAIN, TESTS, VERSION, RAW,
                CANONICAL, EVALUATION);
    }

    private static ComponentEvidence component(String id, TemplatePin pin, String runtimeDigest) {
        return new ComponentEvidence(id, "spring-boot", "java-21", "BACKEND", "components/" + id, pin,
                runtimeDigest);
    }

    private static PublicationEvidence evidence(List<ComponentEvidence> components) {
        return new PublicationEvidence(MAIN, TESTS, VERSION, RAW, CANONICAL, EVALUATION, true, components);
    }

    private static List<ComponentEvidence> verified() {
        return List.of(component("api", new TemplatePin("org/base", "c".repeat(40)), "sha256:" + "d".repeat(64)),
                component("web", null, "sha256:" + "e".repeat(64)));
    }

    @Test
    void freezesVerifiedEvidenceIntoAnImmutableSnapshot() {
        FreezeOutcome outcome = PublicationFreezer.freeze(request("op-1"), evidence(verified()));

        assertThat(outcome.frozen()).isTrue();
        PublicationSnapshot snapshot = outcome.snapshot();
        assertThat(snapshot.revision()).matches("[0-9a-f]{64}");
        assertThat(snapshot.components()).extracting(FrozenComponent::id).containsExactly("api", "web");
        assertThat(snapshot.components().get(0).templateCommitSha()).isEqualTo("c".repeat(40));
        assertThat(snapshot.components().get(1).templateRepository()).isNull();
        assertThat(snapshot.mainSha()).isEqualTo(MAIN);
        assertThat(snapshot.evaluationSha256()).isEqualTo(EVALUATION);
        assertThat(outcome.diagnostics()).isEmpty();
    }

    @Test
    void theDeclaredComponentsAreFrozenWithoutChangingTheRevision() {
        PublicationEvidence declared = new PublicationEvidence(MAIN, TESTS, VERSION, RAW, CANONICAL, EVALUATION, true,
                verified(), null, List.of("api"));

        PublicationSnapshot with = PublicationFreezer.freeze(request("op-1"), declared).snapshot();
        PublicationSnapshot without = PublicationFreezer.freeze(request("op-1"), evidence(verified())).snapshot();

        assertThat(with.declaredComponents()).containsExactly("api");
        assertThat(without.declaredComponents()).isNull();
        assertThat(with.revision()).isEqualTo(without.revision());
    }

    @Test
    void theExactCompositionTextIsFrozenOnlyWhenItHashesToTheObservedRawHash() {
        String text = "{}";
        String raw = "44136fa355b3678a1146ad16f7e8649e94fb4fc21fe77e8310c060f61caaff8a";
        PublicationRequest request = new PublicationRequest("challenge-1", "op-1", "draft-rev-1", MAIN, TESTS,
                VERSION, raw, CANONICAL, EVALUATION);
        FreezeOutcome kept = PublicationFreezer.freeze(request, new PublicationEvidence(MAIN, TESTS, VERSION, raw,
                CANONICAL, EVALUATION, true, verified(), text));
        FreezeOutcome other = PublicationFreezer.freeze(request, new PublicationEvidence(MAIN, TESTS, VERSION, raw,
                CANONICAL, EVALUATION, true, verified(), "{ }"));

        assertThat(kept.snapshot().compositionJson()).isEqualTo(text);
        assertThat(kept.snapshot().revision())
                .isEqualTo(PublicationFreezer.freeze(request, new PublicationEvidence(MAIN, TESTS, VERSION, raw,
                        CANONICAL, EVALUATION, true, verified())).snapshot().revision());
        assertThat(other.frozen()).isFalse();
        assertThat(other.diagnostics()).extracting(PublicationDiagnostic::code)
                .containsExactly("COMPOSITION_TEXT_MISMATCH");
    }

    @Test
    void revisionIgnoresOperationIdAndComponentOrderButNotRefs() {
        String first = PublicationFreezer.freeze(request("op-1"), evidence(verified())).snapshot().revision();
        List<ComponentEvidence> reversed = List.of(verified().get(1), verified().get(0));
        String second = PublicationFreezer.freeze(request("op-2"), evidence(reversed)).snapshot().revision();
        assertThat(second).isEqualTo(first);

        PublicationRequest moved = new PublicationRequest("challenge-1", "op-1", "draft-rev-1", MAIN, ZERO, VERSION,
                RAW, CANONICAL, EVALUATION);
        PublicationEvidence movedEvidence = new PublicationEvidence(MAIN, ZERO, VERSION, RAW, CANONICAL, EVALUATION,
                true, verified());
        assertThat(PublicationFreezer.freeze(moved, movedEvidence).snapshot().revision()).isNotEqualTo(first);
    }

    @Test
    void refusesWhenTheRefsOrHashesMovedSinceTheRequest() {
        PublicationEvidence moved = new PublicationEvidence("f".repeat(40), TESTS, VERSION, RAW, CANONICAL,
                EVALUATION, true, verified());

        FreezeOutcome outcome = PublicationFreezer.freeze(request("op-1"), moved);

        assertThat(outcome.frozen()).isFalse();
        assertThat(outcome.snapshot()).isNull();
        assertThat(outcome.diagnostics()).extracting(PublicationDiagnostic::code).contains("BASELINE_STALE");
    }

    @Test
    void failsClosedWithoutAVerifiedRuntimeDigest() {
        List<ComponentEvidence> items = List.of(component("api", null, null), component("web", null, " "));

        FreezeOutcome outcome = PublicationFreezer.freeze(request("op-1"), evidence(items));

        assertThat(outcome.frozen()).isFalse();
        assertThat(outcome.diagnostics()).extracting(PublicationDiagnostic::code)
                .containsOnly("RUNTIME_DIGEST_UNVERIFIED");
        assertThat(outcome.diagnostics()).extracting(PublicationDiagnostic::componentId)
                .containsExactly("api", "web");
    }

    @Test
    void failsClosedWithoutAGradingSource() {
        PublicationRequest noEvaluation = new PublicationRequest("challenge-1", "op-1", "draft-rev-1", MAIN, TESTS,
                VERSION, RAW, CANONICAL, null);
        PublicationEvidence none = new PublicationEvidence(MAIN, TESTS, VERSION, RAW, CANONICAL, null, true,
                verified());

        FreezeOutcome outcome = PublicationFreezer.freeze(noEvaluation, none);

        assertThat(outcome.frozen()).isFalse();
        assertThat(outcome.diagnostics()).extracting(PublicationDiagnostic::code).contains("EVALUATION_UNVERIFIED");
    }

    @Test
    void anAbsentTemplatePinIsRecordedAsAbsentButAMalformedOneBlocks() {
        List<ComponentEvidence> bad = List.of(component("api", new TemplatePin("org/base", "main"),
                "sha256:" + "d".repeat(64)));

        FreezeOutcome outcome = PublicationFreezer.freeze(request("op-1"), evidence(bad));

        assertThat(outcome.frozen()).isFalse();
        assertThat(outcome.diagnostics()).extracting(PublicationDiagnostic::code)
                .containsExactly("TEMPLATE_PIN_UNVERIFIED");
    }

    @Test
    void neverManufacturesASnapshotForALegacyOrUnpublishableComposition() {
        FreezeOutcome legacy = PublicationFreezer.freeze(request("op-1"), evidence(List.of()));
        assertThat(legacy.frozen()).isFalse();
        assertThat(legacy.diagnostics()).extracting(PublicationDiagnostic::code)
                .contains("COMPOSITION_ABSENT_LEGACY");

        PublicationEvidence unpublishable = new PublicationEvidence(MAIN, TESTS, VERSION, RAW, CANONICAL,
                EVALUATION, false, verified());
        assertThat(PublicationFreezer.freeze(request("op-1"), unpublishable).diagnostics())
                .extracting(PublicationDiagnostic::code).contains("COMPOSITION_NOT_PUBLISHABLE");
    }

    @Test
    void rejectsMalformedRequestFields() {
        PublicationRequest bad = new PublicationRequest(" ", "", "x", "short", TESTS, null, "nothex", CANONICAL,
                EVALUATION);

        FreezeOutcome outcome = PublicationFreezer.freeze(bad, evidence(verified()));

        assertThat(outcome.frozen()).isFalse();
        assertThat(outcome.diagnostics()).extracting(PublicationDiagnostic::code).contains("REQUEST_INVALID");
    }
}
