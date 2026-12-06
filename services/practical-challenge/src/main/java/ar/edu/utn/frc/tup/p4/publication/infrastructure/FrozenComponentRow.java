package ar.edu.utn.frc.tup.p4.publication.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** One frozen component of a stored publication. */
@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class FrozenComponentRow {

    /** Width of ids, technology ids and runtime references. */
    private static final int NAME_LENGTH = 128;

    /** Width of a path inside the repository. */
    private static final int PATH_LENGTH = 512;

    /** Width of a runtime digest such as sha256 followed by 64 hex digits. */
    private static final int DIGEST_LENGTH = 80;

    /** Width of a function name. */
    private static final int FUNCTION_LENGTH = 16;

    /** Width of a full commit sha. */
    private static final int COMMIT_LENGTH = 40;

    /** Component id. */
    @Column(name = "component_id", nullable = false, updatable = false, length = NAME_LENGTH)
    private String componentId;

    /** Catalog technology. */
    @Column(name = "technology_id", nullable = false, updatable = false, length = NAME_LENGTH)
    private String technologyId;

    /** Approved runtime reference. */
    @Column(name = "runtime_ref", nullable = false, updatable = false, length = NAME_LENGTH)
    private String runtimeRef;

    /** Verified runtime digest. */
    @Column(name = "runtime_digest", nullable = false, updatable = false, length = DIGEST_LENGTH)
    private String runtimeDigest;

    /** Component function. */
    @Column(name = "function_name", nullable = false, updatable = false, length = FUNCTION_LENGTH)
    private String function;

    /** Repository folder. */
    @Column(name = "root_path", nullable = false, updatable = false, length = PATH_LENGTH)
    private String root;

    /** Template repository, null when no verified pin existed. */
    @Column(name = "template_repository", updatable = false, length = PATH_LENGTH)
    private String templateRepository;

    /** Template commit, null when no verified pin existed. */
    @Column(name = "template_commit_sha", updatable = false, length = COMMIT_LENGTH)
    private String templateCommitSha;
}
