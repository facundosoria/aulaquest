package ar.edu.utn.frc.tup.p4.criteria.check.csharp;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaConfiguration;
import ar.edu.utn.frc.tup.p4.criteria.check.CheckInput;
import ar.edu.utn.frc.tup.p4.criteria.check.CriterionCheck;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionStatus;
import ar.edu.utn.frc.tup.p4.criteria.model.ParamSpec;
import ar.edu.utn.frc.tup.p4.criteria.tool.cpd.CSharpDuplication;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The duplication criterion for C#: its own tokenizer, the same rules and the same score as for CPD. */
class CSharpDuplicationTest {

    private static final String FIRST = """
            namespace Copy
            {
                public class First
                {
                    public int Calculate(int value)
                    {
                        int total = 0;
                        for (int index = 0; index < value; index++)
                        {
                            total += index * 2;
                            total -= index / 3;
                        }
                        return total;
                    }
                }
            }
            """;

    private static final String SECOND = """
            namespace Copy
            {
                // The same body with another name, other comments and other layout.
                public class Second
                {
                      public int Calculate(int value)
                      {
                            int total = 0;
                            for (int index = 0; index < value; index++)
                            {
                                  total += index * 2;
                                  total -= index / 3;
                            }
                            return total;
                      }
                }
            }
            """;

    private static final String DIFFERENT = """
            namespace Copy
            {
                public class Other
                {
                    public string Describe(int value)
                    {
                        switch (value)
                        {
                            case 0:
                                return "zero";
                            default:
                                return "many";
                        }
                    }
                }
            }
            """;

    private final CriteriaConfiguration config = new CriteriaConfiguration();

    @Test
    void aProjectWithoutRepeatedBlocksScoresOneHundred() {
        CriterionOutcome outcome = run(List.of(file("src/First.cs", FIRST), file("src/Other.cs", DIFFERENT)),
                Map.of());

        assertThat(outcome.status()).isEqualTo(CriterionStatus.COMPLETED);
        assertThat(outcome.score()).isEqualByComparingTo("100.00");
        assertThat(outcome.evidence()).isEmpty();
        assertThat(outcome.tool()).isEqualTo(CSharpDuplication.TOOL);
        assertThat(outcome.interpretation()).anyMatch(line -> line.contains("tokenizador de C#"));
    }

    @Test
    void aRepeatedBlockIsFoundEvenWithOtherNamesCommentsAndLayout() {
        CriterionOutcome outcome = run(List.of(file("src/First.cs", FIRST), file("src/Second.cs", SECOND)),
                Map.of("min_tokens", 20, "max_duplicated_percent", 10));

        assertThat(outcome.status()).isEqualTo(CriterionStatus.COMPLETED);
        assertThat(outcome.measures().get("duplicated_blocks")).isNotEqualTo("0");
        assertThat(Double.parseDouble(outcome.measures().get("duplicated_percent"))).isGreaterThan(0);
        assertThat(outcome.score()).isBetween(java.math.BigDecimal.ZERO, java.math.BigDecimal.valueOf(100));
        assertThat(outcome.evidence()).isNotEmpty();
        assertThat(outcome.evidence().get(0).rule()).isEqualTo("duplicated_block");
        assertThat(outcome.evidence().get(0).message()).contains("repetido en");
    }

    @Test
    void aLimitOfOneHundredPercentAcceptsAnyDuplication() {
        CriterionOutcome outcome = run(List.of(file("src/First.cs", FIRST), file("src/Second.cs", SECOND)),
                Map.of("min_tokens", 20, "max_duplicated_percent", 100));

        assertThat(outcome.score()).isEqualByComparingTo("100.00");
    }

    @Test
    void onlyCSharpFilesAreCompared() {
        CriterionOutcome outcome = run(List.of(file("src/First.cs", FIRST), file("src/Copy.java", FIRST)),
                Map.of("min_tokens", 20));

        assertThat(outcome.status()).isEqualTo(CriterionStatus.COMPLETED);
        assertThat(outcome.score()).isEqualByComparingTo("100.00");
        assertThat(outcome.measures()).containsEntry("code_lines", "16");
    }

    @Test
    void aProjectOfTextFilesDoesNotApply() {
        CriterionOutcome outcome = run(List.of(file("README.md", "# hello")), Map.of());

        assertThat(outcome.status()).isEqualTo(CriterionStatus.NOT_APPLICABLE);
        assertThat(outcome.score()).isNull();
    }

    @Test
    void aProjectOverTheCharacterLimitIsPending() {
        String huge = "//" + "x".repeat(1_100_000);
        CriterionOutcome outcome = run(List.of(file("a.cs", huge), file("b.cs", huge), file("c.cs", huge)),
                Map.of());

        assertThat(outcome.status()).isEqualTo(CriterionStatus.PENDING);
        assertThat(outcome.score()).isNull();
    }

    private CriterionOutcome run(List<SourceFile> files, Map<String, Object> overrides) {
        CriterionCheck check = config.noDuplicatedCodeCriterion();
        Map<String, Object> params = new LinkedHashMap<>();
        for (ParamSpec spec : check.descriptor().params()) {
            params.put(spec.id(), spec.defaultValue());
        }
        params.putAll(overrides);
        return check.evaluate(new CheckInput(ProgrammingLanguage.CSHARP, files, params));
    }

    private SourceFile file(String path, String content) {
        return SourceFile.builder().path(path).content(content).build();
    }
}
