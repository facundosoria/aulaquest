package ar.edu.utn.frc.tup.p4.services.activity;

import ar.edu.utn.frc.tup.p4.dtos.ActivitySummaryPageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.ActivityTypeDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateQuizActivityRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.QuizOptionInputDto;
import ar.edu.utn.frc.tup.p4.dtos.QuizQuestionInputDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateQuizActivityRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CourseActivity;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.mappers.CourseActivityMapper;
import ar.edu.utn.frc.tup.p4.repositories.CourseActivityRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseSectionRepository;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import ar.edu.utn.frc.tup.p4.services.SectionAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.restrictions.SectionRestrictionEvaluator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CourseActivityServiceTest {

    @Mock
    private CourseActivityRepository activityRepository;

    @Mock
    private CourseSectionRepository sectionRepository;

    @Mock
    private SectionAccessPolicy accessPolicy;

    @Mock
    private CurrentUserProvider currentUserProvider;

    @Mock
    private SectionRestrictionEvaluator restrictionEvaluator;

    private CourseActivityService service;

    private final UUID actor = UUID.randomUUID();

    private CourseSection section;

    private CourseActivity activity;

    @BeforeEach
    void setUp() {
        service = new CourseActivityService(activityRepository, sectionRepository,
                accessPolicy, currentUserProvider, restrictionEvaluator, new CourseActivityMapper());
        CourseCohort cohort = new CourseCohort();
        cohort.setId(UUID.randomUUID());
        section = new CourseSection(cohort, "S", null, 0);
        section.setId(UUID.randomUUID());
        section.setVisible(true);
        activity = new CourseActivity(section, "Quiz", null, 0, QuizDefinitionFactory.build(questions()));
        activity.setId(UUID.randomUUID());

        when(currentUserProvider.getUserId()).thenReturn(actor);
        when(sectionRepository.findByIdAndActiveTrue(section.getId())).thenReturn(Optional.of(section));
        when(activityRepository.findActiveByIdForUpdate(activity.getId())).thenReturn(Optional.of(activity));
        when(activityRepository.findMaxOrderIndex(section.getId())).thenReturn(-1);
        when(activityRepository.save(any())).thenAnswer(i -> i.getArgument(0));
    }

    private static List<QuizQuestionInputDto> questions() {
        return List.of(new QuizQuestionInputDto().text("q").options(List.of(
                new QuizOptionInputDto().text("a").isCorrect(true),
                new QuizOptionInputDto().text("b").isCorrect(false))));
    }

    private void assertStatus(HttpStatus expected, Runnable action) {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, action::run);
        assertEquals(expected, ex.getStatusCode());
    }

    @Test
    void createsTheFirstQuizAtPositionZeroWithTheActorAndNormalizedTexts() {
        CourseActivity created = service.createQuizEntity(section.getId(), new CreateQuizActivityRequestDto()
                .title("  Quiz 1 ").description("   ").activityType(ActivityTypeDto.QUIZ).questions(questions()));

        assertEquals("Quiz 1", created.getTitle());
        assertNull(created.getDescription());
        assertEquals(0, created.getOrderIndex());
        assertEquals(actor, created.getCreatedUser());
        assertFalse(created.isBlocking());
    }

    @Test
    void createsABlockingQuizWhenRequested() {
        CourseActivity created = service.createQuizEntity(section.getId(), new CreateQuizActivityRequestDto()
                .title("Quiz").isBlocking(true).questions(questions()));

        assertTrue(created.isBlocking());
    }

    @Test
    void updateChangesTheBlockingFlagOnlyWhenSent() {
        CourseActivity blocking = service.updateQuizEntity(activity.getId(),
                new UpdateQuizActivityRequestDto().title("Quiz").isBlocking(true));
        assertTrue(blocking.isBlocking());

        CourseActivity kept = service.updateQuizEntity(activity.getId(),
                new UpdateQuizActivityRequestDto().title("Quiz"));
        assertTrue(kept.isBlocking());
    }

    @Test
    void rejectsInvalidCreationRequests() {
        UUID sectionId = section.getId();
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.createQuizEntity(sectionId, null));
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.createQuizEntity(sectionId, new CreateQuizActivityRequestDto()
                .title("x").activityType(ActivityTypeDto.GITHUB_REPO).questions(questions())));
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.createQuizEntity(sectionId, new CreateQuizActivityRequestDto()
                .title(" ").questions(questions())));
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.createQuizEntity(sectionId, new CreateQuizActivityRequestDto()
                .title("x").description("d".repeat(CourseActivity.MAX_DESCRIPTION_LENGTH + 1))
                .questions(questions())));
        assertStatus(HttpStatus.NOT_FOUND, () -> service.createQuizEntity(UUID.randomUUID(),
                new CreateQuizActivityRequestDto().title("x").questions(questions())));
        verify(activityRepository, never()).save(any());
    }

    @Test
    void updateKeepsQuestionsWhenOmittedAndRejectsANullBody() {
        CourseActivity updated = service.updateQuizEntity(activity.getId(),
                new UpdateQuizActivityRequestDto().title("Nuevo"));

        assertEquals("Nuevo", updated.getTitle());
        assertEquals(1, updated.getContentVersion());
        assertStatus(HttpStatus.BAD_REQUEST, () -> service.updateQuizEntity(activity.getId(), null));
    }

    @Test
    void updateOfAnActivityInAnInactiveSectionIsNotFound() {
        section.setActive(false);

        assertStatus(HttpStatus.NOT_FOUND, () -> service.updateQuizEntity(activity.getId(),
                new UpdateQuizActivityRequestDto().title("x")));
    }

    @Test
    void changedQuestionsWithoutAttemptsBumpTheVersion() {
        List<QuizQuestionInputDto> changed = List.of(new QuizQuestionInputDto().text("otra").options(List.of(
                new QuizOptionInputDto().text("a").isCorrect(false),
                new QuizOptionInputDto().text("b").isCorrect(true))));

        CourseActivity updated = service.updateQuizEntity(activity.getId(),
                new UpdateQuizActivityRequestDto().title("Quiz").questions(changed));

        assertEquals(2, updated.getContentVersion());
        assertEquals("otra", updated.getQuestions().get(0).text());
    }

    @Test
    void listsActivitiesWithPaginationForTeacher() {
        when(sectionRepository.findByIdAndActiveTrue(section.getId())).thenReturn(Optional.of(section));
        when(currentUserProvider.getUserId()).thenReturn(actor);
        when(accessPolicy.isTeacherViewer(section.getCourseCohort().getId(), actor)).thenReturn(true);

        CourseActivity act1 = new CourseActivity(section, "Q1", null, 0, List.of());
        act1.setId(UUID.randomUUID());
        CourseActivity act2 = new CourseActivity(section, "Q2", null, 1, List.of());
        act2.setId(UUID.randomUUID());
        CourseActivity act3 = new CourseActivity(section, "Q3", null, 2, List.of());
        act3.setId(UUID.randomUUID());

        when(activityRepository.findByCourseSectionIdAndActiveTrueOrderByOrderIndexAsc(section.getId()))
                .thenReturn(List.of(act1, act2, act3));

        ActivitySummaryPageResponseDto page0 = service.listForSection(section.getId(), PageRequest.of(0, 2));
        assertEquals(2, page0.getContent().size());
        assertEquals(0, page0.getPage());
        assertEquals(2, page0.getSize());
        assertEquals(3L, page0.getTotalElements());
        assertEquals(2, page0.getTotalPages());

        ActivitySummaryPageResponseDto page1 = service.listForSection(section.getId(), PageRequest.of(1, 2));
        assertEquals(1, page1.getContent().size());
        assertEquals(1, page1.getPage());
        assertEquals(2, page1.getSize());
        assertEquals(3L, page1.getTotalElements());
        assertEquals(2, page1.getTotalPages());

        ActivitySummaryPageResponseDto pageOut = service.listForSection(section.getId(), PageRequest.of(5, 2));
        assertTrue(pageOut.getContent().isEmpty());

        ActivitySummaryPageResponseDto hugePage = service.listForSection(section.getId(), PageRequest.of(Integer.MAX_VALUE, 20));
        assertTrue(hugePage.getContent().isEmpty());
        assertEquals(3L, hugePage.getTotalElements());
    }
}
