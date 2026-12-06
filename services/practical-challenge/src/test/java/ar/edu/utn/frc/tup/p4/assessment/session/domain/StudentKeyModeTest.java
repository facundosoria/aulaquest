package ar.edu.utn.frc.tup.p4.assessment.session.domain;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class StudentKeyModeTest {

    private static AttemptEntity attempt(String policy, String mode, String keyMode) {
        return AttemptEntity.builder().id("a").llmAllowed(true).aiPolicy(policy).attemptMode(mode)
                .studentKeyMode(keyMode).build();
    }

    @Test
    void anAbsentOrUnknownValueIsSystemOnly() {
        assertThat(StudentKeyMode.of(null)).isEqualTo(StudentKeyMode.SYSTEM_ONLY);
        assertThat(StudentKeyMode.of(" ")).isEqualTo(StudentKeyMode.SYSTEM_ONLY);
        assertThat(StudentKeyMode.of("SOMETHING_NEW")).isEqualTo(StudentKeyMode.SYSTEM_ONLY);
        assertThat(StudentKeyMode.of("student_only")).isEqualTo(StudentKeyMode.STUDENT_ONLY);
        assertThat(StudentKeyMode.of("UNRESOLVED")).isEqualTo(StudentKeyMode.UNRESOLVED);
    }

    @Test
    void theAssistantRequiresTheStudentKeyOnlyForStudentOnlyPracticeWithAnAssistant() {
        assertThat(StudentKeyMode.requiresStudentKey(attempt("ASSISTED", "PRACTICE", "STUDENT_ONLY"))).isTrue();
        assertThat(StudentKeyMode.requiresStudentKey(attempt("AGENT", "PRACTICE", "STUDENT_ONLY"))).isTrue();
        assertThat(StudentKeyMode.requiresStudentKey(attempt("ASSISTED", "ASSESSMENT", "STUDENT_ONLY"))).isFalse();
        assertThat(StudentKeyMode.requiresStudentKey(attempt("SOCRATIC_TUTOR", "PRACTICE", "STUDENT_ONLY")))
                .isFalse();
        assertThat(StudentKeyMode.requiresStudentKey(attempt("ASSISTED", "PRACTICE", "STUDENT_THEN_SYSTEM")))
                .isFalse();
        assertThat(StudentKeyMode.requiresStudentKey(attempt("ASSISTED", "PRACTICE", "SYSTEM_ONLY"))).isFalse();
        assertThat(StudentKeyMode.requiresStudentKey(attempt("ASSISTED", "PRACTICE", "UNRESOLVED"))).isFalse();
    }
}
