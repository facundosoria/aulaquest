package ar.edu.utn.frc.tup.p4.authoring.web;

import ar.edu.utn.frc.tup.p4.authoring.application.AuthoringOperationView;
import ar.edu.utn.frc.tup.p4.authoring.application.AuthoringProposalView;
import ar.edu.utn.frc.tup.p4.authoring.application.AuthoringSnapshotQueryService;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringOperationEntity;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringProposalEntity;
import ar.edu.utn.frc.tup.p4.authoring.domain.ChangeSet;
import ar.edu.utn.frc.tup.p4.authoring.domain.ChangeSetOperation;
import ar.edu.utn.frc.tup.p4.authoring.web.dto.AuthoringChangeResponse;
import ar.edu.utn.frc.tup.p4.authoring.web.dto.AuthoringOperationResponse;
import ar.edu.utn.frc.tup.p4.authoring.web.dto.AuthoringProposalResponse;
import ar.edu.utn.frc.tup.p4.authoring.web.dto.AuthoringSnapshotResponse;

import java.util.List;

/**
 * Maps the authoring entities to the snake_case responses of the front. It is
 * the only place that decides which fields leave the service, so the snapshot,
 * the instruction and provider details never do.
 */
final class AuthoringResponseMapper {

    private AuthoringResponseMapper() {
    }

    /**
     * Maps an operation result.
     * @param view the operation result
     * @return the safe response
     */
    static AuthoringOperationResponse toResponse(AuthoringOperationView view) {
        AuthoringOperationEntity operation = view.operation();
        return new AuthoringOperationResponse(operation.getId(), operation.getChallengeId(),
                operation.getStatus().name(), operation.getBaseRevision(), operation.getSnapshotSha256(),
                view.proposalId(), operation.getCreatedAt(), operation.getUpdatedAt(), operation.getExpiresAt(),
                operation.getErrorCode());
    }

    /**
     * Maps a frozen snapshot result.
     * @param view the snapshot result
     * @return the data-minimized response
     */
    static AuthoringSnapshotResponse toResponse(AuthoringSnapshotQueryService.SnapshotView view) {
        return new AuthoringSnapshotResponse(view.operationId(), view.challengeId(), view.baseRevision(),
                view.snapshotSha256(), view.files());
    }

    /**
     * Maps a proposal result.
     * @param view the proposal result
     * @return the reviewable response
     */
    static AuthoringProposalResponse toResponse(AuthoringProposalView view) {
        AuthoringProposalEntity proposal = view.proposal();
        ChangeSet changeSet = view.changeSet();
        List<AuthoringChangeResponse> operations = changeSet.operations().stream()
                .map(AuthoringResponseMapper::toResponse).toList();
        return new AuthoringProposalResponse(proposal.getId(), proposal.getOperationId(),
                proposal.getChallengeId(), proposal.getStatus().name(), proposal.getBaseRevision(),
                proposal.getSnapshotSha256(), changeSet.summary(), operations, proposal.getCreatedAt(),
                proposal.getUpdatedAt(), proposal.getExpiresAt(), proposal.getDecidedAt());
    }

    private static AuthoringChangeResponse toResponse(ChangeSetOperation operation) {
        return new AuthoringChangeResponse(operation.operation().name(), operation.path(),
                operation.beforeSha256(), operation.afterContent());
    }
}
