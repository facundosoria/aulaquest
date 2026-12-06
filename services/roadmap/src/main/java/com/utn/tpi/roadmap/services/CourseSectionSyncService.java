package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.clients.courses.CatalogUnavailableException;
import com.utn.tpi.roadmap.clients.courses.CourseMaterial;
import com.utn.tpi.roadmap.clients.courses.CourseSection;
import com.utn.tpi.roadmap.clients.courses.CourseSectionsClient;
import com.utn.tpi.roadmap.clients.courses.CoursesMaterialClient;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.services.CourseSectionsReconciliationService.ReconciliationResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/**
 * Loads a complete Courses catalog and reconciles it, giving up and restoring
 * units as their sections disappear or come back.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
@RequiredArgsConstructor
@Slf4j
public class CourseSectionSyncService {

    /** Sections from Courses; the client rejects incomplete catalogs. */
    private final CourseSectionsClient courseSections;

    /** Activity batch from Courses, the source of node order (T-10.1 §3.5). */
    private final CoursesMaterialClient courseActivities;

    /** Local, transactional reconciliation. */
    private final CourseSectionsReconciliationService reconciliation;

    /** Regla (c): valida el alcance de visibilidad de los prerrequisitos. */
    private final GraphValidator validator;

    /**
     * Synchronizes a cohort's roadmap with its complete active Courses catalog:
     * creates, renames, reorders, gives up missing units and restores returned
     * ones. Activity order is applied best-effort and never blocks the sync.
     * Existing prerequisite edges that ended outside the visibility scope of
     * their node (rule (c)) are given up logically, never left dangling.
     * @param courseCohortId Courses cohort
     * @return a compatibility summary of the applied changes
     */
    public SyncSummary sync(UUID courseCohortId) {
        reconciliation.assertNotArchived(courseCohortId);
        List<CourseSection> remote;
        try {
            remote = courseSections.sectionsOf(courseCohortId);
        } catch (CatalogUnavailableException exception) {
            log.warn("Courses section sync failed cohort={} cause={}",
                    courseCohortId, exception.getClass().getSimpleName());
            throw exception;
        }

        ReconciliationResult result = reconciliation.reconcile(courseCohortId, remote);
        int activityReordered = reconcileActivityOrder(courseCohortId, remote);
        int outOfScope = revalidatePrerequisiteScope(courseCohortId);
        log.info("Courses section sync cohort={} remote={} created={} linked={} renamed={} reordered={} "
                        + "unchanged={} removed={} reactivated={} activityReordered={} prerequisitesOutOfScope={}",
                courseCohortId, remote.size(), result.created(), result.linked(), result.renamed(),
                result.reordered(), result.unchanged(), result.removed(), result.reactivated(),
                activityReordered, outOfScope);
        return new SyncSummary(result.created(), result.renamed(), result.reordered(), result.removed(), remote.size());
    }

    /**
     * Re-validates the visibility scope of the active prerequisite edges after
     * reconciliation (rule (c), HU-17/HU-36): edges whose prerequisite ended
     * outside the scope of its dependent node are given up logically. It is
     * best-effort like the activity order: if Courses restrictions do not
     * answer, the sync does not fail and no edge is touched.
     * @param courseCohortId Courses cohort
     * @return how many edges were given up
     */
    private int revalidatePrerequisiteScope(UUID courseCohortId) {
        List<UUID> outOfScope;
        try {
            outOfScope = validator.findOutOfScopeEdges(courseCohortId);
        } catch (ApiException exception) {
            log.warn("Courses restrictions unavailable cohort={} cause={}: prerequisite scope not revalidated",
                    courseCohortId, exception.getClass().getSimpleName());
            return 0;
        }
        if (outOfScope.isEmpty()) {
            return 0;
        }
        int givenUp = reconciliation.giveUpPrerequisites(outOfScope);
        log.warn("Courses section sync cohort={} gave up {} prerequisites outside their node scope: {}",
                courseCohortId, givenUp, outOfScope);
        return givenUp;
    }

    /**
     * Reads the activity batch of the active sections and reflects its order in
     * the nodes linked to each activity. Best-effort: a failure leaves the order
     * untouched and never fails the section sync.
     * @param courseCohortId Courses cohort
     * @param remote active sections just reconciled
     * @return how many nodes changed position, or zero if Courses did not answer
     */
    private int reconcileActivityOrder(UUID courseCohortId, List<CourseSection> remote) {
        if (remote.isEmpty()) {
            return 0;
        }
        List<UUID> sectionIds = remote.stream().map(CourseSection::id).toList();
        List<CourseMaterial> activities;
        try {
            activities = courseActivities.materialOf(courseCohortId, sectionIds);
        } catch (ApiException exception) {
            log.warn("Courses activity order unavailable cohort={} cause={}: node order unchanged",
                    courseCohortId, exception.getClass().getSimpleName());
            return 0;
        }
        return reconciliation.reorderNodesFromActivities(courseCohortId, activities);
    }

    /** Summary retained for existing callers.
     * @param created units added
     * @param renamed units renamed
     * @param reordered units repositioned
     * @param removed units given up because their Courses section disappeared
     * @param remote active sections returned by Courses
     */
    public record SyncSummary(int created, int renamed, int reordered, int removed, int remote) {
    }
}
