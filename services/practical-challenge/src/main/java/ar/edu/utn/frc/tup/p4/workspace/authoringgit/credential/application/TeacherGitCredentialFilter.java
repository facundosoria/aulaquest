package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

import java.util.UUID;

/**
 * Validated filters of the credential list. Every member is applied in the
 * database for the caller and the authoritative organization.
 *
 * @param q case-insensitive literal substring, already trimmed and escaped
 * @param status optional status filter
 * @param accessMode optional access mode filter
 * @param challengeId optional challenge filter
 * @param groupId optional group filter
 * @param ungrouped whether only ungrouped credentials are requested
 * @param sort stable sort key
 * @param page zero-based page
 * @param pageSize page size
 */
@SuppressWarnings({"PMD.CommentSize"})
public record TeacherGitCredentialFilter(String q, String status, String accessMode, UUID challengeId,
        UUID groupId, boolean ungrouped, String sort, int page, int pageSize) {
}
