package ar.edu.utn.frc.tup.p4.services.restrictions;

import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.entities.CohortGroup;
import ar.edu.utn.frc.tup.p4.entities.ContentRestrictionCondition;
import ar.edu.utn.frc.tup.p4.entities.ContentRestrictionSet;
import ar.edu.utn.frc.tup.p4.entities.CourseActivity;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.entities.RestrictionConditionType;
import ar.edu.utn.frc.tup.p4.repositories.CohortGroupRepository;
import ar.edu.utn.frc.tup.p4.repositories.ContentRestrictionSetRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseActivityRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseSectionRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.SectionAccessPolicy;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseSectionAvailabilityChanged;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Business operations for Moodle-style section restriction configuration. */
@Service
@SuppressWarnings({"PMD.GodClass", "PMD.CognitiveComplexity", "PMD.AvoidInstantiatingObjectsInLoops", "PMD.CommentSize"})
public class SectionRestrictionService {

    /** Maximum number of active conditions owned by one content element. */
    public static final int MAX_CONDITIONS = 10;

    /** Generic section-not-found message. */
    private static final String SECTION_NOT_FOUND = "Course Section not found";

    /** Generic activity-not-found message. */
    private static final String ACTIVITY_NOT_FOUND = "Course Activity not found";

    /** Service scope that authorizes reading section restrictions. */
    private static final String SECTIONS_READ_SCOPE = "course.sections.read";

    /** Service scope that authorizes reading restriction configuration. */
    private static final String RESTRICTIONS_READ_SCOPE = "course.restrictions.read";

    /** Prefix for identifiable configuration validation errors. */
    private static final String INVALID_CONFIGURATION = "Invalid restriction configuration: ";

    /**
     * Maximum number of parent levels walked while resolving an ancestor
     * chain. The domain allows one nesting level (root plus subsection), so
     * this cap sits far above any legitimate depth while still stopping a
     * corrupted cyclic parent chain from looping forever.
     */
    private static final int MAX_ANCESTOR_DEPTH = 10;

    /** Section persistence. */
    private final CourseSectionRepository courseSectionRepository;

    /** Restriction aggregate persistence. */
    private final ContentRestrictionSetRepository restrictionSetRepository;

    /** Cohort groups used by GROUP conditions. */
    private final CohortGroupRepository cohortGroupRepository;

    /** Activity persistence used to validate activity identifiers. */
    private final CourseActivityRepository courseActivityRepository;

    /** Shared cohort authorization policy. */
    private final SectionAccessPolicy accessPolicy;

    /** Authenticated identity supplier. */
    private final CurrentUserProvider currentUserProvider;

    /** Domain event publisher used to announce section availability changes. */
    private final ApplicationEventPublisher eventPublisher;

    /**
     * @param sectionRepository section persistence
     * @param setRepository restriction persistence
     * @param groupRepository cohort-group persistence
     * @param activityRepository activity persistence
     * @param sectionAccessPolicy shared cohort authorization
     * @param userProvider authenticated identity supplier
     */
    public SectionRestrictionService(CourseSectionRepository sectionRepository,
                                     ContentRestrictionSetRepository setRepository,
                                     CohortGroupRepository groupRepository,
                                     CourseActivityRepository activityRepository,
                                     SectionAccessPolicy sectionAccessPolicy,
                                     CurrentUserProvider userProvider) {
        this(sectionRepository, setRepository, groupRepository, activityRepository,
                sectionAccessPolicy, userProvider, null);
    }

    /**
     * @param sectionRepository section persistence
     * @param setRepository restriction persistence
     * @param groupRepository cohort-group persistence
     * @param activityRepository activity persistence
     * @param sectionAccessPolicy shared cohort authorization
     * @param userProvider authenticated identity supplier
     * @param publisher domain event publisher
     */
    @Autowired
    public SectionRestrictionService(CourseSectionRepository sectionRepository,
                                     ContentRestrictionSetRepository setRepository,
                                     CohortGroupRepository groupRepository,
                                     CourseActivityRepository activityRepository,
                                     SectionAccessPolicy sectionAccessPolicy,
                                     CurrentUserProvider userProvider,
                                     ApplicationEventPublisher publisher) {
        this.courseSectionRepository = sectionRepository;
        this.restrictionSetRepository = setRepository;
        this.cohortGroupRepository = groupRepository;
        this.courseActivityRepository = activityRepository;
        this.accessPolicy = sectionAccessPolicy;
        this.currentUserProvider = userProvider;
        this.eventPublisher = publisher;
    }

    /**
     * Retrieves an active section's configuration for authorized teaching staff.
     *
     * @param courseSectionId target section identifier
     * @return persisted configuration or the unrestricted default
     */
    @Transactional(readOnly = true)
    public ContentRestrictionSet get(UUID courseSectionId) {
        CourseSection section = requireActiveSection(courseSectionId);
        if (currentUserProvider.hasAuthority(SECTIONS_READ_SCOPE)
                || currentUserProvider.hasAuthority(RESTRICTIONS_READ_SCOPE)) {
            return restrictionSetRepository.findByCourseSectionIdAndActiveTrue(courseSectionId)
                    .orElseGet(() -> new ContentRestrictionSet(section, null));
        }
        UUID actor = currentUserProvider.getUserId();
        UUID cohortId = section.getCourseCohort().getId();
        if (!accessPolicy.isTeacherViewer(cohortId, actor)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "User is not allowed to inspect restrictions");
        }
        return restrictionSetRepository.findByCourseSectionIdAndActiveTrue(courseSectionId)
                .orElseGet(() -> new ContentRestrictionSet(section, actor));
    }

    /**
     * Retrieves an active activity's configuration for a service caller.
     * Evaluation is performed by Roadmap; this service only exposes it.
     *
     * @param courseActivityId target activity identifier
     * @return persisted configuration or the unrestricted default
     */
    @Transactional(readOnly = true)
    public ContentRestrictionSet getForActivity(UUID courseActivityId) {
        CourseActivity activity = courseActivityRepository.findByIdAndActiveTrue(courseActivityId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, ACTIVITY_NOT_FOUND));
        return restrictionSetRepository.findByCourseActivityIdAndActiveTrue(courseActivityId)
                .orElseGet(() -> new ContentRestrictionSet(activity, null));
    }

    /**
     * Retrieves a section's configuration together with every ancestor's
     * own configuration. The walk is bounded by a visited set and a depth
     * cap, so a cyclic parent chain returns each level at most once.
     *
     * @param courseSectionId target section identifier
     * @return own configuration first, then each ancestor's, up to the root
     */
    @Transactional(readOnly = true)
    public List<ContentRestrictionSet> getEffective(UUID courseSectionId) {
        CourseSection section = requireActiveSection(courseSectionId);
        if (!currentUserProvider.hasAuthority(SECTIONS_READ_SCOPE)
                && !currentUserProvider.hasAuthority(RESTRICTIONS_READ_SCOPE)
                && !accessPolicy.isTeacherViewer(
                        section.getCourseCohort().getId(), currentUserProvider.getUserId())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "User is not allowed to inspect restrictions");
        }
        List<ContentRestrictionSet> chain = new ArrayList<>();
        Set<UUID> visited = new HashSet<>();
        CourseSection current = section;
        while (current != null
                && visited.size() < MAX_ANCESTOR_DEPTH
                && visited.add(current.getId())) {
            CourseSection level = current;
            chain.add(restrictionSetRepository
                    .findByCourseSectionIdAndActiveTrue(level.getId())
                    .orElseGet(() -> new ContentRestrictionSet(level, null)));
            current = current.getParentSection();
        }
        return chain;
    }

    /**
     * Lists every active restriction set of a cohort, for both its sections
     * and its activities, in a single read-only call for teaching staff and
     * service callers.
     *
     * @param courseCohortId cohort identifier
     * @return active restriction sets owned by the cohort
     */
    @Transactional(readOnly = true)
    public List<ContentRestrictionSet> getAllForCohort(UUID courseCohortId) {
        accessPolicy.requireActiveCohort(courseCohortId);
        if (currentUserProvider.hasAuthority(SECTIONS_READ_SCOPE)
                || currentUserProvider.hasAuthority(RESTRICTIONS_READ_SCOPE)) {
            return restrictionSetRepository.findByCourseCohortIdAndActiveTrue(courseCohortId);
        }
        UUID actor = currentUserProvider.getUserId();
        if (!accessPolicy.isTeacherViewer(courseCohortId, actor)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "User is not allowed to inspect restrictions");
        }
        return restrictionSetRepository.findByCourseCohortIdAndActiveTrue(courseCohortId);
    }

    /**
     * Atomically replaces every active condition owned by a section.
     * Validation completes before the aggregate is mutated.
     *
     * @param courseSectionId target section identifier
     * @param command complete replacement configuration
     * @return persisted aggregate
     */
    @Transactional
    public ContentRestrictionSet replace(UUID courseSectionId,
                                         RestrictionConfigurationCommand command) {
        CourseSection section = requireActiveSection(courseSectionId);
        UUID actor = currentUserProvider.getUserId();
        UUID cohortId = section.getCourseCohort().getId();
        accessPolicy.assertCanWrite(cohortId, actor);

        ValidatedConfiguration validated = validate(command, section);
        ContentRestrictionSet restrictionSet = restrictionSetRepository
                .findByCourseSectionIdAndActiveTrue(courseSectionId)
                .orElseGet(() -> new ContentRestrictionSet(section, actor));

        Optional<ContentRestrictionCondition> oldDateCond = restrictionSet.getActiveConditions().stream()
                .filter(c -> c.getType() == RestrictionConditionType.DATE)
                .findFirst();
        Instant oldFrom = oldDateCond.map(ContentRestrictionCondition::getAvailableFrom)
                .map(OffsetDateTime::toInstant).orElse(null);
        Instant oldUntil = oldDateCond.map(ContentRestrictionCondition::getAvailableUntil)
                .map(OffsetDateTime::toInstant).orElse(null);

        Optional<RestrictionConditionCommand> newDateCond = command.conditions().stream()
                .filter(c -> c.type() == RestrictionConditionType.DATE)
                .findFirst();
        Instant newFrom = newDateCond.map(RestrictionConditionCommand::from)
                .map(OffsetDateTime::toInstant).orElse(null);
        Instant newUntil = newDateCond.map(RestrictionConditionCommand::until)
                .map(OffsetDateTime::toInstant).orElse(null);

        boolean dateChanged = !Objects.equals(oldFrom, newFrom) || !Objects.equals(oldUntil, newUntil);

        ContentRestrictionSet saved = persist(restrictionSet, command, validated, actor);
        if (dateChanged && eventPublisher != null) {
            eventPublisher.publishEvent(new CourseSectionAvailabilityChanged(
                    cohortId, courseSectionId, newFrom, newUntil, Instant.now()));
        }
        return saved;
    }

    /**
     * Atomically replaces every active condition owned by an activity.
     * Cohort writers only; an activity cannot require its own section.
     *
     * @param courseActivityId target activity identifier
     * @param command complete replacement configuration
     * @return persisted aggregate
     */
    @Transactional
    public ContentRestrictionSet replaceForActivity(UUID courseActivityId,
                                                    RestrictionConfigurationCommand command) {
        CourseActivity activity = courseActivityRepository.findByIdAndActiveTrue(courseActivityId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, ACTIVITY_NOT_FOUND));
        UUID actor = currentUserProvider.getUserId();
        CourseSection activitySection = activity.getCourseSection();
        UUID cohortId = activitySection.getCourseCohort().getId();
        accessPolicy.assertCanWrite(cohortId, actor);

        ValidatedConfiguration validated = validateForCohort(command, cohortId);
        if (validated.sectionsById().containsKey(activitySection.getId())) {
            throw invalid("an activity cannot require its own section");
        }
        ContentRestrictionSet restrictionSet = restrictionSetRepository
                .findByCourseActivityIdAndActiveTrue(courseActivityId)
                .orElseGet(() -> new ContentRestrictionSet(activity, actor));
        return persist(restrictionSet, command, validated, actor);
    }

    private ContentRestrictionSet persist(ContentRestrictionSet restrictionSet,
                                          RestrictionConfigurationCommand command,
                                          ValidatedConfiguration validated,
                                          UUID actor) {
        restrictionSet.configure(command.operator(), command.onUnmet(), actor);
        restrictionSet.deactivateCurrentConditions(actor);
        restrictionSetRepository.saveAndFlush(restrictionSet);

        for (int position = 0; position < command.conditions().size(); position++) {
            RestrictionConditionCommand condition = command.conditions().get(position);
            restrictionSet.addCondition(toEntity(
                    condition, validated.groupsById(), validated.sectionsById(), position, actor));
        }
        return restrictionSetRepository.save(restrictionSet);
    }

    private ValidatedConfiguration validate(RestrictionConfigurationCommand command,
                                            CourseSection targetSection) {
        ValidatedConfiguration validated = validateForCohort(
                command, targetSection.getCourseCohort().getId());
        UUID targetSectionId = targetSection.getId();
        if (validated.sectionsById().containsKey(targetSectionId)) {
            throw invalid("a section cannot require itself");
        }
        validateNoCycles(targetSectionId,
                targetSection.getCourseCohort().getId(), validated.sectionsById().keySet());
        return validated;
    }

    private ValidatedConfiguration validateForCohort(RestrictionConfigurationCommand command,
                                                     UUID cohortId) {
        if (command == null || command.operator() == null || command.onUnmet() == null
                || command.conditions() == null) {
            throw invalid("operator, onUnmet and conditions are required");
        }
        if (command.conditions().size() > MAX_CONDITIONS) {
            throw invalid("at most " + MAX_CONDITIONS + " conditions are allowed");
        }

        Set<UUID> groupIds = new LinkedHashSet<>();
        Set<UUID> sectionIds = new LinkedHashSet<>();
        for (RestrictionConditionCommand condition : command.conditions()) {
            validateConditionShape(condition, groupIds, sectionIds);
        }
        Map<UUID, CohortGroup> groups = loadAndValidateGroups(groupIds, cohortId);
        Map<UUID, CourseSection> sections = loadAndValidateSections(sectionIds, cohortId);
        return new ValidatedConfiguration(groups, sections);
    }

    private void validateConditionShape(RestrictionConditionCommand condition,
                                        Collection<UUID> groupIds,
                                        Collection<UUID> sectionIds) {
        if (condition == null || condition.type() == null) {
            throw invalid("every condition requires a type");
        }
        if (condition.type() == RestrictionConditionType.DATE) {
            if (condition.cohortGroupId() != null || condition.requiredSectionId() != null) {
                throw invalid("DATE does not accept cohortGroupId or requiredSectionId");
            }
            if (condition.from() == null && condition.until() == null) {
                throw invalid("DATE requires from, until or both");
            }
            if (condition.from() != null && condition.until() != null
                    && !condition.from().isBefore(condition.until())) {
                throw invalid("DATE from must be before until");
            }
            return;
        }
        if (condition.type() == RestrictionConditionType.GROUP) {
            if (condition.cohortGroupId() == null) {
                throw invalid("GROUP requires cohortGroupId");
            }
            if (condition.from() != null || condition.until() != null
                    || condition.requiredSectionId() != null) {
                throw invalid("GROUP only accepts cohortGroupId");
            }
            if (!groupIds.add(condition.cohortGroupId())) {
                throw invalid("duplicate GROUP condition for the same cohort group");
            }
            return;
        }
        if (condition.requiredSectionId() == null) {
            throw invalid("SECTION_COMPLETED requires requiredSectionId");
        }
        if (condition.from() != null || condition.until() != null
                || condition.cohortGroupId() != null) {
            throw invalid("SECTION_COMPLETED only accepts requiredSectionId");
        }
        sectionIds.add(condition.requiredSectionId());
    }

    private Map<UUID, CourseSection> loadAndValidateSections(Collection<UUID> sectionIds,
                                                              UUID cohortId) {
        if (sectionIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, CourseSection> sections = new LinkedHashMap<>();
        for (CourseSection section : courseSectionRepository.findAllById(sectionIds)) {
            if (section.isActive() && section.getCourseCohort() != null
                    && cohortId.equals(section.getCourseCohort().getId())) {
                sections.put(section.getId(), section);
            }
        }
        for (UUID sectionId : sectionIds) {
            if (!sections.containsKey(sectionId)) {
                throw invalid("SECTION_COMPLETED must reference an active section of the same cohort");
            }
        }
        return sections;
    }

    private void validateNoCycles(UUID targetSectionId, UUID cohortId,
                                  Collection<UUID> proposedRequirements) {
        Map<UUID, Set<UUID>> dependencies = new HashMap<>();
        for (ContentRestrictionSet set : restrictionSetRepository
                .findByCourseSectionCourseCohortIdAndActiveTrue(cohortId)) {
            UUID sectionId = set.getCourseSection().getId();
            if (sectionId.equals(targetSectionId)) {
                continue;
            }
            for (ContentRestrictionCondition condition : set.getActiveConditions()) {
                if (condition.getType() == RestrictionConditionType.SECTION_COMPLETED) {
                    dependencies.computeIfAbsent(sectionId, ignored -> new HashSet<>())
                            .add(condition.getRequiredSection().getId());
                }
            }
        }
        dependencies.put(targetSectionId, new HashSet<>(proposedRequirements));
        if (hasCycle(targetSectionId, dependencies, new HashSet<>(), new HashSet<>())) {
            throw new CourseException(HttpStatus.BAD_REQUEST, CourseErrorCodeDto.COURSE_SECTION_RESTRICTION_CYCLE,
                    INVALID_CONFIGURATION + "SECTION_COMPLETED dependencies cannot form a cycle");
        }
    }

    private boolean hasCycle(UUID sectionId, Map<UUID, Set<UUID>> dependencies,
                             Set<UUID> visiting, Set<UUID> visited) {
        if (!visiting.add(sectionId)) {
            return true;
        }
        if (visited.contains(sectionId)) {
            visiting.remove(sectionId);
            return false;
        }
        for (UUID requiredId : dependencies.getOrDefault(sectionId, Set.of())) {
            if (hasCycle(requiredId, dependencies, visiting, visited)) {
                return true;
            }
        }
        visiting.remove(sectionId);
        visited.add(sectionId);
        return false;
    }

    private Map<UUID, CohortGroup> loadAndValidateGroups(Collection<UUID> groupIds,
                                                         UUID cohortId) {
        if (groupIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, CohortGroup> groups = new LinkedHashMap<>();
        for (CohortGroup group : cohortGroupRepository.findAllByIdInAndActiveTrue(groupIds)) {
            groups.put(group.getId(), group);
        }
        for (UUID groupId : groupIds) {
            CohortGroup group = groups.get(groupId);
            if (group == null || group.getCourseCohort() == null
                    || !cohortId.equals(group.getCourseCohort().getId())) {
                throw invalid("GROUP must reference an active group of the section cohort");
            }
        }
        return groups;
    }

    private ContentRestrictionCondition toEntity(RestrictionConditionCommand condition,
                                                  Map<UUID, CohortGroup> groups,
                                                  Map<UUID, CourseSection> sections,
                                                  int position, UUID actor) {
        if (condition.type() == RestrictionConditionType.DATE) {
            return ContentRestrictionCondition.date(
                    condition.from(), condition.until(), position, actor);
        }
        if (condition.type() == RestrictionConditionType.GROUP) {
            return ContentRestrictionCondition.group(
                    groups.get(condition.cohortGroupId()), position, actor);
        }
        return ContentRestrictionCondition.sectionCompleted(
                sections.get(condition.requiredSectionId()), position, actor);
    }

    private CourseSection requireActiveSection(UUID courseSectionId) {
        return courseSectionRepository.findByIdAndActiveTrue(courseSectionId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, SECTION_NOT_FOUND));
    }

    private ResponseStatusException invalid(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST,
                INVALID_CONFIGURATION + reason);
    }

    private record ValidatedConfiguration(Map<UUID, CohortGroup> groupsById,
                                          Map<UUID, CourseSection> sectionsById) {
    }
}
