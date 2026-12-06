package ar.edu.utn.frc.tup.p4.community.moderation.domain;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CommunityRole;
import java.util.UUID;

/**
 * Cohort and role a moderator was authorized with, before the transaction.
 *
 * @param cohortId cohort the moderator was authorized against
 * @param role effective role the moderator resolved to in that cohort
 */
public record ModerationAuthorization(UUID cohortId, CommunityRole role) {
}
