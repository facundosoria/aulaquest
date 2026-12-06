package ar.edu.utn.frc.tup.p4.publication.domain;

import ar.edu.utn.frc.tup.p4.publication.domain.PublicationEvidence.ComponentEvidence;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Turns a request and the evidence observed for it into a snapshot, or refuses. It is pure: it freezes only
 * what a verified source supplied and fails closed on everything else, so a diagnostic is the only way a
 * missing fact is reported.
 */
@SuppressWarnings("PMD.CommentSize")
public final class PublicationFreezer {

    /** Tag that versions the revision text, so a future layout cannot collide with this one. */
    private static final String REVISION_TAG = "practical-publication/1";

    /** Git's zero sha. */
    private static final String ZERO_SHA = "0".repeat(40);

    /** Full commit sha. */
    private static final Pattern SHA1 = Pattern.compile("[0-9a-f]{40}");

    /** SHA-256 in hex. */
    private static final Pattern HEX_SHA256 = Pattern.compile("[0-9a-f]{64}");

    /** Initial capacity of the revision text. */
    private static final int REVISION_BUFFER = 256;

    /** Longest accepted operation id. */
    private static final int OPERATION_ID_MAX = 64;

    /** Longest accepted opaque draft revision. */
    private static final int DRAFT_REVISION_MAX = 128;

    private PublicationFreezer() {
    }

    /**
     * Freezes.
     * @param request what the activation expects
     * @param evidence what was observed from verified sources
     * @return the snapshot, or the reasons it was refused
     */
    public static FreezeOutcome freeze(PublicationRequest request, PublicationEvidence evidence) {
        List<PublicationDiagnostic> problems = new ArrayList<>(requestProblems(request));
        if (!problems.isEmpty()) {
            return new FreezeOutcome(null, problems);
        }
        problems.addAll(staleProblems(request, evidence));
        problems.addAll(evidenceProblems(evidence));
        if (!problems.isEmpty()) {
            return new FreezeOutcome(null, problems);
        }
        List<FrozenComponent> components = evidence.components().stream()
                .sorted(Comparator.comparing(ComponentEvidence::id)).map(PublicationFreezer::freezeComponent)
                .toList();
        PublicationSnapshot unsigned = snapshotOf(request, components, null, null, null);
        return new FreezeOutcome(snapshotOf(request, components, revisionOf(unsigned), evidence.compositionJson(),
                evidence.declaredComponents()), List.of());
    }

    /**
     * Digest of everything a request pins, except the operation id. Two requests with the same fingerprint ask
     * for the same freeze.
     * @param request a well-formed request
     * @return the SHA-256 in hex
     */
    public static String fingerprint(PublicationRequest request) {
        return sha256(String.join("\n", REVISION_TAG, "request", text(request.challengeId()),
                text(request.draftRevision()), text(request.mainSha()), text(request.testsSha()),
                text(request.ledgerVersionId()), text(request.compositionSha256()),
                text(request.compositionCanonicalSha256()), text(request.evaluationSha256())));
    }

    private static PublicationSnapshot snapshotOf(PublicationRequest request, List<FrozenComponent> components,
            String revision, String compositionJson, List<String> declaredComponents) {
        return new PublicationSnapshot(request.challengeId(), request.draftRevision(), request.mainSha(),
                request.testsSha(), request.ledgerVersionId(), request.compositionSha256(),
                request.compositionCanonicalSha256(), request.evaluationSha256(), components, revision,
                compositionJson, declaredComponents);
    }

    /**
     * Tells whether a composition text is exactly the bytes a raw hash was computed from.
     * @param compositionJson the text, decoded as UTF-8
     * @param compositionSha256 the raw hash in hex
     * @return true only for a present text whose UTF-8 SHA-256 is the hash
     */
    public static boolean matchesRawHash(String compositionJson, String compositionSha256) {
        return compositionJson != null
                && sha256(compositionJson).equals(compositionSha256);
    }

    private static List<PublicationDiagnostic> requestProblems(PublicationRequest request) {
        List<PublicationDiagnostic> found = new ArrayList<>();
        check(found, request.challengeId() != null && !request.challengeId().isBlank(), "challenge_id");
        check(found, request.operationId() != null && !request.operationId().isBlank()
                && request.operationId().length() <= OPERATION_ID_MAX, "operation_id");
        check(found, request.draftRevision() != null && !request.draftRevision().isBlank()
                && request.draftRevision().length() <= DRAFT_REVISION_MAX, "draft_revision");
        check(found, matches(SHA1, request.mainSha()) && !ZERO_SHA.equals(request.mainSha()), "main_sha");
        check(found, matches(SHA1, request.testsSha()), "tests_sha");
        check(found, request.ledgerVersionId() != null, "ledger_version_id");
        check(found, matches(HEX_SHA256, request.compositionSha256()), "composition_sha256");
        check(found, matches(HEX_SHA256, request.compositionCanonicalSha256()), "composition_canonical_sha256");
        return found;
    }

    private static List<PublicationDiagnostic> staleProblems(PublicationRequest request,
            PublicationEvidence evidence) {
        boolean current = Objects.equals(request.mainSha(), evidence.mainSha())
                && Objects.equals(request.testsSha(), evidence.testsSha())
                && Objects.equals(request.ledgerVersionId(), evidence.ledgerVersionId())
                && Objects.equals(request.compositionSha256(), evidence.compositionSha256())
                && Objects.equals(request.compositionCanonicalSha256(), evidence.compositionCanonicalSha256())
                && Objects.equals(request.evaluationSha256(), evidence.evaluationSha256());
        return current ? List.of() : List.of(new PublicationDiagnostic("BASELINE_STALE", null,
                "The refs or composition hashes moved since the expected revision was observed."));
    }

    private static List<PublicationDiagnostic> evidenceProblems(PublicationEvidence evidence) {
        List<PublicationDiagnostic> found = new ArrayList<>();
        if (evidence.components().isEmpty()) {
            found.add(new PublicationDiagnostic("COMPOSITION_ABSENT_LEGACY", null,
                    "There is no composition to freeze; a legacy challenge is never given a manufactured snapshot."));
            return found;
        }
        if (evidence.compositionJson() != null
                && !matchesRawHash(evidence.compositionJson(), evidence.compositionSha256())) {
            found.add(new PublicationDiagnostic("COMPOSITION_TEXT_MISMATCH", null,
                    "The composition text does not hash to the observed composition_sha256."));
        }
        if (!evidence.publishable()) {
            found.add(new PublicationDiagnostic("COMPOSITION_NOT_PUBLISHABLE", null,
                    "The composition does not validate as publishable."));
        }
        if (!matches(HEX_SHA256, evidence.evaluationSha256())) {
            found.add(new PublicationDiagnostic("EVALUATION_UNVERIFIED", null,
                    "No verified grading source (private evaluation) exists at the tests ref."));
        }
        for (ComponentEvidence component : evidence.components()) {
            if (component.runtimeDigest() == null || component.runtimeDigest().isBlank()) {
                found.add(new PublicationDiagnostic("RUNTIME_DIGEST_UNVERIFIED", component.id(),
                        "No verified digest exists for the runtime of this component."));
            }
            if (component.template() != null && !validPin(component)) {
                found.add(new PublicationDiagnostic("TEMPLATE_PIN_UNVERIFIED", component.id(),
                        "The template pin is not a repository at a full commit sha."));
            }
        }
        return found;
    }

    private static boolean validPin(ComponentEvidence component) {
        return component.template().repository() != null && !component.template().repository().isBlank()
                && matches(SHA1, component.template().commitSha());
    }

    private static FrozenComponent freezeComponent(ComponentEvidence component) {
        boolean pinned = component.template() != null;
        return new FrozenComponent(component.id(), component.technologyId(), component.runtimeRef(),
                component.runtimeDigest(), component.function(), component.root(),
                pinned ? component.template().repository() : null,
                pinned ? component.template().commitSha() : null);
    }

    private static String revisionOf(PublicationSnapshot snapshot) {
        StringBuilder text = new StringBuilder(REVISION_BUFFER).append(REVISION_TAG).append("\nsnapshot");
        for (Object field : List.of(text(snapshot.challengeId()), text(snapshot.draftRevision()),
                text(snapshot.mainSha()), text(snapshot.testsSha()), text(snapshot.ledgerVersionId()),
                text(snapshot.compositionSha256()), text(snapshot.compositionCanonicalSha256()),
                text(snapshot.evaluationSha256()))) {
            text.append('\n').append(field);
        }
        for (FrozenComponent component : snapshot.components()) {
            text.append("\ncomponent");
            for (String field : List.of(text(component.id()), text(component.technologyId()),
                    text(component.runtimeRef()), text(component.runtimeDigest()), text(component.function()),
                    text(component.root()), text(component.templateRepository()),
                    text(component.templateCommitSha()))) {
                text.append('\n').append(field);
            }
        }
        return sha256(text.toString());
    }

    private static void check(List<PublicationDiagnostic> found, boolean valid, String field) {
        if (!valid) {
            found.add(new PublicationDiagnostic("REQUEST_INVALID", null, "Invalid or missing " + field + "."));
        }
    }

    private static boolean matches(Pattern pattern, String value) {
        return value != null && pattern.matcher(value).matches();
    }

    private static String text(Object value) {
        return value == null ? "-" : value.toString();
    }

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is not available", unavailable);
        }
    }
}
