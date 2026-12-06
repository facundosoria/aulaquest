package ar.edu.utn.frc.tup.p4.criteria.check.java;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaConfiguration;
import ar.edu.utn.frc.tup.p4.criteria.check.CheckInput;
import ar.edu.utn.frc.tup.p4.criteria.check.CriterionCheck;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionStatus;
import ar.edu.utn.frc.tup.p4.criteria.model.ParamSpec;
import ar.edu.utn.frc.tup.p4.criteria.tool.cpd.CpdEngine;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Duplication with CPD in three languages, and the Java criteria read with JavaParser. */
class DuplicationAndOopCriteriaTest {

    private final CriteriaConfiguration config = new CriteriaConfiguration();

    @Test
    void duplicatedJavaCodeIsFoundAcrossFilesAndScored() {
        CriterionOutcome outcome = run(config.noDuplicatedCodeCriterion(), ProgrammingLanguage.JAVA,
                JavaSamples.duplicated(), Map.of("min_tokens", 30));

        assertThat(outcome.status()).isEqualTo(CriterionStatus.COMPLETED);
        assertThat(outcome.tool()).isEqualTo("cpd");
        assertThat(outcome.measures()).containsEntry("duplicated_blocks", "1");
        assertThat(outcome.evidence()).hasSize(1);
        assertThat(outcome.evidence().get(0).file()).isEqualTo("src/main/java/demo/First.java");
        assertThat(outcome.evidence().get(0).message()).contains("First.java").contains("Second.java");
        // Both copies (13 code lines each) are duplicated out of 13 + 13 + 5 code lines of the project.
        assertThat(outcome.measures().get("duplicated_lines")).isEqualTo("26");
        assertThat(outcome.measures().get("code_lines")).isEqualTo("31");
        assertThat(outcome.measures().get("duplicated_percent")).isEqualTo("83.87");
        assertThat(outcome.score()).isEqualByComparingTo("17.92");
    }

    @Test
    void theDuplicationLimitDecidesWhereThePenaltyStarts() {
        Map<String, Object> permissive = Map.of("min_tokens", 30, "max_duplicated_percent", 100);
        Map<String, Object> strict = Map.of("min_tokens", 30, "max_duplicated_percent", 0);

        assertThat(run(config.noDuplicatedCodeCriterion(), ProgrammingLanguage.JAVA, JavaSamples.duplicated(),
                permissive).score()).isEqualByComparingTo("100.00");
        assertThat(run(config.noDuplicatedCodeCriterion(), ProgrammingLanguage.JAVA, JavaSamples.duplicated(),
                strict).score()).isEqualByComparingTo("16.13");
    }

    @Test
    void aSmallerBlockThanTheMinimumIsNotReported() {
        CriterionOutcome outcome = run(config.noDuplicatedCodeCriterion(), ProgrammingLanguage.JAVA,
                JavaSamples.duplicated(), Map.of("min_tokens", 500));

        assertThat(outcome.score()).isEqualByComparingTo("100.00");
        assertThat(outcome.evidence()).isEmpty();
    }

    @Test
    void aCleanProjectHasNoDuplication() {
        CriterionOutcome outcome = run(config.noDuplicatedCodeCriterion(), ProgrammingLanguage.JAVA,
                JavaSamples.clean(), Map.of("min_tokens", 30));

        assertThat(outcome.score()).isEqualByComparingTo("100.00");
        assertThat(outcome.measures()).containsEntry("duplicated_lines", "0");
    }

    @Test
    void duplicationIsAlsoFoundInJavaScriptAndTypeScript() {
        String block = "function total(values) {\n  let sum = 0;\n  for (let index = 0; index < values.length; "
                + "index++) {\n    if (values[index] > 10) {\n      sum += values[index] * 2;\n    } else {\n"
                + "      sum -= values[index];\n    }\n  }\n  return sum;\n}\n";
        List<SourceFile> js = List.of(file("a.js", block), file("b.js", block.replace("total", "other")));
        List<SourceFile> ts = List.of(file("a.ts", block), file("b.ts", block.replace("total", "other")));

        CriterionOutcome javascript = run(config.noDuplicatedCodeCriterion(), ProgrammingLanguage.JAVASCRIPT, js,
                Map.of("min_tokens", 30));
        CriterionOutcome typescript = run(config.noDuplicatedCodeCriterion(), ProgrammingLanguage.TYPESCRIPT, ts,
                Map.of("min_tokens", 30));

        assertThat(javascript.measures().get("duplicated_lines")).isNotEqualTo("0");
        assertThat(javascript.evidence()).isNotEmpty();
        assertThat(typescript.measures().get("duplicated_lines")).isNotEqualTo("0");
        assertThat(typescript.score()).isLessThan(java.math.BigDecimal.valueOf(100));
    }

    @Test
    void duplicationIgnoresCommentsAndLayout() {
        String compact = "class A { int f(int[] x){int s=0; for(int i=0;i<x.length;i++){ if(x[i]>3){ s+=x[i]*2; } "
                + "else { s-=x[i]; } } return s;} }";
        String spread = "class B {\n  // different comment\n  int f(int[] x) {\n    int s = 0;\n    for (int i = 0; "
                + "i < x.length; i++) {\n      if (x[i] > 3) {\n        s += x[i] * 2;\n      } else {\n"
                + "        s -= x[i];\n      }\n    }\n    return s;\n  }\n}\n";

        CriterionOutcome outcome = run(config.noDuplicatedCodeCriterion(), ProgrammingLanguage.JAVA,
                List.of(file("A.java", compact), file("B.java", spread)), Map.of("min_tokens", 30));

        assertThat(outcome.evidence()).hasSize(1);
    }

    @Test
    void duplicationIsPendingWhenTheProjectIsOverTheLimits() {
        List<SourceFile> huge = new ArrayList<>();
        for (int index = 0; index <= CpdEngine.MAX_FILES; index++) {
            huge.add(file("f" + index + ".js", "let a" + index + " = 1;\n"));
        }

        CriterionOutcome outcome = run(config.noDuplicatedCodeCriterion(), ProgrammingLanguage.JAVASCRIPT, huge,
                Map.of());

        assertThat(outcome.status()).isEqualTo(CriterionStatus.PENDING);
        assertThat(outcome.tool()).isEqualTo("cpd");
        assertThat(outcome.score()).isNull();
    }

    @Test
    void duplicationDoesNotApplyWithoutCodeOfTheLanguage() {
        CriterionOutcome outcome = run(config.noDuplicatedCodeCriterion(), ProgrammingLanguage.JAVASCRIPT,
                List.of(file("README.md", "# hola")), Map.of());

        assertThat(outcome.status()).isEqualTo(CriterionStatus.NOT_APPLICABLE);
    }

    @Test
    void inheritanceCountsInterfacesAbstractClassesSubclassesAndImplementations() {
        CriterionOutcome outcome = run(config.inheritancePolymorphismCriterion(), ProgrammingLanguage.JAVA,
                JavaSamples.oop(), Map.of("min_interfaces", 1, "min_abstract_classes", 1, "min_subclasses", 2,
                        "min_implementations", 2));

        assertThat(outcome.measures()).containsEntry("interfaces", "1").containsEntry("abstract_classes", "1")
                .containsEntry("subclasses", "2").containsEntry("implementations", "2");
        assertThat(outcome.score()).isEqualByComparingTo("100.00");
        assertThat(outcome.evidence()).isEmpty();
        assertThat(outcome.tool()).isEqualTo("javaparser");
        assertThat(outcome.toolVersion()).isEqualTo(JavaProject.version()).isNotEqualTo("unknown");
    }

    @Test
    void inheritanceGivesPartialCreditForAnUnmetMinimum() {
        CriterionOutcome outcome = run(config.inheritancePolymorphismCriterion(), ProgrammingLanguage.JAVA,
                JavaSamples.oop(), Map.of("min_interfaces", 2, "min_abstract_classes", 1, "min_subclasses", 4,
                        "min_implementations", 0));

        // interfaces 1/2, abstract 1/1, subclasses 2/4: the mean of 0.5, 1 and 0.5 is 0.6667.
        assertThat(outcome.score()).isEqualByComparingTo("66.67");
        assertThat(outcome.evidence()).extracting(evidence -> evidence.message()).containsExactly(
                "Se pedían al menos 2 interfaces y hay 1", "Se pedían al menos 4 clases que heredan de otra y hay 2");
    }

    @Test
    void inheritanceIsNotApplicableWhenTheRubricAsksForNothing() {
        CriterionOutcome outcome = run(config.inheritancePolymorphismCriterion(), ProgrammingLanguage.JAVA,
                JavaSamples.oop(), Map.of("min_subclasses", 0));

        assertThat(outcome.status()).isEqualTo(CriterionStatus.NOT_APPLICABLE);
    }

    @Test
    void aProjectWithoutAnyInheritanceScoresZeroWhenItIsRequired() {
        CriterionOutcome outcome = run(config.inheritancePolymorphismCriterion(), ProgrammingLanguage.JAVA,
                JavaSamples.clean(), Map.of());

        assertThat(outcome.score()).isEqualByComparingTo("0.00");
        assertThat(outcome.measures()).containsEntry("subclasses", "0");
    }

    @Test
    void studentTestsAreCountedByTheirAnnotations() {
        CriterionOutcome enough = run(config.studentTestsCriterion(), ProgrammingLanguage.JAVA,
                JavaSamples.withTests(), Map.of("min_tests", 3));
        CriterionOutcome missing = run(config.studentTestsCriterion(), ProgrammingLanguage.JAVA,
                JavaSamples.withTests(), Map.of("min_tests", 4));
        CriterionOutcome none = run(config.studentTestsCriterion(), ProgrammingLanguage.JAVA,
                JavaSamples.clean(), Map.of("min_tests", 3));

        assertThat(enough.measures()).containsEntry("tests", "3").containsEntry("test_files", "1");
        assertThat(enough.score()).isEqualByComparingTo("100.00");
        assertThat(missing.score()).isEqualByComparingTo("75.00");
        assertThat(missing.evidence()).hasSize(1);
        assertThat(none.score()).isEqualByComparingTo("0.00");
        assertThat(none.measures()).containsEntry("tests", "0");
    }

    @Test
    void theSameInputGivesTheSameOutcome() {
        for (CriterionCheck check : List.of(config.noDuplicatedCodeCriterion(), config.inheritancePolymorphismCriterion(),
                config.studentTestsCriterion())) {
            assertThat(run(check, ProgrammingLanguage.JAVA, JavaSamples.duplicated(), Map.of()))
                    .isEqualTo(run(check, ProgrammingLanguage.JAVA, JavaSamples.duplicated(), Map.of()));
        }
    }

    private CriterionOutcome run(CriterionCheck check, ProgrammingLanguage language, List<SourceFile> files,
            Map<String, Object> overrides) {
        Map<String, Object> params = new LinkedHashMap<>();
        for (ParamSpec spec : check.descriptor().params()) {
            params.put(spec.id(), spec.defaultValue());
        }
        params.putAll(overrides);
        return check.evaluate(new CheckInput(language, files, params));
    }

    private SourceFile file(String path, String content) {
        return SourceFile.builder().path(path).content(content).build();
    }
}
