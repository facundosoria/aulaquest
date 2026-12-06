package ar.edu.utn.frc.tup.p4.tutor.application;

import ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ReferenceSolutionJpaRepository;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageCommand;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorReferenceInvalidException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorReferenceInvalidException.Reason;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.Objects;

/** Loads only the immutable reference bound to an authorized attempt. */
@Service
@RequiredArgsConstructor
public class TutorReferenceSolutionResolver {
    /** Fixed attempt facts; legacy attempts have no row. */
    private final AttemptTemplateBindingJpaRepository bindings;
    /** Private authoring storage; never copied into tutor evidence. */
    private final ReferenceSolutionJpaRepository references;

    /**
     * Enriches a safe command immediately before its private provider call.
     * @param command frozen safe context of an authorized pending interaction
     * @return transient command with the bound reference, if one exists
     */
    public TutorMessageCommand resolve(TutorMessageCommand command) {
        var binding = bindings.findById(command.attemptId()).orElse(null);
        if (binding == null || binding.getReferenceRevisionId() == null) {
            return command;
        }
        var reference = references.findById(binding.getReferenceRevisionId())
                .orElseThrow(() -> new TutorReferenceInvalidException(Reason.MISSING_REVISION));
        if (!Objects.equals(command.challengeId(), reference.getChallengeId())) {
            throw new TutorReferenceInvalidException(Reason.CHALLENGE_MISMATCH);
        }
        if (!Objects.equals(binding.getTemplateCommitSha(), reference.getTemplateCommitSha())) {
            throw new TutorReferenceInvalidException(Reason.TEMPLATE_MISMATCH);
        }
        if (!Objects.equals(binding.getStatementHash(), reference.getStatementHash())) {
            throw new TutorReferenceInvalidException(Reason.STATEMENT_MISMATCH);
        }
        if (reference.getContent() == null || reference.getContent().isBlank()) {
            throw new TutorReferenceInvalidException(Reason.EMPTY_CONTENT);
        }
        return new TutorMessageCommand(command.attemptId(), command.challengeId(), command.courseCohortId(),
                command.learnerId(), command.modality(), command.riskLevel(), command.content(),
                command.conversationId(), reference.getContent(), command.acceptLanguage(),
                command.courseSectionId(), command.documentIds(), command.assistance(), command.hintStep(),
                command.challengeContext());
    }

}
