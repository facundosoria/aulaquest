package ar.edu.utn.frc.tup.p4.services.activity;

import ar.edu.utn.frc.tup.p4.dtos.ActivityResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.ActivitySummaryPageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.ActivitySummaryResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.ActivityTypeDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateQuizActivityRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateQuizActivityRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CourseActivity;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.entities.QuizQuestion;
import ar.edu.utn.frc.tup.p4.mappers.CourseActivityMapper;
import ar.edu.utn.frc.tup.p4.repositories.CourseActivityRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseSectionRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.InMemoryPagination;
import ar.edu.utn.frc.tup.p4.services.SectionAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.restrictions.SectionRestrictionEvaluator;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Business operations over the activities of a section: creation,
 * role-scoped queries, edition, visibility and logical delete.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class CourseActivityService {

    /** Message used when a section is missing, inactive or not visible. */
    private static final String SECTION_NOT_FOUND = "Course Section not found";

    /** Message used when an activity is missing, inactive or in an inactive section. */
    private static final String ACTIVITY_NOT_FOUND = "Course Activity not found";

    /** Message used when the caller has no role over the cohort. */
    private static final String FORBIDDEN_COHORT = "User is not allowed to access this Course Cohort";

    /** Persistence repository for Course Activity entities. */
    private final CourseActivityRepository courseActivityRepository;

    /** Persistence repository for Course Section entities. */
    private final CourseSectionRepository courseSectionRepository;

    /** Authorization rules over the cohort content. */
    private final SectionAccessPolicy accessPolicy;

    /** Supplies the authenticated user performing the request. */
    private final CurrentUserProvider currentUserProvider;

    /** Evaluates section-level restrictions before exposing activities. */
    private final SectionRestrictionEvaluator restrictionEvaluator;

    /** Staff mapper (includes answer keys). */
    private final CourseActivityMapper courseActivityMapper;

    /**
     * @param activityRepository persistence for Course Activities
     * @param sectionRepository persistence for Course Sections
     * @param sectionAccessPolicy cohort authorization rules
     * @param userProvider authenticated user supplier
     * @param sectionRestrictionEvaluator section-level student restrictions
     * @param activityMapper staff mapper
     */
    public CourseActivityService(CourseActivityRepository activityRepository,
                                 CourseSectionRepository sectionRepository,
                                 SectionAccessPolicy sectionAccessPolicy,
                                 CurrentUserProvider userProvider,
                                 SectionRestrictionEvaluator sectionRestrictionEvaluator,
                                 CourseActivityMapper activityMapper) {
        this.courseActivityRepository = activityRepository;
        this.courseSectionRepository = sectionRepository;
        this.accessPolicy = sectionAccessPolicy;
        this.currentUserProvider = userProvider;
        this.restrictionEvaluator = sectionRestrictionEvaluator;
        this.courseActivityMapper = activityMapper;
    }

    /**
     * Creates a hidden QUIZ appended at the end of the section order. Any
     * activity type other than QUIZ is rejected.
     *
     * @param courseSectionId Course Section identifier
     * @param request creation request
     * @return the staff response of the persisted activity
     */
    @Transactional
    public ActivityResponseDto createQuiz(UUID courseSectionId, CreateQuizActivityRequestDto request) {
        return createQuiz(courseSectionId, request, false);
    }

    /**
     * Creates a QUIZ with an explicit initial visibility; used by the course import,
     * whose document carries {@code is_visible}. The public endpoint keeps creating hidden quizzes.
     *
     * @param courseSectionId Course Section identifier
     * @param request creation request
     * @param visible initial student visibility
     * @return the staff response of the persisted activity
     */
    @Transactional
    public ActivityResponseDto createQuiz(UUID courseSectionId, CreateQuizActivityRequestDto request,
            boolean visible) {
        CourseActivity activity = createQuizEntity(courseSectionId, request, visible);
        return courseActivityMapper.mapToDto(activity, 0L);
    }

    /**
     * Domain part of {@link #createQuiz}; runs inside its transaction.
     *
     * @param courseSectionId Course Section identifier
     * @param request creation request
     * @return persisted activity
     */
    CourseActivity createQuizEntity(UUID courseSectionId, CreateQuizActivityRequestDto request) {
        return createQuizEntity(courseSectionId, request, false);
    }

    private CourseActivity createQuizEntity(UUID courseSectionId, CreateQuizActivityRequestDto request,
            boolean visible) {
        CourseSection section = requireActiveSection(courseSectionId);
        UUID cohortId = section.getCourseCohort().getId();
        accessPolicy.requireActiveCohort(cohortId);
        UUID actor = currentUserProvider.getUserId();
        accessPolicy.assertCanWrite(cohortId, actor);

        if (request == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Request body is required");
        }
        ActivityTypeDto type = request.getActivityType();
        if (type != null && type != ActivityTypeDto.QUIZ) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Only QUIZ activities can be created; activity type " + type.getValue() + " is not enabled");
        }
        String title = normalizeTitle(request.getTitle());
        String description = normalizeDescription(request.getDescription());
        List<QuizQuestion> questions = QuizDefinitionFactory.build(request.getQuestions());

        int position = courseActivityRepository.findMaxOrderIndex(courseSectionId) + 1;
        CourseActivity activity = new CourseActivity(section, title, description, position, questions);
        activity.setBlocking(Boolean.TRUE.equals(request.getIsBlocking()));
        if (visible) {
            activity.setVisible(true);
        }
        activity.markCreatedBy(actor);
        return courseActivityRepository.save(activity);
    }

    /**
     * Lists the active activities of a section applying role-based scoping and pagination:
     * teaching staff sees every active activity, an enrolled student only the
     * visible ones of a visible section.
     *
     * @param courseSectionId Course Section identifier
     * @param pageable pagination parameters
     * @return paginated response containing items ordered by position
     */
    @Transactional(readOnly = true)
    public ActivitySummaryPageResponseDto listForSection(UUID courseSectionId, Pageable pageable) {
        List<CourseActivity> all = listEntitiesForSection(courseSectionId);
        int totalElements = all.size();
        int pageSize = pageable.getPageSize();
        int pageNumber = pageable.getPageNumber();
        int totalPages = InMemoryPagination.calculateTotalPages(totalElements, pageSize);

        List<CourseActivity> paged = InMemoryPagination.slice(all, pageable);

        List<ActivitySummaryResponseDto> content = courseActivityMapper.mapToSummaries(paged, Set.of());
        return new ActivitySummaryPageResponseDto()
                .content(content)
                .page(pageNumber)
                .size(pageSize)
                .totalElements((long) totalElements)
                .totalPages(totalPages);
    }

    private List<CourseActivity> listEntitiesForSection(UUID courseSectionId) {
        CourseSection section = requireActiveSection(courseSectionId);
        UUID cohortId = section.getCourseCohort().getId();
        UUID userId = currentUserProvider.getUserId();

        List<CourseActivity> activities = courseActivityRepository
                .findByCourseSectionIdAndActiveTrueOrderByOrderIndexAsc(courseSectionId);
        if (accessPolicy.isTeacherViewer(cohortId, userId)) {
            return activities;
        }
        if (accessPolicy.isStudentViewer(cohortId, userId)) {
            restrictionEvaluator.assertEffectivelyAccessible(section, userId);
            return activities.stream().filter(CourseActivity::isVisible).toList();
        }
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, FORBIDDEN_COHORT);
    }

    /**
     * Retrieves the full definition (with answer keys) for teaching staff.
     *
     * @param courseActivityId Course Activity identifier
     * @return the staff response of the active activity
     */
    @Transactional(readOnly = true)
    public ActivityResponseDto getForStaff(UUID courseActivityId) {
        CourseActivity activity = requireActiveActivity(courseActivityId);
        UUID cohortId = activity.getCourseSection().getCourseCohort().getId();
        if (!accessPolicy.isTeacherViewer(cohortId, currentUserProvider.getUserId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, FORBIDDEN_COHORT);
        }
        return courseActivityMapper.mapToDto(activity, countSubmissions(activity.getId()));
    }

    /**
     * Counts the attempts registered for an activity.
     *
     * @param courseActivityId Course Activity identifier
     * @return number of attempts
     */
    @Transactional(readOnly = true)
    public long countSubmissions(UUID courseActivityId) {
        return 0L;
    }

    /**
     * Edits an activity under a row lock.
     * @param courseActivityId Course Activity identifier
     * @param request update request
     * @return the staff response of the updated activity
     */
    @Transactional
    public ActivityResponseDto updateQuiz(UUID courseActivityId, UpdateQuizActivityRequestDto request) {
        CourseActivity updated = updateQuizEntity(courseActivityId, request);
        return courseActivityMapper.mapToDto(updated, countSubmissions(updated.getId()));
    }

    /**
     * Domain part of {@link #updateQuiz}; runs inside its transaction.
     *
     * @param courseActivityId Course Activity identifier
     * @param request update request
     * @return the updated activity
     */
    CourseActivity updateQuizEntity(UUID courseActivityId, UpdateQuizActivityRequestDto request) {
        CourseActivity activity = courseActivityRepository.findActiveByIdForUpdate(courseActivityId)
                .filter(found -> found.getCourseSection().isActive())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, ACTIVITY_NOT_FOUND));
        UUID actor = currentUserProvider.getUserId();
        accessPolicy.assertCanWrite(activity.getCourseSection().getCourseCohort().getId(), actor);

        if (request == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Request body is required");
        }
        String title = normalizeTitle(request.getTitle());
        String description = normalizeDescription(request.getDescription());
        List<QuizQuestion> candidate = request.getQuestions() == null
                ? null
                : QuizDefinitionFactory.build(request.getQuestions());
        boolean questionsChanged = candidate != null
                && !QuizDefinitionFactory.hasSameContent(activity.getQuestions(), candidate);

        activity.setTitle(title);
        activity.setDescription(description);
        if (request.getIsVisible() != null) {
            activity.setVisible(request.getIsVisible());
        }
        if (request.getIsBlocking() != null) {
            activity.setBlocking(request.getIsBlocking());
        }
        if (questionsChanged) {
            activity.replaceQuestions(candidate);
        }
        activity.touch(actor);
        return courseActivityRepository.save(activity);
    }

    /**
     * Applies the logical delete (baja) of an activity, preserving its
     * submissions, answers, grades and progress records.
     *
     * @param courseActivityId Course Activity identifier
     */
    @Transactional
    public void delete(UUID courseActivityId) {
        CourseActivity activity = requireActiveActivity(courseActivityId);
        UUID actor = currentUserProvider.getUserId();
        accessPolicy.assertCanWrite(activity.getCourseSection().getCourseCohort().getId(), actor);
        activity.deactivate(actor);
        courseActivityRepository.save(activity);
    }

    private CourseActivity requireActiveActivity(UUID courseActivityId) {
        return courseActivityRepository.findByIdAndActiveTrue(courseActivityId)
                .filter(activity -> activity.getCourseSection().isActive())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, ACTIVITY_NOT_FOUND));
    }

    private CourseSection requireActiveSection(UUID courseSectionId) {
        return courseSectionRepository.findByIdAndActiveTrue(courseSectionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, SECTION_NOT_FOUND));
    }

    private String normalizeTitle(String rawTitle) {
        String title = rawTitle == null ? "" : rawTitle.trim();
        if (title.isEmpty() || title.length() > CourseActivity.MAX_TITLE_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Title must not be blank and must be at most "
                            + CourseActivity.MAX_TITLE_LENGTH + " characters");
        }
        return title;
    }

    private String normalizeDescription(String rawDescription) {
        if (rawDescription == null) {
            return null;
        }
        String description = rawDescription.trim();
        if (description.length() > CourseActivity.MAX_DESCRIPTION_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Description must be at most " + CourseActivity.MAX_DESCRIPTION_LENGTH + " characters");
        }
        return description.isEmpty() ? null : description;
    }
}
