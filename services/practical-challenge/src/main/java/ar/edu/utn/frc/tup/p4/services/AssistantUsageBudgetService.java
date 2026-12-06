package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.AssistantUsageBudgetRequest;
import ar.edu.utn.frc.tup.p4.dtos.AssistantUsageBudgetResponse;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;

/** Reads and replaces the assistant usage budget (turns per attempt) of a challenge. */
@SuppressWarnings("PMD.CommentSize")
@Service
@RequiredArgsConstructor
public class AssistantUsageBudgetService {

    /** Challenges, where the budget is stored. */
    private final PracticalChallengeJpaRepository challenges;

    /** Rule that decides who may view or edit a challenge. */
    private final ChallengeAccessPolicy access;

    /**
     * Reads the budget for an authorized teacher.
     * @param id challenge id
     * @param caller the teacher who asks
     * @return the current budget
     */
    @Transactional(readOnly = true)
    public AssistantUsageBudgetResponse get(String id, String caller) {
        var challenge = challenges.findById(id).orElseThrow(() -> missing(id));
        access.requireView(challenge, caller);
        return response(challenge);
    }

    /**
     * Replaces the whole budget for an authorized editor.
     * @param id challenge id
     * @param caller the teacher who edits
     * @param request the new turn limit, possibly null
     * @return the stored budget
     */
    @Transactional
    public AssistantUsageBudgetResponse put(String id, String caller, AssistantUsageBudgetRequest request) {
        var challenge = challenges.findByIdForReferenceUpdate(id).orElseThrow(() -> missing(id));
        access.requireEdit(challenge, caller);
        challenge.updateAssistantUsageBudget(request.maxTurns(), caller, Instant.now());
        return response(challenge);
    }

    private RuntimeException missing(String id) {
        return access.missingResource(new PracticalChallengeNotFoundException(id));
    }

    private AssistantUsageBudgetResponse response(PracticalChallengeEntity challenge) {
        return new AssistantUsageBudgetResponse(challenge.getId(), challenge.getAssistantMaxTurns(),
                challenge.getAssistantBudgetUpdatedAt());
    }
}
