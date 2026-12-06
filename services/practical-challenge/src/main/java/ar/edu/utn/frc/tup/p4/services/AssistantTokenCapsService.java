package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.AssistantTokenCapsRequest;
import ar.edu.utn.frc.tup.p4.dtos.AssistantTokenCapsResponse;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;

/** Reads and replaces the assistant limits of a challenge. */
@Service
@RequiredArgsConstructor
public class AssistantTokenCapsService {

    /** Challenges, where the limits are stored. */
    private final PracticalChallengeJpaRepository challenges;

    /** Rule that decides who may view or edit a challenge. */
    private final ChallengeAccessPolicy access;

    /**
     * Reads the limits for an authorized teacher.
     * @param id challenge id
     * @param caller the teacher who asks
     * @return the current limits
     */
    @Transactional(readOnly = true)
    public AssistantTokenCapsResponse get(String id, String caller) {
        var challenge = challenges.findById(id).orElseThrow(() -> missing(id));
        access.requireView(challenge, caller);
        return response(challenge);
    }

    /**
     * Replaces all limits for an authorized editor.
     * @param id challenge id
     * @param caller the teacher who edits
     * @param request the three new limits, each possibly null
     * @return the stored limits
     */
    @Transactional
    public AssistantTokenCapsResponse put(String id, String caller, AssistantTokenCapsRequest request) {
        var challenge = challenges.findByIdForReferenceUpdate(id).orElseThrow(() -> missing(id));
        access.requireEdit(challenge, caller);
        challenge.updateAssistantTokenCaps(request.socraticTutorMaxTokens(), request.assistedMaxTokens(),
                request.agentMaxTokens(), caller, Instant.now());
        return response(challenge);
    }

    private RuntimeException missing(String id) {
        return access.missingResource(new PracticalChallengeNotFoundException(id));
    }

    private AssistantTokenCapsResponse response(PracticalChallengeEntity challenge) {
        return new AssistantTokenCapsResponse(challenge.getId(), challenge.getSocraticTutorMaxTokens(),
                challenge.getAssistedMaxTokens(), challenge.getAgentMaxTokens(),
                challenge.getAssistantTokenCapsUpdatedAt());
    }
}
