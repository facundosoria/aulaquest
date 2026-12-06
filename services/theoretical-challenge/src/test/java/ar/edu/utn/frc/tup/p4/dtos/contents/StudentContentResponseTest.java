package ar.edu.utn.frc.tup.p4.dtos.contents;

import ar.edu.utn.frc.tup.p4.models.LevelKind;
import ar.edu.utn.frc.tup.p4.models.NavigationMode;
import ar.edu.utn.frc.tup.p4.models.PresentationMode;
import ar.edu.utn.frc.tup.p4.models.QuizMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU107-CA1 - HU74: el constructor de conveniencia de la vista del alumno fija los valores por defecto.
 */
class StudentContentResponseTest {

    @Test
    @DisplayName("HU107-CA1 · HU74 · el constructor corto usa cuestionario comun, clasico, libre y pasarela, sin plazo")
    void shortConstructorUsesDefaults() {
        final UUID id = UUID.randomUUID();
        final List<StudentContentResponse.Question> questions = List.of();

        final StudentContentResponse response = new StudentContentResponse(id, 10, questions, null);

        assertThat(response.contentId()).isEqualTo(id);
        assertThat(response.gradeScale()).isEqualTo(10);
        assertThat(response.questions()).isSameAs(questions);
        assertThat(response.quizMode()).isEqualTo(QuizMode.STANDARD);
        assertThat(response.presentationMode()).isEqualTo(PresentationMode.CLASSIC);
        assertThat(response.navigation()).isEqualTo(NavigationMode.FREE);
        assertThat(response.levelKind()).isEqualTo(LevelKind.WALKWAY);
        assertThat(response.draft()).isNull();
        assertThat(response.closesAt()).isNull();
        assertThat(response.serverTime()).isNull();
        assertThat(response.onTimeLimit()).isNull();
        assertThat(response.challengeId()).isNull();
    }
}
