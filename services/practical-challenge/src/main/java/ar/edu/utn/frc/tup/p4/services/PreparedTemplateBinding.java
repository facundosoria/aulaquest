package ar.edu.utn.frc.tup.p4.services;

import lombok.Builder;
import lombok.Getter;
import java.util.UUID;

/** Trusted preflight facts; no private reference content or provider credentials. */
@Getter
@Builder
public class PreparedTemplateBinding {
    /** Owning challenge. */
    private final String challengeId;
    /** Course observed before provisioning. */
    private final String courseId;
    /** Challenge repository before fallback resolution. */
    private final String challengeRepository;
    /** Challenge version before fallback resolution. */
    private final String challengeCommitSha;
    /** Sanitization certificate captured before provisioning. */
    private final String sanitizedTemplateCommitSha;
    /** Effective repository resolved by the server. */
    private final String templateRepository;
    /** Effective immutable template version. */
    private final String templateCommitSha;
    /** Tests commit observed before provisioning. */
    private final String testsCommitSha;
    /** Hash of the exact statement. */
    private final String statementHash;
    /** Latest revision observed, including incompatible revisions. */
    private final UUID latestRevisionId;
    /** Compatible revision, or null when unavailable. */
    private final UUID referenceRevisionId;
    /** Publication the attempt is pinned to, or null. */
    private final UUID publicationId;
    /** Content revision of that publication, or null. */
    private final String publicationRevision;
    /** Whether the commits are those of a revision, not the current ones. */
    private final boolean fromRevision;
}
