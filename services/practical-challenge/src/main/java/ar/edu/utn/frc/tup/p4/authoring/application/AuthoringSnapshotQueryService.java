package ar.edu.utn.frc.tup.p4.authoring.application;

import ar.edu.utn.frc.tup.p4.authoring.application.WorkspaceSnapshotService.SnapshotFile;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringOperationEntity;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringOperationStatus;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringProposalStatus;
import ar.edu.utn.frc.tup.p4.authoring.domain.exception.AuthoringException;
import ar.edu.utn.frc.tup.p4.authoring.repository.AuthoringProposalRepository;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

import lombok.RequiredArgsConstructor;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * Reads the frozen snapshot of an owned operation. The existing operation read
 * enforces the challenge and professor ownership before this service applies
 * the lifecycle rule: the snapshot is available until the operation expires,
 * and after that only for a READY operation whose pending proposal is still
 * reviewable.
 */
@Service
@RequiredArgsConstructor
public class AuthoringSnapshotQueryService {

    /** Service that owns the operation read and expiry rules. */
    private final AuthoringOperationService operations;

    /** Proposals, read to keep an expired operation recoverable while one is pending. */
    private final AuthoringProposalRepository proposals;

    /** Time source. */
    private final Clock clock;

    /**
     * Reads the exact snapshot stored for an operation.
     * @param challengeId the challenge id
     * @param operationId the operation id
     * @param teacherId the professor id from the gateway
     * @return the stored snapshot and its immutable identifiers
     */
    public SnapshotView get(String challengeId, String operationId, String teacherId) {
        AuthoringOperationEntity operation = operations.get(challengeId, operationId, teacherId)
                .operation();
        Instant now = clock.instant();
        if (!now.isBefore(operation.getExpiresAt())) {
            requireReadyWithLivePendingProposal(operation, now);
        }
        return new SnapshotView(operation.getId(), operation.getChallengeId(), operation.getBaseRevision(),
                operation.getSnapshotSha256(), AuthoringWireJson.readManifest(operation.getSnapshot()));
    }

    private void requireReadyWithLivePendingProposal(AuthoringOperationEntity operation, Instant now) {
        if (operation.getStatus() != AuthoringOperationStatus.READY) {
            throw expired();
        }
        boolean live = proposals.findByOperationId(operation.getId())
                .filter(proposal -> proposal.getStatus() == AuthoringProposalStatus.PENDING_REVIEW)
                .filter(proposal -> proposal.getExpiresAt() != null
                        && now.isBefore(proposal.getExpiresAt()))
                .isPresent();
        if (!live) {
            throw expired();
        }
    }

    private static AuthoringException expired() {
        return new AuthoringException(HttpStatus.GONE,
                PracticalErrorCode.PRACTICAL_AUTHORING_OPERATION_EXPIRED,
                "The authoring operation snapshot is no longer available");
    }

    /**
     * Frozen snapshot returned to the professor.
     * @param operationId the operation id
     * @param challengeId the challenge id
     * @param baseRevision the persisted challenge revision
     * @param snapshotSha256 the canonical manifest hash
     * @param files the snapshot files in canonical order
     */
    public record SnapshotView(String operationId, String challengeId, String baseRevision,
            String snapshotSha256, List<SnapshotFile> files) {

        /**
         * Copies the files so the view cannot be mutated through the list.
         */
        public SnapshotView {
            files = List.copyOf(files);
        }
    }
}
