package ar.edu.utn.frc.tup.p4.authoring.application;

import ar.edu.utn.frc.tup.p4.authoring.application.WorkspaceSnapshotService.InvalidSnapshotException;
import ar.edu.utn.frc.tup.p4.authoring.application.WorkspaceSnapshotService.WorkspaceSnapshot;
import ar.edu.utn.frc.tup.p4.authoring.domain.RepositoryPathPolicy;
import ar.edu.utn.frc.tup.p4.authoring.domain.exception.AuthoringException;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.springframework.http.HttpStatus;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Draft-only snapshot and idempotency helpers shared by the authoring services.
 */
final class AuthoringDraftSnapshotSupport {

    static WorkspaceSnapshot draftSnapshot(WorkspaceSnapshotService snapshots, AuthoringStartCommand command,
            PracticalChallengeEntity challenge) {
        if (command.draftFiles() == null) {
            return null;
        }
        String baseRevision = requireBaseRevision(challenge);
        List<WorkspaceFile> files = new ArrayList<>(command.draftFiles().size());
        for (AuthoringStartCommand.DraftFile file : command.draftFiles()) {
            files.add(file == null ? null : new WorkspaceFile(file.path(), file.content()));
        }
        try {
            return snapshots.draftSnapshot(baseRevision, files);
        } catch (InvalidSnapshotException invalid) {
            throw new AuthoringException(HttpStatus.UNPROCESSABLE_ENTITY,
                    PracticalErrorCode.PRACTICAL_AUTHORING_REQUEST_INVALID, invalid.getMessage(), invalid);
        }
    }

    static void requireDraft(String baseRevision, List<WorkspaceFile> files,
            RepositoryPathPolicy policy, int maxFileBytes) {
        AuthoringDraftValidator.requireDraft(baseRevision, files, policy, maxFileBytes);
    }

    static String payloadSha256(String challengeId, String instruction, String baseRevision,
            String draftSnapshotSha256) {
        if (draftSnapshotSha256 == null) {
            String canonical = "challenge_id=" + challengeId + "\nbase_revision="
                    + (baseRevision == null ? "" : baseRevision) + "\ninstruction=" + instruction;
            return AuthoringWireJson.sha256(canonical);
        }
        StringBuilder canonical = new StringBuilder("kind=draft\n");
        appendFrame(canonical, "challenge_id", challengeId);
        appendFrame(canonical, "base_revision", baseRevision == null ? "" : baseRevision);
        appendFrame(canonical, "instruction", instruction);
        appendFrame(canonical, "draft_snapshot_sha256", draftSnapshotSha256);
        return AuthoringWireJson.sha256(canonical.toString());
    }

    static void requireDraftBaseRevision(WorkspaceSnapshot draftSnapshot, String baseRevision) {
        if (draftSnapshot != null && !Objects.equals(draftSnapshot.baseRevision(), baseRevision)) {
            throw staleProposal();
        }
    }

    static String requireBaseRevision(PracticalChallengeEntity challenge) {
        String baseRevision = challenge.getVersionCommitSha();
        if (baseRevision == null || baseRevision.isBlank()) {
            throw new AuthoringException(HttpStatus.UNPROCESSABLE_ENTITY,
                    PracticalErrorCode.PRACTICAL_AUTHORING_BASE_REVISION_UNAVAILABLE,
                    "The challenge has no persisted authoring revision yet");
        }
        return baseRevision;
    }

    static AuthoringException staleProposal() {
        return new AuthoringException(HttpStatus.CONFLICT,
                PracticalErrorCode.PRACTICAL_AUTHORING_STALE_PROPOSAL,
                "The challenge changed; request the proposal again");
    }

    private static void appendFrame(StringBuilder canonical, String name, String value) {
        canonical.append(name).append('=').append(value.getBytes(StandardCharsets.UTF_8).length)
                .append(':').append(value).append('\n');
    }
}
