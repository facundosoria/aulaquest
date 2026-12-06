package ar.edu.utn.frc.tup.p4.bugfix.application;

import ar.edu.utn.frc.tup.p4.bugfix.domain.DraftSnapshot;
import ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixPreviewEntity;
import ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixPreviewRepository;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateVersionState;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/** Requires a valid preview for the exact authored template. */
@Component
@RequiredArgsConstructor
public class BugFixPreviewSaveGuard {

    /** Authoritative preview results, never supplied by the client. */
    private final BugFixPreviewRepository previews;

    /** Creates fresh executions from the save request. */
    private final BugFixPreviewService executions;

    /** Confirms content was committed after its validation. */
    private final TemplateWriteCoordinator versions;

    /**
     * Starts or follows the save execution for the exact request snapshot.
     * @param challenge owned challenge
     * @param callerId authenticated teacher
     * @param request exact save request
     */
    public void validateForSave(PracticalChallengeEntity challenge, String callerId, SaveRequest request) {
        String digest = requestDigest(request.files(), request.commitMessage(), request.deletedPaths(),
                request.expectedRefs());
        BugFixPreviewEntity preview = previews.findByChallengeIdAndSaveOperationId(
                challenge.getId(), request.operationId()).orElse(null);
        if (preview == null) {
            BugFixPreviewView started = executions.request(challenge.getId(), callerId, request.files(),
                    ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource.DRAFT, request.operationId(), digest);
            throw new BugFixSavePendingException(request.operationId(), started.getPreviewId());
        }
        if (!Objects.equals(preview.getSaveRequestDigest(), digest)) {
            throw refusal(PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_STALE);
        }
        check(preview, request.files(), request.operationId());
    }

    /**
     * Exact save request bound to one operation.
     * @param files complete resulting editor tree
     * @param commitMessage exact professor message
     * @param deletedPaths exact deletion list
     * @param expectedRefs observed refs
     * @param operationId save identifier
     */
    public record SaveRequest(
            List<WorkspaceFile> files,
            String commitMessage,
            List<String> deletedPaths,
            Map<String, String> expectedRefs,
            String operationId) {
    }

    /**
     * Digests the exact save request bound to an operation.
     * @param files complete resulting editor tree
     * @param commitMessage exact professor message
     * @param deletedPaths exact deletion list
     * @param expectedRefs observed refs
     * @return lower-case SHA-256 of the request
     */
    static String requestDigest(List<WorkspaceFile> files, String commitMessage, List<String> deletedPaths,
            Map<String, String> expectedRefs) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            update(digest, "files");
            update(digest, DraftSnapshot.digestOf(files));
            update(digest, "message");
            update(digest, commitMessage);
            update(digest, "deletions");
            List<String> deletions = deletedPaths == null ? List.of() : deletedPaths.stream()
                    .filter(Objects::nonNull).map(path -> path.replace('\\', '/')).sorted().toList();
            for (String deletion : deletions) {
                update(digest, deletion);
            }
            update(digest, "refs");
            Map<String, String> refs = new TreeMap<>(expectedRefs == null ? Map.<String, String>of() : expectedRefs);
            refs.forEach((ref, sha) -> {
                update(digest, ref);
                update(digest, sha);
            });
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is not available", unavailable);
        }
    }

    private static void update(MessageDigest digest, String value) {
        String safe = value == null ? "" : value;
        digest.update(safe.getBytes(StandardCharsets.UTF_8));
        digest.update((byte) 0);
    }

    /**
     * Rejects unvalidated content before any Git write.
     * @param challenge owned challenge
     * @param files complete resulting editor tree
     * @param operationId save identifier
     */
    public void requireReady(PracticalChallengeEntity challenge, List<WorkspaceFile> files, String operationId) {
        if (!BugFixGrading.isBugFixing(challenge)) {
            return;
        }
        BugFixPreviewEntity preview = previews.findByChallengeIdAndSaveOperationId(challenge.getId(), operationId)
                .orElseThrow(() -> refusal(PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_REQUIRED));
        check(preview, files, operationId);
    }

    private static void check(BugFixPreviewEntity preview, List<WorkspaceFile> files, String operationId) {
        if (!DraftSnapshot.digestOf(files).equals(preview.getSnapshotDigest())) {
            throw refusal(PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_STALE);
        }
        if (preview.isPending()) {
            throw new BugFixSavePendingException(operationId, preview.getId().toString());
        }
        verdict(preview).ifPresent(code -> {
            throw refusal(code);
        });
    }

    /**
     * Checks the whole template, including both test groups.
     * @param challenge challenge being checked
     * @param files complete resulting editor tree
     * @return rejection code, empty for valid content or another challenge type
     */
    public Optional<PracticalErrorCode> problem(PracticalChallengeEntity challenge, List<WorkspaceFile> files) {
        if (!BugFixGrading.isBugFixing(challenge)) {
            return Optional.empty();
        }
        BugFixPreviewEntity preview = versions.latestAccepted(challenge.getId())
                .filter(version -> version.state() == TemplateVersionState.ACCEPTED)
                .flatMap(version -> previews.findByChallengeIdAndSaveOperationId(challenge.getId(), version.operationId()))
                .orElse(null);
        if (preview == null) {
            return Optional.of(PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_REQUIRED);
        }
        if (!DraftSnapshot.digestOf(files).equals(preview.getSnapshotDigest())) {
            return Optional.of(PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_STALE);
        }
        return verdict(preview);
    }

    private static Optional<PracticalErrorCode> verdict(BugFixPreviewEntity preview) {
        return Optional.ofNullable(BugFixPreviewErrors.code(preview.getStatus(), preview.getReason()));
    }

    private static BugFixBaselineException refusal(PracticalErrorCode code) {
        return new BugFixBaselineException(HttpStatus.CONFLICT, code, detail(code));
    }

    private static String detail(PracticalErrorCode code) {
        return switch (code) {
            case PRACTICAL_BUG_FIX_PREVIEW_REQUIRED -> "This save has no validation; submit a new save request";
            case PRACTICAL_BUG_FIX_PREVIEW_STALE -> "The files changed during validation; submit a new save request";
            case PRACTICAL_BUG_FIX_PREVIEW_PENDING -> "The preview is still running; wait for a valid result before saving";
            case PRACTICAL_BUG_FIX_PREVIEW_INVALID -> "No private test detects the bug; correct the private tests and save again";
            default -> "The save validation failed; review compilation or execution errors and save again";
        };
    }
}
