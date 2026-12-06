package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ResolvedBaseTemplate;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.ResolvedGitRef;
import ar.edu.utn.frc.tup.p4.workspace.domain.TemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.TemplateSnapshotNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

/**
 * Serves read-only snapshots of the base template a new challenge repository is
 * generated from. The backend does not hold those bytes, so the snapshot is read
 * once from the external base template repository (through the same provider
 * port and the same template read the editor uses) and kept in a bounded
 * in-memory cache keyed by {@code (organization, base repository, base commit)}.
 * Entries are immutable per tenant and commit and are never invalidated, and a
 * second tenant never reuses the bytes loaded for another one.
 *
 * <p>Failures are never cached. A base template without a commit pin resolves the
 * head of {@code main} once per {@code app.templates.snapshot.head-ttl}; the
 * snapshot id is always the commit sha the files were read at.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class TemplateSnapshotService {

    /** Service logger. */
    private static final Logger LOG = LoggerFactory.getLogger(TemplateSnapshotService.class);

    /** Branch of the base template whose head is read when no commit is pinned. */
    private static final String BASE_BRANCH = WorkspaceService.MAIN_BRANCH;

    /** Default language of the existing type-only snapshot endpoint. */
    private static final ProgrammingLanguage TEMPLATE_LANGUAGE = ProgrammingLanguage.JAVA;

    /** Reads template files and resolves refs with the editor mapping and retry policy. */
    private final WorkspaceService workspaceService;

    /**
     * Validated person context of the preview entry, absent in service-only
     * deployments. A service caller must pass an explicit persisted tenant.
     */
    private OrganizationAccess organizationAccess;

    /** Module properties, source of the base template. */
    private final WorkspaceGitProperties gitProperties;

    /** Applies the type-then-global base template precedence. */
    private final BaseTemplateResolver baseTemplateResolver;

    /** Read access to the challenge type catalog. */
    private final PracticalChallengeCatalog catalog;

    /** Snapshots by (organization, base repository, commit); immutable entries, LRU bounded. */
    private final BoundedLoadingCache<SnapshotKey, TemplateSnapshot> snapshots;

    /** Head commit of unpinned base templates by organization and repository; short TTL. */
    private final BoundedLoadingCache<HeadKey, String> heads;

    /**
     * Creates the service.
     * @param workspace reads template files with the editor mapping
     * @param git module properties, source of the global base template
     * @param resolver applies the type-then-global precedence
     * @param typeCatalog read access to the challenge type catalog
     * @param cacheProperties cache configuration
     */
    @Autowired
    public TemplateSnapshotService(WorkspaceService workspace,
            WorkspaceGitProperties git, BaseTemplateResolver resolver, PracticalChallengeCatalog typeCatalog,
            TemplateSnapshotProperties cacheProperties) {
        this(workspace, git, resolver, typeCatalog, cacheProperties, Clock.systemUTC());
    }

    TemplateSnapshotService(WorkspaceService workspace, WorkspaceGitProperties git,
            BaseTemplateResolver resolver, PracticalChallengeCatalog typeCatalog,
            TemplateSnapshotProperties cacheProperties, Clock clock) {
        this.workspaceService = workspace;
        this.gitProperties = git;
        this.baseTemplateResolver = resolver;
        this.catalog = typeCatalog;
        this.snapshots = new BoundedLoadingCache<>(cacheProperties.getMaxEntries(), null, clock);
        this.heads = new BoundedLoadingCache<>(cacheProperties.getMaxEntries(), cacheProperties.getHeadTtl(), clock);
    }

    /**
     * Wires the validated person organization context of the preview entry.
     * @param access validated person organization context
     */
    @Autowired(required = false)
    public void setOrganizationAccess(OrganizationAccess access) {
        this.organizationAccess = access;
    }

    /**
     * Returns the snapshot of the base template of a challenge type for the preview entry.
     * @param type the challenge type
     * @param courseCohortId retained for API compatibility; the tenant comes from the validated person context
     * @return the snapshot
     * @throws TemplateSnapshotNotFoundException when the type has no repository-backed
     *         template or no base template is configured for it
     */
    public TemplateSnapshot snapshotForType(ChallengeType type, String courseCohortId) {
        return snapshotForType(type, TEMPLATE_LANGUAGE, courseCohortId);
    }

    /**
     * Reads the base snapshot of the language being provisioned for the preview
     * entry, resolving the tenant only from the validated person context.
     * @param type challenge type
     * @param language challenge language
     * @param courseCohortId retained for API compatibility; not a tenant authority
     * @return snapshot of the selected language base
     */
    @SuppressWarnings("PMD.UnusedFormalParameter")
    public TemplateSnapshot snapshotForType(ChallengeType type, ProgrammingLanguage language, String courseCohortId) {
        return snapshotForType(type, language, previewOrganization());
    }

    /**
     * Reads the base snapshot of the language being provisioned for an explicit
     * persisted organization; it never consults the request context.
     * @param type challenge type
     * @param language challenge language
     * @param organizationId persisted organization of the challenge or attempt
     * @return snapshot of the selected language base
     */
    public TemplateSnapshot snapshotForType(ChallengeType type, ProgrammingLanguage language, UUID organizationId) {
        if (!type.isSupported() || type.isInline()) {
            throw new TemplateSnapshotNotFoundException(
                    "The challenge type " + type + " has no repository template");
        }
        ChallengeTypeEntity entity = catalog.findType(type, language).orElse(null);
        return snapshotForChallengeType(type, entity, language, organizationId);
    }

    /**
     * Reads the Java snapshot of a selected challenge type and frontend before a
     * challenge exists, resolving the tenant only from the validated person context.
     * @param type challenge type
     * @param frontendKind selected frontend; null keeps the Java-only template
     * @param courseCohortId retained for API compatibility; not a tenant authority
     * @return snapshot of the selected composite or Java-only base
     */
    @SuppressWarnings("PMD.UnusedFormalParameter")
    public TemplateSnapshot snapshotForType(ChallengeType type, FrontendKind frontendKind, String courseCohortId) {
        return snapshotForType(type, frontendKind, previewOrganization());
    }

    /**
     * Reads the Java snapshot of a selected challenge type and frontend for an
     * explicit persisted organization; it never consults the request context.
     * @param type challenge type
     * @param frontendKind selected frontend; null keeps the Java-only template
     * @param organizationId persisted organization of the challenge or attempt
     * @return snapshot of the selected composite or Java-only base
     */
    public TemplateSnapshot snapshotForType(ChallengeType type, FrontendKind frontendKind, UUID organizationId) {
        FrontendKind selected = frontendKind == null ? FrontendKind.NONE : frontendKind;
        if (selected == FrontendKind.NONE) {
            return snapshotForType(type, TEMPLATE_LANGUAGE, organizationId);
        }
        if (!type.isSupported() || type.isInline()) {
            throw new TemplateSnapshotNotFoundException(
                    "The challenge type " + type + " has no repository template");
        }
        ChallengeTypeEntity entity = catalog.findType(type, ProgrammingLanguage.JAVA, selected).orElse(null);
        ResolvedBaseTemplate base = resolveBase(entity == null ? null : entity.getTemplateRepositoryUrl(),
                entity == null ? null : entity.getTemplateVersionCommitSha(), ProgrammingLanguage.JAVA, selected);
        return snapshotOf(organizationId, templateConfig(organizationId), base);
    }

    /**
     * Reads the base snapshot selected by a challenge's persisted type, including
     * its frontend, for an explicit persisted organization.
     * @param type challenge type
     * @param entity persisted challenge type, or null for a legacy uncatalogued type
     * @param language challenge language
     * @param organizationId persisted organization of the challenge or attempt
     * @return snapshot of the selected base template
     */
    public TemplateSnapshot snapshotForChallengeType(ChallengeType type, ChallengeTypeEntity entity,
            ProgrammingLanguage language, UUID organizationId) {
        if (!type.isSupported() || type.isInline()) {
            throw new TemplateSnapshotNotFoundException(
                    "The challenge type " + type + " has no repository template");
        }
        FrontendKind frontendKind = entity == null || entity.getFrontendKind() == null
                ? FrontendKind.NONE : entity.getFrontendKind();
        ResolvedBaseTemplate base = resolveBase(entity == null ? null : entity.getTemplateRepositoryUrl(),
                entity == null ? null : entity.getTemplateVersionCommitSha(), language, frontendKind);
        return snapshotOf(organizationId, templateConfig(organizationId), base);
    }

    /**
     * Returns the snapshot of a base template of one organization, loading it at
     * most once per tenant and commit even under concurrent calls. The
     * organization is part of both cache keys, so a caller can never reuse bytes
     * loaded for another tenant.
     * @param organizationId institutional organization that authorized the read
     * @param courseConfig the Git configuration that reads the base template
     * @param base the base repository and its optional commit pin
     * @return the snapshot
     */
    TemplateSnapshot snapshotOf(UUID organizationId, GitCourseConfig courseConfig, ResolvedBaseTemplate base) {
        String repository = base.repositoryUrl();
        String commitSha = isPresent(base.commitSha()) ? base.commitSha()
                : heads.get(new HeadKey(organizationId, repository),
                        () -> resolve(courseConfig, repository, BASE_BRANCH).commitSha());
        return snapshots.get(new SnapshotKey(organizationId, repository, commitSha),
                () -> load(courseConfig, repository, commitSha));
    }

    private TemplateSnapshot load(GitCourseConfig courseConfig, String repository, String commitSha) {
        ResolvedGitRef ref = resolve(courseConfig, repository, commitSha);
        List<WorkspaceFile> files = workspaceService.getBaseTemplateFiles(courseConfig, repository, commitSha);
        LOG.info("Loaded the template snapshot of {} at {} with {} files", repository, commitSha, files.size());
        return new TemplateSnapshot(commitSha, repository, ref.treeSha(), files);
    }

    private ResolvedGitRef resolve(GitCourseConfig courseConfig, String repository, String ref) {
        return workspaceService.resolveBaseTemplateRef(courseConfig, repository, ref);
    }

    private ResolvedBaseTemplate resolveBase(String typeRepository, String typeCommitSha,
            ProgrammingLanguage language, FrontendKind frontendKind) {
        try {
            if (frontendKind != null && frontendKind != FrontendKind.NONE) {
                return baseTemplateResolver.resolveSelectedFrontend(typeRepository, typeCommitSha,
                        gitProperties.getGithub().getBaseTemplateRepository(),
                        gitProperties.getGithub().getBaseTemplateCommitSha(), language, frontendKind);
            }
            return baseTemplateResolver.resolve(typeRepository, typeCommitSha,
                    gitProperties.getGithub().getBaseTemplateRepository(),
                    gitProperties.getGithub().getBaseTemplateCommitSha(), language, frontendKind);
        } catch (WorkspaceNotConfiguredException noBase) {
            throw new TemplateSnapshotNotFoundException(noBase.getMessage(), noBase);
        }
    }

    /**
     * Base templates live in the institution that owns the persisted resource or
     * the validated person context, so the snapshot never depends on a properties
     * organization.
     * @param organizationId persisted resource organization or validated preview organization
     * @return the institutional template configuration projected to the authoring contract
     */
    private GitCourseConfig templateConfig(UUID organizationId) {
        return workspaceService.resolveTemplateSource(organizationId).asCourseConfig();
    }

    private UUID previewOrganization() {
        OrganizationAccess access = organizationAccess;
        if (access == null) {
            throw new ResourceNotFoundException();
        }
        return access.currentPersonOrganization();
    }

    private static boolean isPresent(String value) {
        return value != null && !value.isBlank();
    }

    private record SnapshotKey(UUID organizationId, String baseRepository, String commitSha) {
    }

    private record HeadKey(UUID organizationId, String baseRepository) {
    }
}
