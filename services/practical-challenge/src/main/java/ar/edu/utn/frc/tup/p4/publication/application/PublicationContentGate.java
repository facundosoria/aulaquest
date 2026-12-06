package ar.edu.utn.frc.tup.p4.publication.application;

import ar.edu.utn.frc.tup.p4.publication.domain.PublicationDiagnostic;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationEvidence;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import java.util.List;

/**
 * Judges whether the content a challenge would publish is something a student can
 * actually solve: the files its type requires exist, and the type specific
 * preconditions hold. It only reads; every problem is a diagnostic with a stable
 * code, so a refused publication tells the professor what to fix.
 */
@FunctionalInterface
public interface PublicationContentGate {

    /**
     * Lists what keeps the observed content from being published.
     * @param challengeId the challenge
     * @param evidence the observed refs and hashes
     * @param files the observed template files, public and private
     * @return the problems, empty when the content can be published
     */
    List<PublicationDiagnostic> problems(String challengeId, PublicationEvidence evidence,
            List<WorkspaceFile> files);
}
