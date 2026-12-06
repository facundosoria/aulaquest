package ar.edu.utn.frc.tup.p4.services.material;

import ar.edu.utn.frc.tup.p4.entities.ActivityType;
import ar.edu.utn.frc.tup.p4.entities.CourseActivity;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.repositories.CourseActivityRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseSectionRepository;
import ar.edu.utn.frc.tup.p4.services.SectionAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.content.CourseContentService;
import ar.edu.utn.frc.tup.p4.services.content.FileDownloadLink;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Read-only catalog of the activities and materials of a cohort, by batch of
 * sections. Built for service-to-service consumers (Roadmap): every read runs
 * one query per entity kind for the whole batch, never one per section, and
 * material that is not published is reported as such without a resource URL.
 */
@Service
public class CourseMaterialBatchService {

    /** Message used when the requested section does not belong to the cohort. */
    private static final String SECTION_NOT_FOUND = "Course Section not found";

    /** Sections persistence. */
    private final CourseSectionRepository sections;

    /** Content persistence. */
    private final CourseContentRepository contents;

    /** Activities persistence. */
    private final CourseActivityRepository activities;

    /** Issues the short-lived read links of the file materials. */
    private final CourseContentService fileService;

    /** Cohort authorization rules. */
    private final SectionAccessPolicy accessPolicy;

    /**
     * Creates the service with its persistence and security dependencies.
     * @param sectionRepository sections persistence
     * @param contentRepository content persistence
     * @param activityRepository activities persistence
     * @param contentService issues the signed read links
     * @param sectionAccessPolicy validates the cohort exists and is active
     */
    public CourseMaterialBatchService(CourseSectionRepository sectionRepository,
                                      CourseContentRepository contentRepository,
                                      CourseActivityRepository activityRepository,
                                      CourseContentService contentService,
                                      SectionAccessPolicy sectionAccessPolicy) {
        this.sections = sectionRepository;
        this.contents = contentRepository;
        this.activities = activityRepository;
        this.fileService = contentService;
        this.accessPolicy = sectionAccessPolicy;
    }

    /**
     * Lists the activities and materials of the given sections of a cohort.
     * All the identifiers must belong to the cohort: a foreign or unknown
     * section is a 404, so no data of another cohort can be read.
     * @param courseCohortId cohort the sections belong to
     * @param sectionIds sections to read, at least one
     * @return the items of those sections, section by section
     */
    @Transactional(readOnly = true)
    public List<CourseMaterialItem> listForCohort(UUID courseCohortId, List<UUID> sectionIds) {
        accessPolicy.requireActiveCohort(courseCohortId);
        if (sectionIds == null || sectionIds.isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "sectionIds must not be empty");
        }
        Set<UUID> requested = new LinkedHashSet<>(sectionIds);
        List<CourseSection> cohortSections = sections
                .findByCourseCohortIdAndActiveTrueOrderByOrderIndexAsc(courseCohortId);
        Map<UUID, CourseSection> sectionsById = indexSections(cohortSections);
        if (!sectionsById.keySet().containsAll(requested)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, SECTION_NOT_FOUND);
        }

        Map<UUID, List<CourseActivity>> activitiesBySection = activities
                .findByCourseSectionIdInOrderByOrderIndexAsc(requested).stream()
                .collect(Collectors.groupingBy(activity -> activity.getCourseSection().getId()));
        // Files, links and external videos come from one query, kept in creation order.
        Map<UUID, List<CourseContent>> contentsBySection = contents
                .findByCourseSectionIdInOrderByCreatedDatetimeAsc(requested).stream()
                .collect(Collectors.groupingBy(content -> content.getCourseSection().getId()));

        List<CourseMaterialItem> items = new ArrayList<>();
        for (CourseSection section : cohortSections) {
            for (CourseActivity activity : activitiesBySection.getOrDefault(section.getId(), List.of())) {
                items.add(activityItem(activity));
            }
            for (CourseContent content : contentsBySection.getOrDefault(section.getId(), List.of())) {
                items.add(contentItem(content));
            }
        }
        return items;
    }

    private CourseMaterialItem contentItem(CourseContent content) {
        return switch (content.getType()) {
            case FILE, HTML_INTERACTIVE -> fileItem(content);
            case LINK -> externalContentItem(content, ActivityType.LINK);
            case VIDEO_EXTERNAL -> externalContentItem(content, ActivityType.VIDEO_EXTERNAL);
            case GITHUB_REPO -> externalContentItem(content, ActivityType.GITHUB_REPO);
        };
    }

    private Map<UUID, CourseSection> indexSections(List<CourseSection> cohortSections) {
        Map<UUID, CourseSection> byId = new LinkedHashMap<>();
        for (CourseSection section : cohortSections) {
            byId.put(section.getId(), section);
        }
        return byId;
    }

    // An active activity is published when visible; a hidden one is a draft and
    // a deactivated one (baja) is no longer available.
    private CourseMaterialItem activityItem(CourseActivity activity) {
        MaterialPublicationStatus status;
        if (!activity.isActive()) {
            status = MaterialPublicationStatus.NOT_AVAILABLE;
        } else if (activity.isVisible()) {
            status = MaterialPublicationStatus.PUBLISHED;
        } else {
            status = MaterialPublicationStatus.DRAFT;
        }
        return new CourseMaterialItem(activity.getId(),
                activity.getTitle(), activity.getActivityType(), status, null, null,
                activity.getOrderIndex(), activity.getCourseSection().getId());
    }

    // A verified file is published and linkable; a pending upload is still a draft.
    private CourseMaterialItem fileItem(CourseContent file) {
        if (!file.isReady()) {
            return new CourseMaterialItem(file.getId(),
                    file.getTitle(), ActivityType.FILE, MaterialPublicationStatus.DRAFT, null, null,
                    null, file.getCourseSection().getId());
        }
        FileDownloadLink link = fileService.downloadLinkForService(file);
        return new CourseMaterialItem(file.getId(),
                file.getTitle(), ActivityType.FILE, MaterialPublicationStatus.PUBLISHED,
                link.url(), link.expiresAt(), null, file.getCourseSection().getId());
    }

    // An external link needs no signing: a ready one hands out its own URL.
    private CourseMaterialItem externalContentItem(CourseContent content, ActivityType type) {
        if (!content.isReady()) {
            return new CourseMaterialItem(content.getId(),
                    content.getTitle(), type, MaterialPublicationStatus.DRAFT, null, null,
                    null, content.getCourseSection().getId());
        }
        return new CourseMaterialItem(content.getId(),
                content.getTitle(), type, MaterialPublicationStatus.PUBLISHED,
                content.getExternalUrl(), null, null, content.getCourseSection().getId());
    }
}
