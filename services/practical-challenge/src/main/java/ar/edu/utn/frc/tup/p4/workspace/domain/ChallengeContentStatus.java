package ar.edu.utn.frc.tup.p4.workspace.domain;

import java.util.List;

/**
 * Readiness of the authoring content of a challenge: whether it is complete
 * and which pieces are missing. Publishing belongs to the challenge service,
 * so it reads this before letting a challenge go out.
 * @param complete whether the content has every required piece
 * @param missing the pieces that are missing, empty when it is complete
 */
public record ChallengeContentStatus(boolean complete, List<String> missing) {
}
