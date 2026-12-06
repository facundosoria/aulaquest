package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.dtos.CloneCourseCohortRequestDto;
import ar.edu.utn.frc.tup.p4.entities.ContentRestrictionCondition;
import ar.edu.utn.frc.tup.p4.entities.ContentRestrictionSet;
import ar.edu.utn.frc.tup.p4.entities.CourseActivity;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.CourseContentType;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.entities.ExternalLink;
import ar.edu.utn.frc.tup.p4.entities.StoredFileInfo;
import ar.edu.utn.frc.tup.p4.entities.RestrictionConditionType;
import ar.edu.utn.frc.tup.p4.repositories.ContentRestrictionSetRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseActivityRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseSectionRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepository;
import ar.edu.utn.frc.tup.p4.security.AgentContext;
import ar.edu.utn.frc.tup.p4.services.content.CourseMaterialEvents;
import ar.edu.utn.frc.tup.p4.services.content.InteractiveHtmlPermission;
import ar.edu.utn.frc.tup.p4.services.storage.ObjectStorageService;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Helper to clone course sections, activities and restrictions.
 */
@Component
public final class CourseCohortContentCloner {

    /** Course Section persistence repository. */
    private final CourseSectionRepository sectionRepository;

    /** Course Activity persistence repository. */
    private final CourseActivityRepository activityRepository;

    /** Content Restriction Set repository. */
    private final ContentRestrictionSetRepository restrictionSetRepository;
    /** Course material persistence repository. */
    private final CourseContentRepository contentRepository;
    /** Storage operations used to copy and clean up file objects. */
    private final ObjectStorageService storage;
    /** Publishes material lifecycle events. */
    private final CourseMaterialEvents materialEvents;
    /** Checks the catalog permission for interactive HTML. */
    private final InteractiveHtmlPermission interactiveHtmlPermission;

    // Wires all required cloning collaborators.
    CourseCohortContentCloner(CourseSectionRepository secRepo,
                                     CourseActivityRepository actRepo,
                                     ContentRestrictionSetRepository restRepo,
                                     CourseContentRepository contentRepo,
                                     ObjectStorageService objectStorage,
                                     CourseMaterialEvents events,
                                     InteractiveHtmlPermission htmlPermission) {
        this.sectionRepository = secRepo;
        this.activityRepository = actRepo;
        this.restrictionSetRepository = restRepo;
        this.contentRepository = contentRepo;
        this.storage = objectStorage;
        this.materialEvents = events;
        this.interactiveHtmlPermission = htmlPermission;
    }

    // Returns origin-to-clone IDs for sections and materials that were persisted.
    CloneMappings cloneContent(CourseCohort origin, CourseCohort target,
                             CloneCourseCohortRequestDto request, UUID actingUserId) {
        boolean inheritSections = request.getInheritSections() == null
                || Boolean.TRUE.equals(request.getInheritSections());
        if (!inheritSections) {
            return CloneMappings.empty();
        }

        boolean inheritRestrictions = request.getInheritRestrictions() == null
                || Boolean.TRUE.equals(request.getInheritRestrictions());

        List<CourseSection> originSections = sectionRepository
                .findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(origin.getId());
        Map<UUID, CourseSection> clonedSections = new HashMap<>();
        CloneTracking tracking = new CloneTracking(new ArrayList<>(), new HashMap<>());
        boolean transactionActive = TransactionSynchronizationManager.isSynchronizationActive();
        if (transactionActive) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status != STATUS_COMMITTED) {
                        tracking.copiedKeys().forEach(storage::deleteQuietly);
                    }
                }
            });
        }

        try {
            cloneTopLevelSections(originSections, clonedSections, target, actingUserId);
            cloneSubsections(originSections, clonedSections, target, actingUserId);
            cloneSectionDetails(originSections, clonedSections, target, actingUserId,
                    new SectionCloneOptions(inheritRestrictions, request, tracking));
            Map<UUID, UUID> sectionIds = new HashMap<>();
            clonedSections.forEach((originId, clone) -> sectionIds.put(originId, clone.getId()));
            return new CloneMappings(sectionIds, tracking.materialIds());
        } catch (RuntimeException failure) {
            if (!transactionActive) {
                tracking.copiedKeys().forEach(storage::deleteQuietly);
            }
            throw failure;
        }
    }

    private void cloneTopLevelSections(List<CourseSection> originSections,
                                       Map<UUID, CourseSection> clonedSections,
                                       CourseCohort target, UUID actingUserId) {
        for (CourseSection originSection : originSections) {
            if (originSection.getParentSection() == null) {
                clonedSections.put(originSection.getId(),
                        cloneSingleSection(originSection, target, null, actingUserId));
            }
        }
    }

    private void cloneSectionDetails(List<CourseSection> originSections,
                                     Map<UUID, CourseSection> clonedSections,
                                     CourseCohort target, UUID actingUserId,
                                     SectionCloneOptions options) {
        boolean inheritMaterials = options.request().getInheritMaterials() == null
                || Boolean.TRUE.equals(options.request().getInheritMaterials());
        for (CourseSection originSection : originSections) {
            CourseSection targetSection = clonedSections.get(originSection.getId());
            if (options.inheritRestrictions()) {
                cloneSectionRestrictions(originSection, targetSection, actingUserId);
            }
            cloneSectionActivities(originSection, targetSection, actingUserId);
            if (inheritMaterials) {
                cloneSectionMaterials(originSection, targetSection, target, actingUserId,
                        options.tracking());
            }
        }
    }

    /** Carries the request-specific options used while cloning section details.
     * @param inheritRestrictions whether section restrictions should be copied
     * @param request clone request providing inheritance options
     * @param tracking copied object keys and material ID mappings
     */
    private record SectionCloneOptions(boolean inheritRestrictions,
                                       CloneCourseCohortRequestDto request,
                                       CloneTracking tracking) { }

    private void cloneSectionMaterials(CourseSection originSection, CourseSection targetSection,
                                       CourseCohort target, UUID actingUserId,
                                       CloneTracking tracking) {
        List<CourseContent> contents = contentRepository
                .findByCourseSectionIdInOrderByCreatedDatetimeAsc(List.of(originSection.getId()));
        StoredFileInfoFactory fileInfoFactory = new StoredFileInfoFactory();
        ExternalLinkFactory externalLinkFactory = new ExternalLinkFactory();
        for (CourseContent source : contents) {
            if (!source.isReady()) {
                continue;
            }
            if (source.getType() == CourseContentType.HTML_INTERACTIVE) {
                interactiveHtmlPermission.require();
            }
            CourseContent clone;
            if (source.isFile()) {
                String extension = extension(source.getObjectKey());
                String key = "cohorts/" + target.getId() + "/" + UUID.randomUUID() + extension;
                storage.copy(source.getObjectKey(), key);
                tracking.copiedKeys().add(key);
                clone = CourseContent.readyFile(target, targetSection, source.getTitle(),
                        fileInfoFactory.create(key, source), source.getContentHash(), actingUserId,
                        source.getType());
            } else if (source.isGithubRepository()) {
                continue;
            } else {
                clone = CourseContent.external(target, targetSection, source.getTitle(),
                        externalLinkFactory.create(source), actingUserId,
                        source.getTranscriptUrl());
            }
            clone.preserveMaterialVersionFrom(source);
            clone.preserveDescriptionFrom(source);
            CourseContent saved = contentRepository.save(clone);
            tracking.materialIds().put(source.getId(), saved.getId());
            materialEvents.published(saved);
        }
    }

    /** Creates copied file metadata for cloned content. */
    private static final class StoredFileInfoFactory {
        private StoredFileInfo create(String key, CourseContent source) {
            return new StoredFileInfo(key, source.getOriginalName(), source.getContentType(), source.getSizeBytes());
        }
    }

    /** Creates external-link metadata for cloned content. */
    private static final class ExternalLinkFactory {
        private ExternalLink create(CourseContent source) {
            return new ExternalLink(source.getType(), source.getExternalUrl());
        }
    }

    /**
     * Maps source sections and materials to the entities created in a clone.
     * @param sectionIdMap source section IDs to cloned IDs
     * @param materialIdMap source material IDs to cloned IDs
     */
    public record CloneMappings(Map<UUID, UUID> sectionIdMap, Map<UUID, UUID> materialIdMap) {
        /**
         * Returns empty mappings when sections are not inherited.
         * @return empty mappings
         */
        public static CloneMappings empty() {
            return new CloneMappings(Map.of(), Map.of());
        }
    }

    /**
     * Tracks copied objects for rollback and material IDs for the response.
     * @param copiedKeys Garage keys copied during this clone
     * @param materialIds origin material IDs mapped to cloned IDs
     */
    private record CloneTracking(List<String> copiedKeys, Map<UUID, UUID> materialIds) { }

    private static String extension(String key) {
        if (key == null) {
            return "";
        }
        int slash = key.lastIndexOf('/');
        int dot = key.lastIndexOf('.');
        return dot > slash ? key.substring(dot) : "";
    }

    /**
     * Clones the subsections once their parent has been cloned, level by level.
     * @param originSections sections of the origin cohort
     * @param clonedSections clones by origin id; the clones made here are added
     * @param target cloned target cohort
     * @param actingUserId user performing the clone
     */
    private void cloneSubsections(List<CourseSection> originSections,
                                  Map<UUID, CourseSection> clonedSections,
                                  CourseCohort target,
                                  UUID actingUserId) {
        List<CourseSection> pendingSubsections = new ArrayList<>();
        for (CourseSection originSection : originSections) {
            if (originSection.getParentSection() != null) {
                pendingSubsections.add(originSection);
            }
        }
        boolean progressed = true;
        while (!pendingSubsections.isEmpty() && progressed) {
            progressed = false;
            Iterator<CourseSection> it = pendingSubsections.iterator();
            while (it.hasNext()) {
                CourseSection candidate = it.next();
                CourseSection parent = clonedSections.get(candidate.getParentSection().getId());
                if (parent != null) {
                    clonedSections.put(candidate.getId(),
                            cloneSingleSection(candidate, target, parent, actingUserId));
                    it.remove();
                    progressed = true;
                }
            }
        }
    }

    private CourseSection cloneSingleSection(CourseSection originSection,
                                             CourseCohort target,
                                             CourseSection parent,
                                             UUID actingUserId) {
        CourseSection newSection = buildSection(originSection, target, actingUserId);
        newSection.setParentSection(parent);
        return sectionRepository.save(newSection);
    }

    private CourseSection buildSection(CourseSection originSection,
                                       CourseCohort target,
                                       UUID actingUserId) {
        CourseSection newSection = new CourseSection(
                target,
                originSection.getTitle(),
                originSection.getDescription(),
                originSection.getOrderIndex()
        );
        if (originSection.getSettings() != null) {
            newSection.setSettings(new HashMap<>(originSection.getSettings()));
        }
        // Agents do not copy student visibility; the professor sets it in the UI.
        if (AgentContext.isAgent()) {
            newSection.setVisible(false);
        }
        newSection.setCreatedUser(actingUserId);
        newSection.setLastUpdatedUser(actingUserId);
        return newSection;
    }

    @SuppressWarnings("PMD.CognitiveComplexity")
    private void cloneSectionRestrictions(CourseSection originSection,
                                          CourseSection targetSection,
                                          UUID actingUserId) {
        restrictionSetRepository.findByCourseSectionIdAndActiveTrue(originSection.getId())
                .ifPresent(originSet -> {
                    ContentRestrictionSet newSet = new ContentRestrictionSet(targetSection, actingUserId);
                    newSet.setOperator(originSet.getOperator());
                    newSet.setOnUnmet(originSet.getOnUnmet());
                    ContentRestrictionCondition clonedDateCond = null;
                    if (originSet.getConditions() != null) {
                        for (ContentRestrictionCondition cond : originSet.getConditions()) {
                            if (cond.isActive() && cond.getType() == RestrictionConditionType.DATE) {
                                clonedDateCond = buildDateCondition(cond, actingUserId);
                                newSet.addCondition(clonedDateCond);
                            }
                        }
                    }
                    restrictionSetRepository.save(newSet);
                    if (clonedDateCond != null && materialEvents != null
                            && (clonedDateCond.getAvailableFrom() != null
                            || clonedDateCond.getAvailableUntil() != null)) {
                        UUID cohortId = targetSection.getCourseCohort() != null
                                ? targetSection.getCourseCohort().getId()
                                : null;
                        if (cohortId != null) {
                            Instant from = clonedDateCond.getAvailableFrom() != null
                                    ? clonedDateCond.getAvailableFrom().toInstant() : null;
                            Instant until = clonedDateCond.getAvailableUntil() != null
                                    ? clonedDateCond.getAvailableUntil().toInstant() : null;
                            materialEvents.sectionAvailabilityChanged(cohortId, targetSection.getId(), from, until);
                        }
                    }
                });
    }

    private ContentRestrictionCondition buildDateCondition(ContentRestrictionCondition cond, UUID actingUserId) {
        return ContentRestrictionCondition.date(
                cond.getAvailableFrom(),
                cond.getAvailableUntil(),
                cond.getPosition(),
                actingUserId
        );
    }

    private void cloneSectionActivities(CourseSection originSection,
                                        CourseSection targetSection,
                                        UUID actingUserId) {
        List<CourseActivity> originActivities = activityRepository
                .findByCourseSectionIdAndActiveTrueOrderByOrderIndexAsc(originSection.getId());

        for (CourseActivity originAct : originActivities) {
            CourseActivity newAct = buildActivity(originAct, targetSection, actingUserId);
            activityRepository.save(newAct);
        }
    }

    private CourseActivity buildActivity(CourseActivity originAct,
                                         CourseSection targetSection,
                                         UUID actingUserId) {
        CourseActivity newAct = new CourseActivity();
        newAct.setCourseSection(targetSection);
        newAct.setTitle(originAct.getTitle());
        newAct.setDescription(originAct.getDescription());
        newAct.setActivityType(originAct.getActivityType());
        newAct.setCompletionTrackingMode(originAct.getCompletionTrackingMode());
        newAct.setOrderIndex(originAct.getOrderIndex());
        newAct.setContentVersion(originAct.getContentVersion());
        if (originAct.getSettings() != null) {
            newAct.setSettings(new HashMap<>(originAct.getSettings()));
        }
        if (AgentContext.isAgent()) {
            newAct.setVisible(false);
        }
        newAct.setActive(true);
        newAct.setCreatedDatetime(LocalDateTime.now());
        newAct.setLastUpdatedDatetime(LocalDateTime.now());
        newAct.setCreatedUser(actingUserId);
        newAct.setLastUpdatedUser(actingUserId);
        return newAct;
    }
}
