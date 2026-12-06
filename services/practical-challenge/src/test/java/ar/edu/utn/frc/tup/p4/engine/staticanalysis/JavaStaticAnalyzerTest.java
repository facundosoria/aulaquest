package ar.edu.utn.frc.tup.p4.engine.staticanalysis;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JavaStaticAnalyzerTest {

    private final JavaStaticAnalyzer analyzer = new JavaStaticAnalyzer();

    @Test
    void scoresAStraightLineMethodAtTheTopOnBothDimensions() {
        SourceFile file = SourceFile.builder()
                .path("Main.java")
                .content("""
                        public class Main {
                            public static void main(String[] args) {
                                int sum = add(2, 3);
                                System.out.println(sum);
                            }

                            public static int add(int first, int second) {
                                return first + second;
                            }
                        }
                        """)
                .build();

        StaticAnalysisReport report = analyzer.analyze(List.of(file));

        assertEquals(0, report.getComplexityScore().compareTo(BigDecimal.valueOf(100)));
        assertEquals(0, report.getStyleScore().compareTo(BigDecimal.valueOf(100)));
    }

    @Test
    void penalizesBranchingAndDeepNestingInTheComplexityScore() {
        SourceFile file = SourceFile.builder()
                .path("Branchy.java")
                .content("""
                        public class Branchy {
                            public static int classify(int value) {
                                if (value > 0) {
                                    if (value > 10) {
                                        for (int i = 0; i < value; i++) {
                                            if (i % 2 == 0 && value != i) {
                                                System.out.println(i);
                                            }
                                        }
                                    }
                                }
                                return value;
                            }
                        }
                        """)
                .build();

        StaticAnalysisReport report = analyzer.analyze(List.of(file));

        assertTrue(report.getComplexityScore().compareTo(BigDecimal.valueOf(100)) < 0);
        assertTrue(report.getComplexityFindings().size() > 0);
    }

    @Test
    void detectsADuplicateLiteralOnlyWhenBothFilesAreConsideredTogether() {
        SourceFile first = SourceFile.builder()
                .path("First.java")
                .content("""
                        public class First {
                            public static String label() {
                                return "shared-token";
                            }
                        }
                        """)
                .build();
        SourceFile second = SourceFile.builder()
                .path("Second.java")
                .content("""
                        public class Second {
                            public static String label() {
                                return "shared-token";
                            }
                        }
                        """)
                .build();

        StaticAnalysisReport combined = analyzer.analyze(List.of(first, second));
        StaticAnalysisReport singleFile = analyzer.analyze(List.of(first));

        assertTrue(combined.getStyleScore().compareTo(singleFile.getStyleScore()) < 0);
        assertTrue(combined.getStyleFindings().stream().anyMatch(finding -> finding.contains("veces")));
    }

    @Test
    void marksAParseFailureInsteadOfScoringAnUnparseableFile() {
        SourceFile file = SourceFile.builder().path("Broken.java").content("class {").build();

        StaticAnalysisReport report = analyzer.analyze(List.of(file));

        assertTrue(report.isParseFailure());
    }

    @Test
    void ignoresNonJavaFilesWhenDecidingWhetherParsingFailed() {
        SourceFile source = SourceFile.builder().path("Main.java").content("public class Main {}").build();
        SourceFile readme = SourceFile.builder().path("README.md").content("# Statement").build();
        SourceFile pom = SourceFile.builder().path("pom.xml").content("<project/>").build();

        StaticAnalysisReport report = analyzer.analyze(List.of(source, readme, pom));

        assertFalse(report.isParseFailure());
        assertEquals(0, report.getComplexityScore().compareTo(BigDecimal.valueOf(100)));
    }
}
