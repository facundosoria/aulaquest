package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.ActivityResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.ActivitySummaryResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.ActivityTypeDto;
import ar.edu.utn.frc.tup.p4.dtos.QuizOptionResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.QuizQuestionResponseDto;
import ar.edu.utn.frc.tup.p4.entities.CourseActivity;
import ar.edu.utn.frc.tup.p4.entities.QuizOption;
import ar.edu.utn.frc.tup.p4.entities.QuizQuestion;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Maps activities into teaching-staff DTOs. {@link #mapToDto} includes the
 * answer keys and must only be used for staff responses; list items never
 * carry questions.
 */
@Component
@NoArgsConstructor
public class CourseActivityMapper {

    /**
     * Maps an activity into the full staff response, including answer keys.
     *
     * @param activity the domain entity
     * @param submissionCount number of attempts registered for the activity
     * @return the staff response DTO, or null when the entity is null
     */
    public ActivityResponseDto mapToDto(CourseActivity activity, long submissionCount) {
        if (activity == null) {
            return null;
        }
        List<QuizQuestion> questions = activity.getQuestions();
        LocalDateTime created = activity.getCreatedDatetime() != null
                ? activity.getCreatedDatetime()
                : LocalDateTime.now();
        LocalDateTime updated = activity.getLastUpdatedDatetime() != null
                ? activity.getLastUpdatedDatetime()
                : created;
        return new ActivityResponseDto()
                .id(activity.getId())
                .courseSectionId(activity.getCourseSection() != null ? activity.getCourseSection().getId() : null)
                .courseCohortId(cohortIdOf(activity))
                .title(activity.getTitle())
                .description(activity.getDescription())
                .activityType(typeOf(activity))
                .orderIndex(activity.getOrderIndex())
                .isVisible(activity.isVisible())
                .isBlocking(activity.isBlocking())
                .isActive(activity.isActive())
                .quizVersion(activity.getContentVersion())
                .questionCount(questions.size())
                .totalPoints(questions.size())
                .submissionCount(submissionCount)
                .questionsLocked(submissionCount > 0)
                .questions(questions.stream().map(this::mapQuestion).toList())
                .createdAt(created.atOffset(ZoneOffset.UTC))
                .updatedAt(updated.atOffset(ZoneOffset.UTC));
    }

    /**
     * Maps activities into list items. Items never contain questions.
     *
     * @param activities the domain entities
     * @param submittedActivityIds activities already submitted by the caller
     * @return the list item DTOs
     */
    public List<ActivitySummaryResponseDto> mapToSummaries(List<CourseActivity> activities,
                                                           Set<UUID> submittedActivityIds) {
        if (activities == null) {
            return List.of();
        }
        Set<UUID> submitted = submittedActivityIds == null ? Set.of() : submittedActivityIds;
        return activities.stream()
                .map(activity -> mapToSummary(activity, submitted.contains(activity.getId())))
                .toList();
    }

    /**
     * Maps an activity into a list item.
     *
     * @param activity the domain entity
     * @param completedByMe whether the caller already submitted it
     * @return the list item DTO
     */
    public ActivitySummaryResponseDto mapToSummary(CourseActivity activity, boolean completedByMe) {
        int questionCount = activity.getQuestionCount();
        return new ActivitySummaryResponseDto()
                .id(activity.getId())
                .courseSectionId(activity.getCourseSection() != null ? activity.getCourseSection().getId() : null)
                .title(activity.getTitle())
                .description(activity.getDescription())
                .activityType(typeOf(activity))
                .orderIndex(activity.getOrderIndex())
                .isVisible(activity.isVisible())
                .isBlocking(activity.isBlocking())
                .questionCount(questionCount)
                .totalPoints(questionCount)
                .completedByMe(completedByMe);
    }

    private QuizQuestionResponseDto mapQuestion(QuizQuestion question) {
        return new QuizQuestionResponseDto()
                .id(question.id())
                .text(question.text())
                .options(question.options().stream()
                        .map(option -> mapOption(option, question))
                        .toList());
    }

    private QuizOptionResponseDto mapOption(QuizOption option, QuizQuestion question) {
        return new QuizOptionResponseDto()
                .id(option.id())
                .text(option.text())
                .isCorrect(question.isCorrect(option.id()));
    }

    private ActivityTypeDto typeOf(CourseActivity activity) {
        return activity.getActivityType() == null
                ? null
                : ActivityTypeDto.fromValue(activity.getActivityType().name());
    }

    private UUID cohortIdOf(CourseActivity activity) {
        if (activity.getCourseSection() == null || activity.getCourseSection().getCourseCohort() == null) {
            return null;
        }
        return activity.getCourseSection().getCourseCohort().getId();
    }
}
