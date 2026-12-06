package ar.edu.utn.frc.tup.p4.shared.integration.roadmap.client;

import org.springframework.stereotype.Component;

/** Groups the Roadmap ports used together when opening an attempt.
 * @param eligibility Roadmap eligibility client
 * @param window Roadmap challenge-window client
 */
@Component
public record RoadmapOpeningClients(
        RoadmapEligibilityClient eligibility,
        RoadmapChallengeWindowClient window) {
}
