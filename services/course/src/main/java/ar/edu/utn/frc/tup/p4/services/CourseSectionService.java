package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateSectionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateSectionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionSettingsRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionAccessStateDto;
import ar.edu.utn.frc.tup.p4.mappers.SectionSettingsMapper;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseSectionRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.content.CourseMaterialEvents;
import ar.edu.utn.frc.tup.p4.services.restrictions.SectionAccessDecision;
import ar.edu.utn.frc.tup.p4.services.restrictions.SectionRestrictionEvaluator;
import ar.edu.utn.frc.tup.p4.entities.RestrictionOnUnmet;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Business operations for the ABMC of the sections of a course cohort:
 * creation, query, edition, reordering, visibility and logical delete.
 */
@Service
@SuppressWarnings({"PMD.GodClass", "PMD.CommentSize"})
public class CourseSectionService {

    /** Persistence repository for Course Section entities. */
    private final CourseSectionRepository courseSectionRepository;

    /** Authorization rules over the cohort content. */
    private final SectionAccessPolicy accessPolicy;

    /** Supplies the authenticated user performing the request. */
    private final CurrentUserProvider currentUserProvider;

    /** Maximum nesting depth allowed for subsections (root = 0, subsections up to 5). */
    public static final int MAX_NESTING_LEVEL = 5;

    /** Evaluates configured student restrictions. */
    private final SectionRestrictionEvaluator restrictionEvaluator;

    /** Content persistence used to find materials in deleted sections. */
    private final CourseContentRepository courseContentRepository;

    /** Tells the AI tutor about materials that are no longer available. */
    private final CourseMaterialEvents courseMaterialEvents;

    /** Message used when a section is not found or is inactive. */
    private static final String SECTION_NOT_FOUND = "Course Section not found";

    /**
     * Creates the service with its persistence and security dependencies.
     * @param sectionRepository persistence for Course Sections
     * @param sectionAccessPolicy cohort authorization rules
     * @param userProvider authenticated user supplier
     * @param sectionRestrictionEvaluator student restriction evaluator
     * @param contentRepository content persistence used to query section contents
     * @param materialEvents tells the AI tutor about retired materials
     */
    public CourseSectionService(CourseSectionRepository sectionRepository,
                                SectionAccessPolicy sectionAccessPolicy,
                                CurrentUserProvider userProvider,
                                SectionRestrictionEvaluator sectionRestrictionEvaluator,
                                CourseContentRepository contentRepository,
                                CourseMaterialEvents materialEvents) {
        this.courseSectionRepository = sectionRepository;
        this.accessPolicy = sectionAccessPolicy;
        this.currentUserProvider = userProvider;
        this.restrictionEvaluator = sectionRestrictionEvaluator;
        this.courseContentRepository = contentRepository;
        this.courseMaterialEvents = materialEvents;
    }

    /**
     * Creates a section, inserting it at the requested {@code orderIndex} and
     * shifting later sections down; omitted/out-of-range appends at the end.
     * @param courseCohortId Course Cohort identifier
     * @param request creation request
     * @return persisted Course Section entity
     */
    @Transactional
    public CourseSection create(UUID courseCohortId, CreateSectionRequestDto request) {
        CourseCohort cohort = accessPolicy.requireActiveCohort(courseCohortId);
        UUID actor = currentUserProvider.getUserId();
        accessPolicy.assertCanWrite(courseCohortId, actor);

        String title = normalizeTitle(request == null ? null : request.getTitle());
        Integer requestedIndex = request == null ? null : request.getOrderIndex();
        validateOrderIndex(requestedIndex);
        boolean visible = request != null && Boolean.TRUE.equals(request.getIsVisible());
        String description = normalizeDescription(request == null ? null : request.getDescription());

        CourseSection parent = resolveParentSection(courseCohortId, request);

        SectionSettingsRequestDto settingsRequest = request.getSettings() == null
                ? new SectionSettingsRequestDto() : request.getSettings();
        Map<String, Object> settings = SectionSettingsMapper.toStorage(
                Map.of(CourseSection.VISIBLE_SETTING_KEY, visible), settingsRequest, false);

        CourseSection parentSection = parent;
        List<CourseSection> siblings = courseSectionRepository
                .findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(courseCohortId)
                .stream()
                .filter(candidate -> sameParent(candidate, parentSection))
                .toList();
        int position = requestedIndex == null
                ? siblings.size()
                : Math.min(requestedIndex, siblings.size());
        int orderIndex = position < siblings.size() ? siblings.get(position).getOrderIndex()
                : siblings.isEmpty() ? 0 : siblings.get(siblings.size() - 1).getOrderIndex() + 1;

        List<CourseSection> toSave = new ArrayList<>();
        for (CourseSection sibling : siblings) {
            if (sibling.getOrderIndex() >= orderIndex) {
                sibling.setOrderIndex(sibling.getOrderIndex() + 1);
                sibling.touch(actor);
                toSave.add(sibling);
            }
        }

        CourseSection section = new CourseSection(cohort, title, description, orderIndex);
        if (parent != null) {
            section.setParentSection(parent);
        }
        section.markCreatedBy(actor);
        section.setVisible(visible);
        section.setSettings(settings);
        toSave.add(section);

        courseSectionRepository.saveAll(toSave);
        if (CourseMaterialEvents.hasTheoreticalText(section.getSettings())) {
            courseMaterialEvents.publish(courseMaterialEvents.sectionPublication(section, actor));
        }
        return section;
    }

    /**
     * Retrieves a single active section applying role-based visibility scoping.
     * @param courseSectionId Course Section identifier
     * @return the active section the caller is allowed to see
     */
    @Transactional(readOnly = true)
    public CourseSection getById(UUID courseSectionId) {
        CourseSection section = requireActiveSection(courseSectionId);

        UUID cohortId = section.getCourseCohort().getId();
        UUID userId = currentUserProvider.getUserId();

        if (accessPolicy.isTeacherViewer(cohortId, userId)) {
            return section;
        }
        if (accessPolicy.isStudentViewer(cohortId, userId)) {
            restrictionEvaluator.assertEffectivelyAccessible(section, userId);
            return section;
        }
        throw new ResponseStatusException(
                HttpStatus.FORBIDDEN, "User is not allowed to access this Course Cohort");
    }

    /**
     * Retrieves a single active section without visibility scoping.
     * Only for callers that already authorized a service principal, which has no
     * person identity to evaluate.
     * @param courseSectionId Course Section identifier
     * @return the active section
     */
    @Transactional(readOnly = true)
    public CourseSection getActiveForService(UUID courseSectionId) {
        return requireActiveSection(courseSectionId);
    }

    /**
     * Lists the active sections of a cohort applying role-based scoping.
     * @param courseCohortId Course Cohort identifier
     * @param pageable pagination parameters
     * @return a page of active sections ordered by their position
     */
    @Transactional(readOnly = true)
    public Page<CourseSection> list(UUID courseCohortId, Pageable pageable) {
        accessPolicy.requireActiveCohort(courseCohortId);
        UUID userId = currentUserProvider.getUserId();

        if (accessPolicy.isTeacherViewer(courseCohortId, userId)) {
            return courseSectionRepository
                    .findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(courseCohortId, pageable);
        }
        if (accessPolicy.isStudentViewer(courseCohortId, userId)) {
            List<CourseSection> visible = courseSectionRepository
                    .findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(courseCohortId)
                    .stream()
                    .filter(CourseSection::isVisible)
                    .filter(section -> {
                        SectionAccessDecision decision = restrictionEvaluator
                                .evaluateEffective(section, userId);
                        return decision.allowed() || decision.onUnmet() != RestrictionOnUnmet.HIDDEN;
                    })
                    .toList();
            return paginate(visible, pageable);
        }
        throw new ResponseStatusException(
                HttpStatus.FORBIDDEN, "User is not allowed to access this Course Cohort");
    }

    /**
     * Lists active cohort sections for service principal, including hidden ones.
     * @param courseCohortId Course Cohort identifier
     * @param pageable pagination parameters
     * @return a page of active sections ordered by their position
     */
    @Transactional(readOnly = true)
    public Page<CourseSection> listForService(UUID courseCohortId, Pageable pageable) {
        accessPolicy.requireActiveCohort(courseCohortId);
        List<CourseSection> active = courseSectionRepository
                .findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(courseCohortId);
        return paginate(active, pageable);
    }

    /**
     * Supplies the state that a student UI must render for a listed section.
     * Teaching staff always receive AVAILABLE because restrictions do not
     * constrain their editorial view.
     *
     * @param section section returned by a listing
     * @return AVAILABLE or LOCKED for the current caller
     */
    @Transactional(readOnly = true)
    public SectionAccessStateDto accessStateForCurrentUser(CourseSection section) {
        UUID cohortId = section.getCourseCohort().getId();
        UUID userId = currentUserProvider.getUserId();
        if (accessPolicy.isTeacherViewer(cohortId, userId)) {
            return SectionAccessStateDto.AVAILABLE;
        }
        if (accessPolicy.isStudentViewer(cohortId, userId)) {
            return restrictionEvaluator.evaluateEffective(section, userId).allowed()
                    ? SectionAccessStateDto.AVAILABLE : SectionAccessStateDto.LOCKED;
        }
        throw new ResponseStatusException(
                HttpStatus.FORBIDDEN, "User is not allowed to access this Course Cohort");
    }

    /**
     * Edits the title, description and visibility of a section. Validation runs
     * before any mutation so an invalid payload leaves no partial changes.
     * @param courseSectionId Course Section identifier
     * @param request update request
     * @return the updated section
     */
    @Transactional
    public CourseSection update(UUID courseSectionId, UpdateSectionRequestDto request) {
        CourseSection section = requireActiveSection(courseSectionId);
        UUID actor = currentUserProvider.getUserId();
        accessPolicy.assertCanWrite(section.getCourseCohort().getId(), actor);

        String title = normalizeTitle(request == null ? null : request.getTitle());
        String description = normalizeDescription(request == null ? null : request.getDescription());

        section.setTitle(title);
        section.setDescription(description);
        if (request != null && request.getIsVisible() != null) {
            section.setVisible(request.getIsVisible());
        }
        section.touch(actor);
        return courseSectionRepository.save(section);
    }

    /**
     * Applies the logical delete (baja) of a section and of every subsection
     * nested under it at any depth, so no active child is left without an
     * active parent. Retires any announced content belonging to the removed
     * sections. Activities, progress and audit history are preserved.
     * @param courseSectionId Course Section identifier
     */
    @Transactional
    public void delete(UUID courseSectionId) {
        CourseSection section = requireActiveSection(courseSectionId);
        UUID cohortId = section.getCourseCohort().getId();
        UUID actor = currentUserProvider.getUserId();
        accessPolicy.assertCanWrite(cohortId, actor);

        List<CourseSection> removed = new ArrayList<>();
        removed.add(section);
        removed.addAll(activeDescendants(section.getId(), cohortId));
        retireContents(removed, actor);
        retireSections(removed, actor);
        removed.forEach(removedSection -> removedSection.deactivate(actor));
        courseSectionRepository.saveAll(removed);
    }

    private void retireSections(List<CourseSection> sections, UUID actor) {
        for (CourseSection section : sections) {
            if (CourseMaterialEvents.hasTheoreticalText(section.getSettings())) {
                courseMaterialEvents.retire(
                        courseMaterialEvents.sectionRetirement(section, section.getRevision(), actor));
            }
        }
    }

    private void retireContents(List<CourseSection> sections, UUID actor) {
        List<UUID> sectionIds = sections.stream().map(CourseSection::getId).toList();
        List<CourseContent> contents = courseContentRepository
                .findByCourseSectionIdInOrderByCreatedDatetimeAsc(sectionIds);
        for (CourseContent content : contents) {
            if (content.isReady() && content.isAnnounced()) {
                courseMaterialEvents.retired(content, actor);
            }
        }
    }

    private List<CourseSection> activeDescendants(UUID rootId, UUID cohortId) {
        Map<UUID, List<CourseSection>> childrenByParent = courseSectionRepository
                .findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(cohortId).stream()
                .filter(candidate -> candidate.getParentSection() != null)
                .collect(Collectors.groupingBy(candidate -> candidate.getParentSection().getId()));

        List<CourseSection> descendants = new ArrayList<>();
        Set<UUID> visited = new LinkedHashSet<>(List.of(rootId));
        Deque<UUID> pending = new ArrayDeque<>(List.of(rootId));
        while (!pending.isEmpty()) {
            for (CourseSection child : childrenByParent.getOrDefault(pending.poll(), List.of())) {
                if (visited.add(child.getId())) {
                    descendants.add(child);
                    pending.add(child.getId());
                }
            }
        }
        return descendants;
    }

    /**
     * Persists a new stable order for the complete set of active sections of a
     * cohort atomically, rejecting duplicated, foreign or missing identifiers.
     * @param courseCohortId Course Cohort identifier
     * @param orderedSectionIds the full set of active section IDs, in order
     * @return the reordered active sections
     */
    @Transactional
    public List<CourseSection> reorder(UUID courseCohortId, List<UUID> orderedSectionIds) {
        accessPolicy.requireActiveCohort(courseCohortId);
        UUID actor = currentUserProvider.getUserId();
        accessPolicy.assertCanWrite(courseCohortId, actor);

        Set<UUID> requested = validateReorderIds(orderedSectionIds);
        List<CourseSection> current = courseSectionRepository
                .findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(courseCohortId);
        Map<UUID, CourseSection> byId = new HashMap<>();
        for (CourseSection section : current) {
            byId.put(section.getId(), section);
        }
        if (!byId.keySet().equals(requested)) {
            throw new CourseException(HttpStatus.BAD_REQUEST, CourseErrorCodeDto.COURSE_SECTION_ORDER_INVALID,
                    "The order must contain exactly the full set of active section IDs of the cohort");
        }

        List<CourseSection> reordered = new ArrayList<>(orderedSectionIds.size());
        for (int position = 0; position < orderedSectionIds.size(); position++) {
            CourseSection section = byId.get(orderedSectionIds.get(position));
            section.setOrderIndex(position);
            section.touch(actor);
            reordered.add(section);
        }
        courseSectionRepository.saveAll(reordered);
        return reordered;
    }

    /**
     * Counts the active activities of the given sections in a single query.
     * @param sectionIds section identifiers to count activities for
     * @return active activity count keyed by section id (missing ids count 0)
     */
    @Transactional(readOnly = true)
    public Map<UUID, Long> activeActivityCounts(Collection<UUID> sectionIds) {
        if (sectionIds == null || sectionIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Long> counts = new HashMap<>();
        for (Object[] row : courseSectionRepository.countActiveActivitiesBySectionIds(sectionIds)) {
            counts.put(UUID.fromString(row[0].toString()), ((Number) row[1]).longValue());
        }
        return counts;
    }

    /**
     * Persists editorial settings using the same authorization as section edition.
     * @param courseSectionId section identifier
     * @param request complete or partial editorial document
     * @param ifMatch quoted revision obtained on read
     * @param partial true to merge, false to replace with defaults for omissions
     * @return flushed section, including its new optimistic revision
     */
    @Transactional
    public CourseSection writeSettings(UUID courseSectionId, SectionSettingsRequestDto request,
                                       String ifMatch, boolean partial) {
        CourseSection section = requireActiveSection(courseSectionId);
        UUID actor = currentUserProvider.getUserId();
        accessPolicy.assertCanWrite(section.getCourseCohort().getId(), actor);
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new ResponseStatusException(HttpStatus.PRECONDITION_REQUIRED,
                    "If-Match is required; reload section settings before editing");
        }
        if (!ifMatch.matches("\"[0-9]+\"")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "If-Match must contain one quoted decimal section revision");
        }
        if (!ifMatch.equals("\"" + section.getRevision() + "\"")) {
            throw new CourseException(HttpStatus.CONFLICT, CourseErrorCodeDto.COURSE_SECTION_CONCURRENT_MODIFICATION,
                    "Section was modified; reload settings and apply your changes again");
        }
        long previousRevision = section.getRevision();
        Map<String, Object> previousSettings = section.getSettings();
        boolean previouslyHadText = CourseMaterialEvents.hasTheoreticalText(previousSettings);

        section.setSettings(SectionSettingsMapper.toStorage(section.getSettings(), request, partial));
        section.touch(actor);
        // Flush now: return the new @Version and surface racing writes before responding.
        CourseSection saved = courseSectionRepository.saveAndFlush(section);

        boolean nowHasText = CourseMaterialEvents.hasTheoreticalText(saved.getSettings());
        boolean contentChanged = !CourseMaterialEvents.theoreticalContentEquals(previousSettings, saved.getSettings());
        dispatchSectionSettingsEvents(saved, previousRevision, previouslyHadText, nowHasText, contentChanged, actor);
        return saved;
    }

    private void dispatchSectionSettingsEvents(CourseSection section, long previousRevision,
                                               boolean previouslyHadText, boolean nowHasText,
                                               boolean contentChanged, UUID actor) {
        if (previouslyHadText && nowHasText) {
            if (contentChanged) {
                courseMaterialEvents.replaced(
                        courseMaterialEvents.sectionRetirement(section, previousRevision, actor),
                        courseMaterialEvents.sectionPublication(section, actor));
            }
        } else if (!previouslyHadText && nowHasText) {
            courseMaterialEvents.publish(courseMaterialEvents.sectionPublication(section, actor));
        } else if (previouslyHadText && !nowHasText) {
            courseMaterialEvents.retire(
                    courseMaterialEvents.sectionRetirement(section, previousRevision, actor));
        }
    }

    private CourseSection requireActiveSection(UUID courseSectionId) {
        return courseSectionRepository.findByIdAndActiveTrue(courseSectionId)
                .orElseThrow(() -> new CourseException(HttpStatus.NOT_FOUND,
                        CourseErrorCodeDto.COURSE_SECTION_NOT_FOUND, SECTION_NOT_FOUND));
    }

    private CourseSection resolveParentSection(UUID courseCohortId, CreateSectionRequestDto request) {
        if (request == null || request.getParentSectionId() == null) {
            return null;
        }

        CourseSection parent = requireActiveSection(request.getParentSectionId());
        if (!courseCohortId.equals(parent.getCourseCohort().getId())) {
            throw new CourseException(HttpStatus.NOT_FOUND, CourseErrorCodeDto.COURSE_SECTION_NOT_FOUND, SECTION_NOT_FOUND);
        }
        int depth = 1;
        CourseSection ancestor = parent;
        while (ancestor.getParentSection() != null) {
            depth++;
            ancestor = ancestor.getParentSection();
        }
        if (depth > MAX_NESTING_LEVEL) {
            throw new CourseException(HttpStatus.BAD_REQUEST, CourseErrorCodeDto.COURSE_SECTION_NESTING_NOT_ALLOWED,
                    Map.of("max", MAX_NESTING_LEVEL),
                    "Subsections can only be nested up to " + MAX_NESTING_LEVEL + " levels");
        }
        return parent;
    }

    private boolean sameParent(CourseSection candidate, CourseSection parent) {
        if (parent == null) {
            return candidate.getParentSection() == null;
        }
        return candidate.getParentSection() != null
                && parent.getId().equals(candidate.getParentSection().getId());
    }

    private Set<UUID> validateReorderIds(List<UUID> orderedSectionIds) {
        if (orderedSectionIds == null || orderedSectionIds.isEmpty()) {
            throw new CourseException(HttpStatus.BAD_REQUEST, CourseErrorCodeDto.COURSE_SECTION_ORDER_INVALID,
                    "The ordered section IDs must not be empty");
        }
        Set<UUID> requested = new LinkedHashSet<>(orderedSectionIds);
        if (requested.size() != orderedSectionIds.size()) {
            throw new CourseException(HttpStatus.BAD_REQUEST, CourseErrorCodeDto.COURSE_SECTION_ORDER_INVALID,
                    "The ordered section IDs must not contain duplicates");
        }
        return requested;
    }

    private String normalizeTitle(String rawTitle) {
        String title = rawTitle == null ? "" : rawTitle.trim();
        if (title.isEmpty() || title.length() > CourseSection.MAX_TITLE_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Title must not be blank and must be at most "
                            + CourseSection.MAX_TITLE_LENGTH + " characters");
        }
        return title;
    }

    private String normalizeDescription(String rawDescription) {
        if (rawDescription == null) {
            return null;
        }
        String description = rawDescription.trim();
        return description.isEmpty() ? null : description;
    }

    private void validateOrderIndex(Integer orderIndex) {
        if (orderIndex != null && orderIndex < 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "orderIndex must be greater than or equal to 0");
        }
    }

    private Page<CourseSection> paginate(List<CourseSection> sections, Pageable pageable) {
        return InMemoryPagination.paginate(sections, pageable);
    }
}
