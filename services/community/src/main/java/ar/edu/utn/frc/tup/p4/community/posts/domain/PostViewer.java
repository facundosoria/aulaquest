package ar.edu.utn.frc.tup.p4.community.posts.domain;

import java.util.UUID;

/**
 * Caller as seen by the post visibility rules, resolved once per request.
 * @param userId gateway user id
 * @param teacher ADMIN, GESTOR, PROFESSOR or PROFESSOR_READ_ONLY
 */
public record PostViewer(UUID userId, boolean teacher) {
}
