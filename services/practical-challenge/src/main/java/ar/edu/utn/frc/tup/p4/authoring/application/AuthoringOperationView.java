package ar.edu.utn.frc.tup.p4.authoring.application;

import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringOperationEntity;

/**
 * Result of reading or creating an operation: the operation itself and the
 * proposal id when a proposal already exists.
 * @param operation the persisted operation
 * @param proposalId the proposal id when it exists
 * @param replay whether an identical request was replayed
 */
public record AuthoringOperationView(AuthoringOperationEntity operation, String proposalId, boolean replay) {
}
