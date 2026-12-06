package ar.edu.utn.frc.tup.p4.challenges.service;

import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeCatalogLookupResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeCatalogResponse;
import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeListQuery;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeListResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeSummaryResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeOpeningResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.ChallengeVersionResponse;
import ar.edu.utn.frc.tup.p4.shared.api.challenges.PracticalAuthoringContextResponse;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeListFilter;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reads challenge views while preserving endpoint-specific visibility. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
@SuppressWarnings("PMD.CommentSize")
public class ChallengeReads {
    /** Degraded-listing incidents. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChallengeReads.class);

    /** Most identifiers one catalog lookup accepts. */
    private static final int MAX_LOOKUP_IDS = 100;
    /** Canonical 8-4-4-4-12 hexadecimal UUID text, which {@code UUID.fromString} alone does not enforce. */
    private static final Pattern CANONICAL_UUID = Pattern.compile(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    /** Identity and list queries; the list returns each current snapshot with its identity. */
    private final ChallengeRepository challenges;
    /** Historical snapshot resolution. */
    private final AcademicVersions versions;
    /** Ownership lookup for restricted views. */
    private final ChallengeAccess access;

    /** Returns identity, lifecycle and author, including archived identities.
     * @param id identity
     * @return catalog view
     */
    public ChallengeCatalogResponse catalog(UUID id) {
        return catalogView(access.find(id));
    }

    /** Returns the same view to a person, only for challenges of their organization.
     * @param id identity
     * @param user caller
     * @return catalog view
     */
    public ChallengeCatalogResponse catalog(UUID id, CurrentUser user) {
        return catalogView(access.visible(id, user));
    }

    private static ChallengeCatalogResponse catalogView(ChallengeEntity challenge) {
        return new ChallengeCatalogResponse(challenge.getId(), challenge.getAuthorId(), challenge.getStatus(),
                challenge.getCurrentVersion(), challenge.getType());
    }

    /** Returns the name, lifecycle and attempt rules of a challenge from its current version.
     * Ownership is not checked, so any teaching role can name a challenge a colleague placed on a
     * roadmap node; the organization is, so another organization's challenge answers 404. No content
     * service is called and an archived challenge still answers.
     * @param id identity
     * @param user authenticated caller
     * @return lightweight view
     */
    public ChallengeSummaryResponse summary(UUID id, CurrentUser user) {
        ChallengeEntity challenge = access.visible(id, user);
        ChallengeVersionEntity version = versions.current(challenge);
        return new ChallengeSummaryResponse(id, version.getTitle(), challenge.getType(), challenge.getStatus(),
                version.getDifficulty(), challenge.getCurrentVersion(), version.getRetries(),
                version.getTimeLimitMinutes());
    }

    /** Lists matching challenge views.
     * @param author author filter, null for every author of the viewer's organization
     * @param status status filter
     * @param type type filter
     * @param difficulty current difficulty filter
     * @param query archived, text, mandatory and content refinements
     * @param pageable page request
     * @param viewer caller: their organization scopes the list
     * @return matching challenge page */
    public ChallengeListResponse list(UUID author, ChallengeStatus status, ChallengeType type,
            ChallengeDifficulty difficulty, ChallengeListQuery query, Pageable pageable, CurrentUser viewer) {
        return page(new ChallengeListFilter(viewer.organizationId(), author, status, type, difficulty,
                query.includeArchived(), query.search(), query.mandatoryOnly(), query.hasContent(), null), pageable,
                viewer);
    }

    /**
     * Lists the challenges of one course cohort the caller teaches, in every state their author would
     * see. Courses decides who teaches it: a caller who does not gets 403, and an outage gets 503.
     *
     * @param courseCohortId course cohort to list, in canonical text
     * @param status status filter
     * @param type type filter
     * @param difficulty current difficulty filter
     * @param query archived, text, mandatory and content refinements
     * @param pageable page request
     * @param viewer caller, who must read the cohort
     * @return matching challenge page
     */
    public ChallengeListResponse listForCohort(String courseCohortId, ChallengeStatus status, ChallengeType type,
            ChallengeDifficulty difficulty, ChallengeListQuery query, Pageable pageable, CurrentUser viewer) {
        access.requireCohortReader(courseCohortId, viewer);
        return page(new ChallengeListFilter(viewer.organizationId(), null, status, type, difficulty,
                query.includeArchived(), query.search(), query.mandatoryOnly(), query.hasContent(),
                courseCohortId), pageable, viewer);
    }

    /** Lists the catalog other services may see: published challenges from every author.
     * Services place these challenges in course graphs, so drafts and archived ones never reach them.
     * @param status requested status filter, null for every published challenge
     * @param type type filter
     * @param difficulty current difficulty filter
     * @param pageable page request
     * @return published matches, or an empty page when another status is requested */
    public ChallengeListResponse serviceCatalog(ChallengeStatus status, ChallengeType type,
            ChallengeDifficulty difficulty, Pageable pageable) {
        return serviceCatalog(status, type, difficulty, null, null, pageable);
    }

    /** Lists the published catalog of one organization, optionally narrowed to one course cohort.
     * Services never see drafts or archived challenges, with or without a cohort filter.
     * @param status requested status filter, null for every published challenge
     * @param type type filter
     * @param difficulty current difficulty filter
     * @param courseCohortId course cohort to list, in canonical text, or null for all of them
     * @param organizationId organization of the service token, or null only for a global read
     * @param pageable page request
     * @return published matches, or an empty page when another status is requested */
    public ChallengeListResponse serviceCatalog(ChallengeStatus status, ChallengeType type,
            ChallengeDifficulty difficulty, String courseCohortId, UUID organizationId, Pageable pageable) {
        if (status != null && status != ChallengeStatus.PUBLISHED) {
            return new ChallengeListResponse(List.of(), pageable.getPageNumber(), pageable.getPageSize(), 0, 0);
        }
        return page(new ChallengeListFilter(organizationId, null, ChallengeStatus.PUBLISHED, type, difficulty,
                false, null, false, null, courseCohortId), pageable, null);
    }

    /** Looks up published challenges by identity, in one query.
     * @param ids requested identifiers as UUID text
     * @return published matches */
    public ChallengeCatalogLookupResponse catalogLookup(List<String> ids) {
        if (ids == null || ids.isEmpty()) {
            throw ValidationException.required("ids must hold at least one challenge id", "ids");
        }
        if (ids.size() > MAX_LOOKUP_IDS) {
            throw ValidationException.outOfRange("ids cannot hold more than " + MAX_LOOKUP_IDS + " values", "ids",
                    ids.size(), 1, MAX_LOOKUP_IDS);
        }
        Set<UUID> unique = ids.stream().map(ChallengeReads::lookupId).collect(Collectors.toSet());
        List<ChallengeCatalogLookupResponse.Item> items = challenges
                .findPublishedByIds(unique, ChallengeStatus.PUBLISHED).stream()
                .map(found -> new ChallengeCatalogLookupResponse.Item(found.challenge().getId(),
                        found.challenge().getStatus(), found.currentVersion().getTitle()))
                .toList();
        return new ChallengeCatalogLookupResponse(items);
    }

    private static UUID lookupId(String id) {
        if (id == null || !CANONICAL_UUID.matcher(id).matches()) {
            throw ValidationException.invalidValue("ids must hold UUIDs", "ids", id);
        }
        return UUID.fromString(id);
    }

    private ChallengeListResponse page(ChallengeListFilter filter, Pageable pageable, CurrentUser viewer) {
        var page = challenges.findForList(filter, pageable);
        AtomicBoolean coursesDown = new AtomicBoolean();
        List<ChallengeResponse> content = page.getContent().stream()
                .map(listed -> challengeView(listed.challenge(), listed.currentVersion(), viewer, coursesDown))
                .toList();
        return new ChallengeListResponse(content, page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages());
    }

    // The listing never depends on Courses: when it is down, the cohort grants are reported
    // as unknown (null), which the response already allows, instead of failing the whole page.
    // The first failure stops further Courses calls for the rest of the page.
    private ChallengeResponse challengeView(ChallengeEntity challenge, ChallengeVersionEntity version,
            CurrentUser viewer, AtomicBoolean coursesDown) {
        if (viewer == null) {
            return ChallengeViews.challenge(challenge, version);
        }
        if (!coursesDown.get()) {
            try {
                return ChallengeViews.challenge(challenge, version, access.canReadContent(challenge, viewer),
                        access.canEditContent(challenge, viewer));
            } catch (CourseServiceUnavailableException unavailable) {
                coursesDown.set(true);
                LOGGER.warn("CHALLENGE_LIST_COURSES_UNAVAILABLE grants reported as unknown", unavailable);
            }
        }
        return ChallengeViews.challenge(challenge, version, null, null);
    }

    /** Reads owned history newest first.
     * @param id identity
     * @param user caller
     * @return historical views
     */
    public List<ChallengeVersionResponse> history(UUID id, CurrentUser user) {
        access.readable(id, user);
        return versions.history(id).stream().map(ChallengeViews::version).toList();
    }

    /** Reads the opening date of an owned challenge.
     * @param id identity
     * @param user caller
     * @return opening date, null when it opens as soon as it is published
     */
    public ChallengeOpeningResponse opening(UUID id, CurrentUser user) {
        return new ChallengeOpeningResponse(access.readable(id, user).getOpensAt());
    }

    /** Reads an owned numbered snapshot.
     * @param id identity
     * @param number snapshot number
     * @param user caller
     * @return historical view
     */
    public ChallengeVersionResponse version(UUID id, Integer number, CurrentUser user) {
        access.readable(id, user);
        return ChallengeViews.version(versions.numbered(id, number));
    }

    /** Reads practical metadata without transferring content ownership. A challenge of another
     * organization answers the same not-found as an unknown identity.
     * @param id identity
     * @param organizationId caller organization
     * @return authoring context
     */
    public PracticalAuthoringContextResponse practicalAuthoring(UUID id, UUID organizationId) {
        return authoringContext(id, organizationId, ChallengeType.PRACTICAL);
    }

    /** Reads theoretical metadata so Tema 04 takes the organization, author and course cohort of a first
     * composition from Motor instead of the request. Same not-found rules as the practical context.
     * @param id identity
     * @param organizationId caller organization
     * @return authoring context
     */
    public PracticalAuthoringContextResponse theoreticalAuthoring(UUID id, UUID organizationId) {
        return authoringContext(id, organizationId, ChallengeType.THEORETICAL);
    }

    /** Authoring metadata of an active challenge of the given type and organization.
     * @param id identity
     * @param organizationId caller organization
     * @param type type the caller authors
     * @return authoring context
     */
    private PracticalAuthoringContextResponse authoringContext(UUID id, UUID organizationId, ChallengeType type) {
        ChallengeEntity challenge = access.find(id);
        if (!challenge.belongsTo(organizationId) || challenge.getType() != type
                || challenge.getStatus() == ChallengeStatus.ARCHIVED) {
            throw new ChallengeNotFoundException(id);
        }
        ChallengeVersionEntity row = versions.current(challenge);
        return new PracticalAuthoringContextResponse(id, challenge.getAuthorId(), challenge.getType().name(),
                challenge.getStatus().name(), row.getTitle(), row.getDifficulty().name(), row.getVersionNumber(),
                challenge.getCourseCohortId(),
                challenge.isIdeTutorial() ? Boolean.TRUE : null);
    }
}
