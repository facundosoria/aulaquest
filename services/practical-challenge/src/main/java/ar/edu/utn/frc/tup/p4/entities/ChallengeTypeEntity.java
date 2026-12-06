package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * Evaluation type/profile configured for a challenge (catalog version of
 * the types, not of the challenge content itself).
 */
@Entity
@Table(name = "challenge_types")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@SuppressWarnings("PMD.CommentSize")
public class ChallengeTypeEntity {

    /** Maximum length of the persisted frontend kind token. */
    private static final int FRONTEND_KIND_LENGTH = 30;

    /**
     * Fixed length of the UUID identifiers of this domain.
     */
    private static final int ID_LENGTH = 36;

    /**
     * Length of the challenge type identifier, which is a composed slug such as
     * {@code java-architecture-modeling-angular-v1} and not a UUID.
     */
    private static final int TYPE_ID_LENGTH = 64;

    /**
     * Fixed length of a Git commit sha (sha-1, hexadecimal).
     */
    private static final int SHA_LENGTH = 40;

    /**
     * Challenge type identifier.
     */
    @Id
    @Column(name = "challenge_type_id", nullable = false, updatable = false, length = TYPE_ID_LENGTH)
    private String id;

    /**
     * Associated execution profile (language, sandbox image).
     */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "profile_id", nullable = false)
    private ProfileEntity profile;

    /**
     * Date and time of the last modification of this type.
     */
    @Column(name = "modification_datetime", nullable = false)
    private Instant modificationDatetime;

    /**
     * Version number of the type within the catalog.
     */
    @Column(nullable = false)
    private int version;

    /**
     * Indicates whether this version of the type is active.
     */
    @Column(name = "is_active", nullable = false)
    private boolean active;

    /**
     * Indicates whether the type allows challenges with more than one
     * code file.
     */
    @Column(name = "allow_multifile", nullable = false)
    private boolean allowMultifile;

    /**
     * Base scaffolding repository configured for this (type, language) pair.
     * It is the seam that decides which scaffolding is copied when a
     * challenge template is created, and it wins over the global base
     * template. This row is shared by every challenge of the pair, so writing
     * this column changes the base scaffolding of all of them; the template
     * of an individual challenge is the one stored on its own
     * {@link PracticalChallengeEntity} row.
     */
    @Column(name = "template_repository_url")
    private String templateRepositoryUrl;

    /**
     * Pinned commit of the base scaffolding repository of this (type,
     * language) pair, if any. Like {@link #templateRepositoryUrl}, writing it
     * affects every challenge of the pair.
     */
    @Column(name = "template_version_commit_sha", length = SHA_LENGTH)
    private String templateVersionCommitSha;

    /**
     * Frontend declared by this challenge type; NONE preserves legacy rows.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "frontend_kind", nullable = false, length = FRONTEND_KIND_LENGTH)
    @Builder.Default
    private FrontendKind frontendKind = FrontendKind.NONE;
}
