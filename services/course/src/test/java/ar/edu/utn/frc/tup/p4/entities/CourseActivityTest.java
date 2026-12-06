package ar.edu.utn.frc.tup.p4.entities;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CourseActivityTest {

    private static QuizQuestion question(String text) {
        QuizOption right = new QuizOption(UUID.randomUUID(), "right");
        QuizOption wrong = new QuizOption(UUID.randomUUID(), "wrong");
        return new QuizQuestion(UUID.randomUUID(), text, List.of(wrong, right), right.id());
    }

    @Test
    void newQuizIsActiveHiddenAutoCompletedAndAtVersionOne() {
        CourseActivity activity = new CourseActivity(new CourseSection(), "Quiz", "d", 3, List.of(question("q")));

        assertEquals(ActivityType.QUIZ, activity.getActivityType());
        assertEquals(CourseActivity.AUTO_COMPLETION_MODE, activity.getCompletionTrackingMode());
        assertEquals(CourseActivity.INITIAL_CONTENT_VERSION, activity.getContentVersion());
        assertEquals(3, activity.getOrderIndex());
        assertTrue(activity.isActive());
        assertFalse(activity.isVisible());
        assertEquals(1, activity.getQuestionCount());
    }

    @Test
    void questionsSurviveTheSettingsRoundTrip() {
        QuizQuestion original = question("2+2?");
        CourseActivity activity = new CourseActivity(new CourseSection(), "Quiz", null, 0, List.of(original));

        QuizQuestion restored = activity.getQuestions().get(0);

        assertEquals(original, restored);
        assertEquals(1, restored.correctOptionIndex());
        assertTrue(restored.hasOption(original.options().get(0).id()));
        assertFalse(restored.hasOption(UUID.randomUUID()));
    }

    @Test
    void gradesOnePointPerCorrectAnswerAndZeroForWrongOrMissing() {
        QuizQuestion q1 = question("q1");
        QuizQuestion q2 = question("q2");
        QuizQuestion q3 = question("q3");
        CourseActivity activity = new CourseActivity(new CourseSection(), "Quiz", null, 0, List.of(q1, q2, q3));

        Map<UUID, UUID> answers = new HashMap<>();
        answers.put(q1.id(), q1.correctOptionId());
        answers.put(q2.id(), q2.options().get(0).id());

        assertEquals(1, activity.grade(answers));
        assertEquals(0, activity.grade(Map.of()));
    }

    @Test
    void replacingQuestionsBumpsTheVersionAndVisibilityDoesNot() {
        CourseActivity activity = new CourseActivity(new CourseSection(), "Quiz", null, 0, List.of(question("q")));

        activity.setVisible(true);
        assertTrue(activity.isVisible());
        assertEquals(1, activity.getContentVersion());

        activity.replaceQuestions(List.of(question("a"), question("b")));
        assertEquals(2, activity.getContentVersion());
        assertEquals(2, activity.getQuestionCount());
        assertTrue(activity.isVisible());
    }

    @Test
    void handlesMissingOrMalformedSettings() {
        CourseActivity activity = new CourseActivity();
        activity.setSettings(null);
        assertFalse(activity.isVisible());
        assertTrue(activity.getQuestions().isEmpty());

        activity.setVisible(true);
        assertTrue(activity.isVisible());

        activity.setSettings(null);
        assertFalse(activity.isBlocking());
        activity.setBlocking(true);
        assertTrue(activity.isBlocking());

        activity.setSettings(new HashMap<>(Map.of(CourseActivity.QUESTIONS_SETTING_KEY, "not a list")));
        assertTrue(activity.getQuestions().isEmpty());

        activity.setSettings(null);
        activity.replaceQuestions(List.of(question("q")));
        assertEquals(1, activity.getQuestionCount());
    }

    @Test
    void prePersistFillsDefaults() {
        CourseActivity activity = new CourseActivity();
        activity.setSettings(null);

        activity.prePersist();

        assertNotNull(activity.getCreatedDatetime());
        assertEquals(activity.getCreatedDatetime(), activity.getLastUpdatedDatetime());
        assertNotNull(activity.getSettings());
        assertEquals(CourseActivity.AUTO_COMPLETION_MODE, activity.getCompletionTrackingMode());
        assertEquals(CourseActivity.INITIAL_CONTENT_VERSION, activity.getContentVersion());
    }

    @Test
    void deactivateAndTouchRecordTheActor() {
        UUID actor = UUID.randomUUID();
        CourseActivity activity = new CourseActivity(new CourseSection(), "Quiz", null, 0, List.of(question("q")));
        activity.markCreatedBy(actor);
        assertEquals(actor, activity.getCreatedUser());

        UUID other = UUID.randomUUID();
        activity.deactivate(other);

        assertFalse(activity.isActive());
        assertEquals(other, activity.getLastUpdatedUser());
    }

    @Test
    void visibleToStudentsRequiresActiveAndVisibleActivityAndSection() {
        CourseSection section = new CourseSection(new CourseCohort(), "S", null, 0);
        CourseActivity activity = new CourseActivity(section, "Quiz", null, 0, List.of(question("q")));
        activity.setVisible(true);
        assertFalse(activity.isVisibleToStudents(), "hidden section");

        section.setVisible(true);
        assertTrue(activity.isVisibleToStudents());

        activity.setCourseSection(null);
        assertFalse(activity.isVisibleToStudents());
    }

    @Test
    void studentActivityCompletionTracksScoreAndCompletion() {
        UUID student = UUID.randomUUID();
        StudentActivityCompletion completion = new StudentActivityCompletion(null, null, student);
        assertEquals(CompletionStatus.PENDING, completion.getStatus());
        LocalDateTime now = LocalDateTime.now();
        completion.markCompleted(7, now, student);
        assertEquals(CompletionStatus.COMPLETED, completion.getStatus());
        assertEquals(0, BigDecimal.valueOf(7).compareTo(completion.getScore()));
        assertEquals(now, completion.getCompletionDatetime());
    }
}
