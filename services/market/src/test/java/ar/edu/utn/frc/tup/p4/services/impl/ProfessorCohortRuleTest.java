package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.course.CourseCohortItemResponseDto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link ProfessorCohortRule} (US-7373 T05).
 */
class ProfessorCohortRuleTest {

    @ParameterizedTest
    @ValueSource(strings = {"PROFESSOR", "PROFESSOR_READ_ONLY"})
    @DisplayName("Asignaciones válidas con estado ACTIVE y rol docente retornan true")
    void isValidProfessorCohort_validRoles_returnsTrue(String role) {
        CourseCohortItemResponseDto cohort = cohort("cohort-1", "ACTIVE", role);
        assertThat(ProfessorCohortRule.isValidProfessorCohort(cohort)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"GESTOR", "gestor", "Gestor"})
    @DisplayName("Asignación con rol GESTOR se descarta y retorna false")
    void isValidProfessorCohort_gestorRole_returnsFalse(String role) {
        CourseCohortItemResponseDto cohort = cohort("cohort-1", "ACTIVE", role);
        assertThat(ProfessorCohortRule.isValidProfessorCohort(cohort)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"STUDENT", "ADMIN", "MS", "UNKNOWN_ROLE", "INVALID"})
    @DisplayName("Asignación con rol desconocido o no docente retorna false")
    void isValidProfessorCohort_unknownRole_returnsFalse(String role) {
        CourseCohortItemResponseDto cohort = cohort("cohort-1", "ACTIVE", role);
        assertThat(ProfessorCohortRule.isValidProfessorCohort(cohort)).isFalse();
    }

    @Test
    @DisplayName("Asignación con rol nulo retorna false")
    void isValidProfessorCohort_nullRole_returnsFalse() {
        CourseCohortItemResponseDto cohort = cohort("cohort-1", "ACTIVE", null);
        assertThat(ProfessorCohortRule.isValidProfessorCohort(cohort)).isFalse();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "  ", "\t"})
    @DisplayName("Asignación con rol vacío o en blanco retorna false")
    void isValidProfessorCohort_blankRole_returnsFalse(String blankRole) {
        CourseCohortItemResponseDto cohort = cohort("cohort-1", "ACTIVE", blankRole);
        assertThat(ProfessorCohortRule.isValidProfessorCohort(cohort)).isFalse();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"DRAFT", "draft", "ARCHIVED", "archived", "INACTIVE", "unknown", " "})
    @DisplayName("Cohorte con estado no activo retorna false")
    void isValidProfessorCohort_nonActiveStatus_returnsFalse(String status) {
        CourseCohortItemResponseDto cohort = cohort("cohort-1", status, "PROFESSOR");
        assertThat(ProfessorCohortRule.isValidProfessorCohort(cohort)).isFalse();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "  ", "\t", "\n"})
    @DisplayName("Cohorte con identificador nulo, vacío o en blanco retorna false")
    void isValidProfessorCohort_blankOrNullId_returnsFalse(String invalidId) {
        CourseCohortItemResponseDto cohort = cohort(invalidId, "ACTIVE", "PROFESSOR");
        assertThat(ProfessorCohortRule.isValidProfessorCohort(cohort)).isFalse();
    }

    @Test
    @DisplayName("Ítem de cohorte nulo retorna false")
    void isValidProfessorCohort_nullCohort_returnsFalse() {
        assertThat(ProfessorCohortRule.isValidProfessorCohort(null)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "active,professor",
            "active,professor_read_only",
            "Active,Professor",
            "ACTIVE,Professor_Read_Only",
            "Active,PROFESSOR"
    })
    @DisplayName("Manejo sin distinguir mayúsculas y minúsculas para estado y rol docente")
    void isValidProfessorCohort_caseInsensitive_returnsTrue(String statusAndRole) {
        String[] parts = statusAndRole.split(",");
        CourseCohortItemResponseDto cohort = cohort("cohort-1", parts[0], parts[1]);
        assertThat(ProfessorCohortRule.isValidProfessorCohort(cohort)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            " ACTIVE ;PROFESSOR",
            " active;PROFESSOR",
            "ACTIVE; PROFESSOR ",
            "ACTIVE;professor ",
            "ACTIVE;\tPROFESSOR_READ_ONLY"
    })
    @DisplayName("Estado o rol con espacios sin recortar no abre un mercado: se comparan tal como los envía Cursos")
    void isValidProfessorCohort_untrimmedStatusOrRole_returnsFalse(String statusAndRole) {
        String[] parts = statusAndRole.split(";");
        CourseCohortItemResponseDto cohort = cohort("cohort-1", parts[0], parts[1]);
        assertThat(ProfessorCohortRule.isValidProfessorCohort(cohort)).isFalse();
    }

    @Test
    @DisplayName("canManage retorna true solo para el rol PROFESSOR ya normalizado a mayúsculas")
    void canManage_professorRole_returnsTrue() {
        assertThat(ProfessorCohortRule.canManage("PROFESSOR")).isTrue();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"PROFESSOR_READ_ONLY", "professor_read_only", "GESTOR", "STUDENT", "ADMIN", " ",
            "professor", "Professor", " PROFESSOR "})
    @DisplayName("canManage retorna false para roles de solo lectura, gestor, alumno o nulos")
    void canManage_nonWritableRoles_returnsFalse(String role) {
        assertThat(ProfessorCohortRule.canManage(role)).isFalse();
    }

    private static CourseCohortItemResponseDto cohort(String id, String status, String role) {
        return new CourseCohortItemResponseDto(id, "Base " + id, status, "2026-04-01", "2026-12-01", role, "INV-1");
    }
}
