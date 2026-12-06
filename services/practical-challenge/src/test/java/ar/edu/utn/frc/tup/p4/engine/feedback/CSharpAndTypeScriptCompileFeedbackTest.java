package ar.edu.utn.frc.tup.p4.engine.feedback;

import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Los errores de {@code csc} y de {@code tsc} llegan al alumno con archivo, línea, columna y una explicación en
 * español, como los de {@code javac}, en lugar de la salida cruda del compilador.
 */
class CSharpAndTypeScriptCompileFeedbackTest {

    private final FeedbackGenerator generator = new FeedbackGenerator();

    @Test
    void aCSharpErrorIsLocatedAndExplained() {
        List<FeedbackItem> items = compile("Program.cs(7,22): error CS1002: ; expected [/work/App.csproj]\n"
                + "Program.cs(9,5): error CS0103: The name 'total' does not exist in the current context "
                + "[/work/App.csproj]\n");

        assertThat(items).hasSize(2);
        assertThat(items.get(0).file()).isEqualTo("Program.cs");
        assertThat(items.get(0).line()).isEqualTo(7);
        assertThat(items.get(0).column()).isEqualTo(22);
        assertThat(items.get(0).message()).isEqualTo("No compila: en Program.cs, línea 7, columna 22: falta un punto"
                + " y coma ';'.");
        assertThat(items.get(0).messageKey()).isEqualTo("compile.semicolonExpected");
        assertThat(items.get(1).message()).isEqualTo("No compila: en Program.cs, línea 9, columna 5: el nombre 'total'"
                + " no existe en este contexto; revisá cómo lo escribiste y si falta declararlo o importarlo.");
        assertThat(items.get(1).messageKey()).isEqualTo("compile.nameNotFound");
        assertThat(items.get(1).messageArgs()).containsExactly("total");
        assertThat(items).extracting(FeedbackItem::message).noneMatch(text -> text.contains("csproj"));
    }

    @Test
    void aTypeScriptErrorIsLocatedAndExplainedInBothFormatsOfTsc() {
        List<FeedbackItem> items = compile("src/app/students.component.ts(12,5): error TS2304: Cannot find name"
                + " 'total'.\nsrc/app/students.component.ts:20:9 - error TS2322: Type 'string' is not assignable to"
                + " type 'number'.\n");

        assertThat(items).hasSize(2);
        assertThat(items.get(0).file()).isEqualTo("students.component.ts");
        assertThat(items.get(0).line()).isEqualTo(12);
        assertThat(items.get(0).messageKey()).isEqualTo("compile.nameNotFound");
        assertThat(items.get(1).line()).isEqualTo(20);
        assertThat(items.get(1).message()).contains("tipos incompatibles: string no se puede convertir a number");
    }

    @Test
    void aCodeWeDoNotKnowKeepsItsLocationAndTheOriginalMessage() {
        List<FeedbackItem> items = compile("Main.cs(3,1): error CS9999: Something nobody has seen before\n");

        assertThat(items).hasSize(1);
        assertThat(items.getFirst().line()).isEqualTo(3);
        assertThat(items.getFirst().message()).contains("Something nobody has seen before");
        assertThat(items.getFirst().messageKey()).isNull();
    }

    @Test
    void aWarningIsNotACompileError() {
        List<FeedbackItem> items = compile("Main.cs(3,1): warning CS0168: The variable 'x' is declared but never used\n");

        assertThat(items).hasSize(1);
        assertThat(items.getFirst().category()).isEqualTo("COMPILE_UNKNOWN");
    }

    @Test
    void theJavaErrorsAndTheOutputWeDoNotRecognizeKeepTheirFeedback() {
        List<FeedbackItem> java = compile("Main.java:7: error: ';' expected\n        int total = 1\n"
                + "                     ^\n1 error\n");
        List<FeedbackItem> node = compile("/work/src/app.js:7\n  const total = ;\nSyntaxError: Unexpected token ';'\n");

        assertThat(java.getFirst().message()).isEqualTo("No compila: en Main.java, línea 7: falta un punto y coma ';'.");
        assertThat(node).hasSize(1);
        assertThat(node.getFirst().category()).isEqualTo("COMPILE_UNKNOWN");
    }

    @Test
    void everyNewKeyExistsInSpanishAndInEnglishWithTheSamePlaceholders() {
        FeedbackMessages spanish = new FeedbackMessages(Locale.forLanguageTag("es"));
        FeedbackMessages english = new FeedbackMessages(Locale.forLanguageTag("en"));
        for (String key : List.of("compile.syntaxExpected", "compile.nameNotFound", "compile.typeNotFound",
                "compile.noDefinition", "compile.propertyNotFound", "compile.moduleNotFound", "compile.implicitAny",
                "compile.argumentTypeMismatch", "criteria.summary.met", "criteria.summary.partial",
                "criteria.summary.notApplicable", "criteria.summary.pending", "criteria.grouped", "criteria.why",
                "criteria.how", "criteria.short_functions.why", "criteria.clear_naming.how",
                "criteria.required_endpoints.how", "criteria.sql_no_select_star.how")) {
            assertThat(spanish.find(key)).as(key).isPresent();
            assertThat(english.find(key)).as(key).isPresent();
            assertThat(spanish.get(key, "X", "Y", "Z")).as(key).doesNotContain("{");
            assertThat(english.get(key, "X", "Y", "Z")).as(key).doesNotContain("{");
        }
    }

    private List<FeedbackItem> compile(String output) {
        return generator.generateItems(FeedbackInput.builder().status(EngineResultStatus.NO_COMPILE)
                .dimensionResults(List.of()).testsTotal(0).compilationError(output).build());
    }
}
