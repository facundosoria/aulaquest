package ar.edu.utn.frc.tup.p4.shared.integration.roadmap.client;

import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto.RoadmapChallengeWindow;
import java.util.UUID;

/** Reads the Roadmap availability window for a challenge at a specific node. */
public interface RoadmapChallengeWindowClient {

    /** Resolves the challenge window for the given cohort and node.
     * @param courseCohortId course cohort that owns the node
     * @param challengeId challenge attached to the node
     * @param nodeId Roadmap node being opened
     * @return resolved window
     */
    RoadmapChallengeWindow window(UUID courseCohortId, UUID challengeId, UUID nodeId);
}
