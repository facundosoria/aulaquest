package ar.edu.utn.frc.tup.p4.authoring.infrastructure;

import ar.edu.utn.frc.tup.p4.authoring.domain.RepositoryPathPolicy;

import lombok.Data;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * LLM authoring configuration from {@code app.authoring}.
 * The defaults mirror {@code application.yml}.
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.authoring")
public class AuthoringProperties {

    /** Default active operations per teacher challenge. */
    private static final int DEFAULT_MAX_ACTIVE_OPERATIONS_PER_TEACHER_CHALLENGE = 1;

    /** Default pending proposals per teacher challenge. */
    private static final int DEFAULT_MAX_PENDING_PROPOSALS_PER_TEACHER_CHALLENGE = 1;

    /** Default largest file the model may propose, in bytes. */
    private static final int DEFAULT_MAX_FILE_BYTES = 65_536;

    /**
     * Default largest file the professor may send in a complete draft, in
     * bytes. It matches the aggregate draft limit: a real template ships
     * generated files such as a frontend lockfile, and the draft mirrors the
     * editor exactly.
     */
    private static final int DEFAULT_MAX_DRAFT_FILE_BYTES = 262_144;

    /** Default lifetime of a change set operation. */
    private static final Duration DEFAULT_OPERATION_TTL = Duration.ofMinutes(10);

    /** Default lifetime of a reviewable proposal. */
    private static final Duration DEFAULT_PROPOSAL_TTL = Duration.ofDays(7);

    /** Whether an operation requires a pinned base revision. */
    private static final boolean DEFAULT_REQUIRE_BASE_REVISION = true;

    /** Maximum active operations of one teacher on one challenge. */
    private int maxActiveOperationsPerTeacherChallenge = DEFAULT_MAX_ACTIVE_OPERATIONS_PER_TEACHER_CHALLENGE;

    /** Maximum pending proposals of one teacher on one challenge. */
    private int maxPendingProposalsPerTeacherChallenge = DEFAULT_MAX_PENDING_PROPOSALS_PER_TEACHER_CHALLENGE;

    /** Largest accepted {@code after_content}, in UTF-8 bytes. */
    private int maxFileBytes = DEFAULT_MAX_FILE_BYTES;

    /**
     * Largest accepted file of a supplied complete draft, in UTF-8 bytes. The
     * draft mirrors the editor, which also carries generated files the model
     * only needs to see as existing paths.
     */
    private int maxDraftFileBytes = DEFAULT_MAX_DRAFT_FILE_BYTES;

    /** How long an operation may stay active before it expires. */
    private Duration operationTtl = DEFAULT_OPERATION_TTL;

    /** How long a reviewable proposal stays available. */
    private Duration proposalTtl = DEFAULT_PROPOSAL_TTL;

    /** Whether a pinned base revision is required. */
    private boolean requireBaseRevision = DEFAULT_REQUIRE_BASE_REVISION;

    /** Policy applied to every repository path the model proposes. */
    private RepositoryPathPolicy repositoryPathPolicy = RepositoryPathPolicy.ALL_REPOSITORY_EXCEPT_GIT;
}
