package ar.edu.utn.frc.tup.p4.engine.feedback;

import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.JavaStaticAnalyzer;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FeedbackLocalizerTest {
    @Test
    void preservesStoredTextWhenMessageArgumentsAreIncomplete() {
        FeedbackItem item = FeedbackItem.forCase("CASE_FAILED", FeedbackSeverity.ERROR, "public", "Stored text")
                .withMessage("feedback.case.failed");
        FeedbackItem shortArguments = FeedbackItem.general(FeedbackSource.STATIC, "NESTING", FeedbackSeverity.WARNING,
                DimensionType.COMPLEXITY, "Stored observation").withMessage("static.nesting", 3);
        for (String language : List.of("es", "en")) {
            assertEquals(item, FeedbackLocalizer.localize(List.of(item), language).get(0));
            assertEquals(shortArguments, FeedbackLocalizer.localize(List.of(shortArguments), language).get(0));
        }
    }

    @Test
    void localizingKeepsTheLanguageIndependentCodeAndParams() {
        FeedbackItem item = FeedbackItem.forCase("CASE_FAILED", FeedbackSeverity.ERROR, "public", "stored")
                .withMessage("feedback.case.failed", "public");
        for (String language : List.of("es", "en")) {
            FeedbackItem localized = FeedbackLocalizer.localize(List.of(item), language).get(0);
            assertEquals("PRACTICAL_FEEDBACK_CASE_FAILED", localized.code());
            assertEquals("public", localized.params().get("caseName"));
        }
    }

    @Test
    void resolvesLanguageDeterministically() {
        assertEquals("en", FeedbackLocalizer.language("es-AR;q=0.4,en-US;q=0.9").getLanguage());
        assertEquals("es", FeedbackLocalizer.language(null).getLanguage());
        assertEquals("es", FeedbackLocalizer.language("fr").getLanguage());
        assertEquals("es", FeedbackLocalizer.language("en;q=0").getLanguage());
    }

    @Test
    void preservesLegacyAndUnknownKeys() {
        FeedbackItem legacy = FeedbackItem.general(FeedbackSource.STATIC, "LEGACY", FeedbackSeverity.INFO,
                DimensionType.STYLE, "Stored text");
        assertEquals(legacy, FeedbackLocalizer.localize(List.of(legacy), "en").get(0));
        FeedbackItem unknown = legacy.withMessage("missing.key", "argument");
        assertEquals(unknown, FeedbackLocalizer.localize(List.of(unknown), "en").get(0));
    }

    @Test
    void localizesCopiesAndPreservesLiteralArguments() {
        FeedbackItem item = FeedbackItem.forCase("CASE_FAILED", FeedbackSeverity.ERROR, "a'{0}", "fallback")
                .withMessage("feedback.case.failed", "a'{0}");
        assertEquals("Case «a'{0}» did not pass.", FeedbackLocalizer.localize(List.of(item), "en").get(0).message());
        assertEquals("No pasó el caso «a'{0}».", FeedbackLocalizer.localize(List.of(item), "es").get(0).message());
        assertEquals("fallback", item.message());
    }

    @Test
    void staticAnalysisPersistsSemanticArguments() {
        var report = new JavaStaticAnalyzer().analyze(List.of(SourceFile.builder().path("Main.java")
                .content("class Main { int solve(int value) { int tmp = value; return tmp; } }").build()));
        FeedbackItem item = report.getStyleIssues().get(0);
        assertNotNull(item.messageKey());
        FeedbackItem english = FeedbackLocalizer.localize(List.of(item), "en").get(0);
        assertTrue(english.message().contains("generic"));
        assertEquals(item.messageArgs(), english.messageArgs());
        assertEquals(item.file(), english.file());
    }

    @Test
    void localizesKnownCompilerDiagnosticsWithoutStoringRawOutput() {
        var items = new FeedbackGenerator().generateItems(FeedbackInput.builder()
                .status(ar.edu.utn.frc.tup.p4.engine.EngineResultStatus.NO_COMPILE)
                .compilationError("Main.java:4:22: error: ';' expected").build());
        var english = FeedbackLocalizer.localize(items, "en").get(0);
        assertEquals("Compilation failed: in Main.java, line 4, column 22: missing semicolon ';'.", english.message());
        assertEquals("compile.semicolonExpected", english.messageKey());
        assertTrue(english.messageArgs().isEmpty());
        var symbol = new FeedbackGenerator().generateItems(FeedbackInput.builder()
                .status(ar.edu.utn.frc.tup.p4.engine.EngineResultStatus.NO_COMPILE)
                .compilationError("Main.java:3: error: cannot find symbol\n  symbol: variable total").build()).get(0);
        assertEquals(List.of("variable", "total"), symbol.messageArgs());
        assertTrue(FeedbackLocalizer.localize(List.of(symbol), "en").get(0).message()
                .contains("cannot resolve variable 'total'"));
    }

    @Test
    void concurrentLanguagesDoNotShareLocale() {
        FeedbackItem item = FeedbackItem.forCase("CASE_FAILED", FeedbackSeverity.ERROR, "public", "fallback")
                .withMessage("feedback.case.failed", "public");
        try (var executor = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            var english = executor.submit(() -> FeedbackLocalizer.localize(List.of(item), "en").get(0).message());
            var spanish = executor.submit(() -> FeedbackLocalizer.localize(List.of(item), "es").get(0).message());
            assertEquals("Case «public» did not pass.", english.get());
            assertEquals("No pasó el caso «public».", spanish.get());
        } catch (Exception failure) {
            throw new AssertionError(failure);
        }
    }
}
