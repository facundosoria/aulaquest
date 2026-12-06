package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackItem;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSeverity;
import ar.edu.utn.frc.tup.p4.engine.feedback.FeedbackSource;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Lo que el alumno lee de los criterios del catálogo: un resumen propio en lugar del técnico, refuerzo cuando
 * cumple, los hallazgos del criterio de más peso primero, la explicación en el primero de cada regla y el resto
 * agrupado por archivo. El profesor sigue leyendo la evidencia completa.
 */
class StudentCriteriaFeedbackTest {

    private static final String SHORT = "Funciones cortas y simples [short_functions]: puntaje 50.00 (peso 25.00% del"
            + " bloque, 2 hallazgos) | pmd 7.28.0 | cobertura APPLICABLE | Se analizaron 1 archivos Java";

    private static final String NAMING = "Nombres claros y convenciones [clear_naming]: puntaje 100.00 (peso 50.00% del"
            + " bloque, 0 hallazgos) | pmd 7.28.0 | cobertura APPLICABLE";

    private static final String DEAD = "Sin código muerto [no_dead_code]: NOT_APPLICABLE: no hay nada que medir"
            + " | cobertura NOT_APPLICABLE";

    private static final String PENDING = "Manejo de errores [error_handling]: PENDING: la herramienta falló";

    private static final String SINGLE = "Funciones cortas y simples [short_functions]: puntaje 0.00 (peso 25.00% del"
            + " bloque, 1 hallazgo)";

    @Test
    void theStudentReadsHisOwnSummaryInsteadOfTheToolAndWeightDetails() {
        List<String> lines = StudentCriteriaFeedback.summaries(List.of(SHORT, NAMING, DEAD, PENDING, SINGLE));

        assertThat(lines).containsExactly(
                "Funciones cortas y simples: 50 de 100 (2 hallazgos).",
                "Nombres claros y convenciones: cumplido (100 de 100).",
                "Sin código muerto: no se midió en esta entrega.",
                "Manejo de errores: todavía no se pudo medir; lo revisa un docente.",
                "Funciones cortas y simples: 0 de 100 (1 hallazgo).");
        assertThat(String.join("\n", lines)).doesNotContain("pmd").doesNotContain("peso").doesNotContain("cobertura");
    }

    @Test
    void aLineThatIsNotACriterionSummaryIsLeftAsItIs() {
        assertThat(StudentCriteriaFeedback.summaries(List.of("otra cosa"))).containsExactly("otra cosa");
        assertThat(StudentCriteriaFeedback.summaries(null)).isNull();
    }

    @Test
    void theHeaviestCriterionComesFirstAndTheFirstFindingOfEachRuleIsExplained() {
        List<FeedbackItem> issues = List.of(
                issue("short_functions", "StatementCount", "a/Main.java", 3, "La función 'x' tiene 25 sentencias"),
                issue("clear_naming", "ShortVariable", "a/Main.java", 4, "El nombre 'a' es demasiado corto"),
                issue("clear_naming", "ShortVariable", "a/Main.java", 5, "El nombre 'b' es demasiado corto"));

        List<FeedbackItem> shown = StudentCriteriaFeedback.issues(List.of(
                "Nombres claros y convenciones [clear_naming]: puntaje 60.00 (peso 40.00% del bloque, 2 hallazgos)",
                "Funciones cortas y simples [short_functions]: puntaje 50.00 (peso 10.00% del bloque, 1 hallazgo)"),
                issues);

        assertThat(shown).extracting(FeedbackItem::category).containsExactly("clear_naming", "clear_naming",
                "short_functions");
        assertThat(shown.get(0).message()).startsWith("El nombre 'a' es demasiado corto. Por qué importa: ")
                .contains("Cómo mejorarlo: ");
        assertThat(shown.get(1).message()).isEqualTo("El nombre 'b' es demasiado corto");
        assertThat(shown.get(2).message()).contains("Por qué importa");
    }

    @Test
    void aRuleWithItsOwnTextUsesItInsteadOfTheOneOfTheCriterion() {
        List<FeedbackItem> shown = StudentCriteriaFeedback.issues(List.of(), List.of(
                issue("error_handling", "empty_catch", "src/a.js", 7, "El bloque catch está vacío"),
                issue("error_handling", "catch_generic", "src/a.js", 9, "Se captura Exception")));

        assertThat(shown.get(0).message()).contains("avisá del error, devolvé un valor alternativo");
        assertThat(shown.get(1).message()).contains("capturá la excepción más específica");
    }

    @Test
    void afterTheFirstFindingsTheRestIsGroupedByFile() {
        List<FeedbackItem> many = new ArrayList<>();
        for (int index = 0; index < 8; index++) {
            many.add(issue("clear_naming", "ShortVariable", index < 6 ? "a/One.java" : "a/Two.java", index + 1,
                    "El nombre 'v" + index + "' es demasiado corto"));
        }

        List<FeedbackItem> shown = StudentCriteriaFeedback.issues(List.of(
                "Nombres claros y convenciones [clear_naming]: puntaje 20.00 (peso 40.00% del bloque, 8 hallazgos)"),
                many);

        assertThat(shown).hasSize(StudentCriteriaFeedback.MAX_PER_CRITERION + 2);
        assertThat(shown.get(StudentCriteriaFeedback.MAX_PER_CRITERION).message())
                .isEqualTo("Y 1 hallazgo(s) más de «Nombres claros y convenciones» en a/One.java.");
        assertThat(shown.get(StudentCriteriaFeedback.MAX_PER_CRITERION + 1).message())
                .isEqualTo("Y 2 hallazgo(s) más de «Nombres claros y convenciones» en a/Two.java.");
        assertThat(shown.get(StudentCriteriaFeedback.MAX_PER_CRITERION).severity()).isEqualTo(FeedbackSeverity.INFO);
    }

    @Test
    void aFindingWithoutAKeyIsShownAsStoredBeforeTheKeysExisted() {
        FeedbackItem old = FeedbackItem.at(FeedbackSource.STATIC, "clear_naming", FeedbackSeverity.WARNING,
                DimensionType.CUSTOM_CRITERIA, new FeedbackItem.CodeLocation("a.java", null, 1, null), "viejo");

        assertThat(StudentCriteriaFeedback.issues(List.of(), List.of(old))).extracting(FeedbackItem::message)
                .containsExactly("viejo");
    }

    @Test
    void aComponentCriterionIsExplainedWithTheTextOfItsCriterion() {
        List<FeedbackItem> shown = StudentCriteriaFeedback.issues(List.of(), List.of(
                issue("clear_naming__web", "clear_naming", "web/a.ts", 3, "El nombre 'a' es demasiado corto")));

        assertThat(StudentCriteriaFeedback.baseId("clear_naming__web")).isEqualTo("clear_naming");
        assertThat(shown.getFirst().message()).contains("Por qué importa");
    }

    @Test
    void aComponentWhoseIdHasHyphensKeepsItsNameAndWeightInTheStudentView() {
        String technical = "Nombres claros y convenciones [clear_naming__web-api]: puntaje 50.00"
                + " (peso 25.00% del bloque, 2 hallazgos) | pmd 7.28.0 | cobertura APPLICABLE";
        List<FeedbackItem> shown = StudentCriteriaFeedback.issues(List.of(technical,
                "Funciones cortas y simples [short_functions]: puntaje 50.00 (peso 10.00% del bloque, 1 hallazgo)"),
                List.of(
                        issue("short_functions", "StatementCount", "a/Main.java", 3, "La función 'x' es larga"),
                        issue("clear_naming__web-api", "ShortVariable", "web-api/a.ts", 3,
                                "El nombre 'a' es demasiado corto"),
                        issue("clear_naming__web-api", "ShortVariable", "web-api/a.ts", 4,
                                "El nombre 'b' es demasiado corto")));

        assertThat(StudentCriteriaFeedback.summaries(List.of(technical)))
                .containsExactly("Nombres claros y convenciones: 50 de 100 (2 hallazgos).");
        assertThat(shown).extracting(FeedbackItem::category).containsExactly("clear_naming__web-api",
                "clear_naming__web-api", "short_functions");
        assertThat(shown.getFirst().message()).startsWith("El nombre 'a' es demasiado corto. Por qué importa: ");
    }

    @Test
    void theProfessorKeepsTheCompleteEvidence() {
        DimensionEvidence stored = new DimensionEvidence(List.of(SHORT), List.of(
                issue("short_functions", "StatementCount", "a/Main.java", 3, "La función 'x' tiene 25 sentencias")),
                null, null, null, null, null, null, null, null, null, null, null, null, null);

        assertThat(stored.forProfessor(DimensionType.CUSTOM_CRITERIA).findings()).containsExactly(SHORT);
        assertThat(stored.forStudent(DimensionType.CUSTOM_CRITERIA).findings()).containsExactly(
                "Funciones cortas y simples: 50 de 100 (2 hallazgos).");
        assertThat(stored.forProfessor(DimensionType.CUSTOM_CRITERIA).issues().getFirst().message())
                .isEqualTo("La función 'x' tiene 25 sentencias");
    }

    private static FeedbackItem issue(String criterion, String rule, String file, int line, String message) {
        return FeedbackItem.at(FeedbackSource.STATIC, criterion, FeedbackSeverity.WARNING,
                DimensionType.CUSTOM_CRITERIA, new FeedbackItem.CodeLocation(file, null, line, null), message)
                .withMessage("criteria." + StudentCriteriaFeedback.baseId(criterion) + "." + rule);
    }
}
