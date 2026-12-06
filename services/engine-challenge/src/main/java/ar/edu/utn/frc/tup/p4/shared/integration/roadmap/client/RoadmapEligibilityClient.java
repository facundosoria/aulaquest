package ar.edu.utn.frc.tup.p4.shared.integration.roadmap.client;

import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto.RoadmapEligibilityResponse;
import java.util.UUID;

/** Reads Roadmap eligibility for a student and node. */
public interface RoadmapEligibilityClient {

    /** Checks eligibility for an opening (no intent, which Roadmap reads as START).
     * Roadmap records the start of the node when it approves.
     * @param studentId student identifier
     * @param courseId course cohort identifier
     * @param nodeId Roadmap node identifier
     * @return eligibility decision
     */
    RoadmapEligibilityResponse check(UUID studentId, UUID courseId, UUID nodeId);

    /** Reads the decision with {@code intent=PREVIEW}: Roadmap records no start.
     * @param studentId student identifier
     * @param courseId course cohort identifier
     * @param nodeId Roadmap node identifier
     * @return eligibility decision
     */
    RoadmapEligibilityResponse checkPreview(UUID studentId, UUID courseId, UUID nodeId);
}
