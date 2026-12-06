package ar.edu.utn.frc.tup.p4.administration.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

/**
 * Consolidated Git integration of an AulaQuest organization. It keeps only the
 * non-secret link: organization and installation id. Private keys and tokens
 * live in the Practicos Vault, never here.
 */
@Entity
@Table(name = "git_integration", schema = "administration")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class GitIntegration {

    /** Maximum length of the organization name. */
    public static final int ORGANIZATION_MAX_LENGTH = 100;

    /** Maximum length of a code column (provider, status). */
    private static final int CODE_LENGTH = 30;

    /** Maximum length of the API base URL. */
    private static final int URL_LENGTH = 255;

    /** Maximum length of an actor identifier. */
    private static final int ACTOR_LENGTH = 100;

    /** Primary key. */
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** AulaQuest organization that owns the installation; unique per organization. */
    @Column(name = "organization_id", nullable = false, unique = true, updatable = false)
    private UUID organizationId;

    /** Git provider. */
    @Enumerated(EnumType.STRING)
    @Column(name = "provider", nullable = false, length = CODE_LENGTH)
    private GitProvider provider;

    /** Organization that owns the installation. */
    @Column(name = "organization", nullable = false, length = ORGANIZATION_MAX_LENGTH)
    private String organization;

    /** Base URL of the provider API. */
    @Column(name = "api_base_url", nullable = false, length = URL_LENGTH)
    private String apiBaseUrl;

    /** Installation id assigned by GitHub. */
    @Column(name = "installation_id", nullable = false, unique = true)
    private Long installationId;

    /** On/off switch managed by the administrator. */
    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    /** Consolidated status of the installation. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = CODE_LENGTH)
    private GitIntegrationStatus status;

    /** Actor that created the integration. */
    @Column(name = "created_by", updatable = false, length = ACTOR_LENGTH)
    private String createdBy;

    /** Creation instant. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Actor of the last change. */
    @Column(name = "updated_by", length = ACTOR_LENGTH)
    private String updatedBy;

    /** Instant of the last change. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Optimistic lock, so two administrators cannot overwrite each other. */
    @Version
    @Column(name = "version", nullable = false)
    private Long version;
}
