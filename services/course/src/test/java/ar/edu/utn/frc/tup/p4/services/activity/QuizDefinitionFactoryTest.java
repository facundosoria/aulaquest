package ar.edu.utn.frc.tup.p4.services.activity;

import ar.edu.utn.frc.tup.p4.dtos.QuizOptionInputDto;
import ar.edu.utn.frc.tup.p4.dtos.QuizQuestionInputDto;
import ar.edu.utn.frc.tup.p4.entities.QuizQuestion;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuizDefinitionFactoryTest {

    private static QuizOptionInputDto option(String text, Boolean correct) {
        return new QuizOptionInputDto().text(text).isCorrect(correct);
    }

    private static QuizQuestionInputDto question(String text, int correctIndex, String... options) {
        List<QuizOptionInputDto> list = new ArrayList<>();
        for (int i = 0; i < options.length; i++) {
            list.add(option(options[i], i == correctIndex));
        }
        return new QuizQuestionInputDto().text(text).options(list);
    }

    private static void assertBadRequest(Runnable action, String expectedFragment) {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, action::run);
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        assertTrue(ex.getReason().contains(expectedFragment), ex.getReason());
    }

    @Test
    void buildsQuestionsWithGeneratedIdsTrimmedTextsAndASingleKey() {
        List<QuizQuestion> built = QuizDefinitionFactory.build(List.of(question("  2+2?  ", 1, " 3 ", "4", "5")));

        QuizQuestion q = built.get(0);
        assertEquals("2+2?", q.text());
        assertEquals("3", q.options().get(0).text());
        assertEquals(q.options().get(1).id(), q.correctOptionId());
        assertEquals(1, q.correctOptionIndex());
        assertNotEquals(q.id(), q.options().get(0).id());
    }

    @Test
    void rejectsMissingEmptyOrTooManyQuestions() {
        assertBadRequest(() -> QuizDefinitionFactory.build(null), "between 1 and");
        assertBadRequest(() -> QuizDefinitionFactory.build(List.of()), "between 1 and");
        List<QuizQuestionInputDto> tooMany = new ArrayList<>(
                Collections.nCopies(QuizDefinitionFactory.MAX_QUESTIONS + 1, question("q", 0, "a", "b")));
        assertBadRequest(() -> QuizDefinitionFactory.build(tooMany), "between 1 and");
    }

    @Test
    void rejectsInvalidQuestions() {
        List<QuizQuestionInputDto> withNull = new ArrayList<>();
        withNull.add(null);
        assertBadRequest(() -> QuizDefinitionFactory.build(withNull), "must not be empty");
        assertBadRequest(() -> QuizDefinitionFactory.build(List.of(question("   ", 0, "a", "b"))), "statement");
        assertBadRequest(() -> QuizDefinitionFactory.build(List.of(question("q", 0, "a"))), "between 2 and");
        assertBadRequest(() -> QuizDefinitionFactory.build(List.of(new QuizQuestionInputDto().text("q").options(null))),
                "between 2 and");
    }

    @Test
    void rejectsInvalidOptions() {
        assertBadRequest(() -> QuizDefinitionFactory.build(List.of(new QuizQuestionInputDto().text("q")
                .options(List.of(option("a", true), option("b", null))))), "state whether it is correct");
        assertBadRequest(() -> QuizDefinitionFactory.build(List.of(question("q", 0, "a", " "))), "text of at most");
        assertBadRequest(() -> QuizDefinitionFactory.build(List.of(question("q", 0, "Si", " si "))), "distinct");
        assertBadRequest(() -> QuizDefinitionFactory.build(List.of(question("q", -1, "a", "b"))), "exactly one correct");
        assertBadRequest(() -> QuizDefinitionFactory.build(List.of(new QuizQuestionInputDto().text("q")
                .options(List.of(option("a", true), option("b", true))))), "exactly one correct");
    }

    @Test
    void comparesContentIgnoringIdentifiers() {
        List<QuizQuestion> current = QuizDefinitionFactory.build(List.of(question("q1", 0, "a", "b"), question("q2", 1, "c", "d")));

        assertTrue(QuizDefinitionFactory.hasSameContent(current,
                QuizDefinitionFactory.build(List.of(question("q1", 0, "a", "b"), question("q2", 1, "c", "d")))));
        assertFalse(QuizDefinitionFactory.hasSameContent(current, QuizDefinitionFactory.build(List.of(question("q1", 0, "a", "b")))));
        assertFalse(QuizDefinitionFactory.hasSameContent(current,
                QuizDefinitionFactory.build(List.of(question("q1", 1, "a", "b"), question("q2", 1, "c", "d")))));
        assertFalse(QuizDefinitionFactory.hasSameContent(current,
                QuizDefinitionFactory.build(List.of(question("Q1", 0, "a", "b"), question("q2", 1, "c", "d")))));
        assertFalse(QuizDefinitionFactory.hasSameContent(current,
                QuizDefinitionFactory.build(List.of(question("q1", 0, "a", "x"), question("q2", 1, "c", "d")))));
        assertFalse(QuizDefinitionFactory.hasSameContent(current,
                QuizDefinitionFactory.build(List.of(question("q1", 0, "a", "b", "e"), question("q2", 1, "c", "d")))));
    }
}
