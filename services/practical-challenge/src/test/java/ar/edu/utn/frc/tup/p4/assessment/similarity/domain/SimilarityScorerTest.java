package ar.edu.utn.frc.tup.p4.assessment.similarity.domain;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** The score and the matched fragments of two submissions. */
class SimilarityScorerTest {

    private static final int K = 12;
    private static final int W = 8;
    private static final int MIN_TOKENS = 100;
    private static final int MIN_MATCH = 30;
    private static final int MAX_FRAGMENTS = 20;
    private static final SimilarityScorer.Rules RULES = new SimilarityScorer.Rules(MIN_TOKENS, K, W, MIN_MATCH,
            MAX_FRAGMENTS);

    private static FingerprintSet of(String path, String code) {
        return SourceFingerprinter.fingerprint(List.of(new SourceText(path, code)), Set.of(), K, W);
    }

    private static Optional<SimilarityScorer.Comparison> compare(FingerprintSet first, FingerprintSet second) {
        return SimilarityScorer.compare(first, second, Set.of(), RULES);
    }

    private static String independentSolution() {
        StringBuilder code = new StringBuilder("class Other {\n");
        for (int index = 0; index < 30; index++) {
            code.append("  void run").append(index).append("(String s) {\n    while (s.length() > ").append(index)
                    .append(") {\n      s = s.substring(1);\n      System.out.println(s + \"x\");\n    }\n  }\n");
        }
        return code.append("}\n").toString();
    }

    private static String parserSolution() {
        StringBuilder code = new StringBuilder("class Parser {\n");
        for (int index = 0; index < 30; index++) {
            code.append("  Map<String, Integer> parse").append(index).append("(List<String> lines) {\n")
                    .append("    Map<String, Integer> out = new HashMap<>();\n    try {\n")
                    .append("      String[] parts = lines.get(").append(index).append(").split(\",\");\n")
                    .append("      out.put(parts[0], Integer.parseInt(parts[1]));\n")
                    .append("    } catch (NumberFormatException e) {\n      throw new IllegalStateException(e);\n")
                    .append("    }\n    return out;\n  }\n");
        }
        return code.append("}\n").toString();
    }

    @Test
    void renamingVariablesKeepsTheSimilarityHigh() {
        FingerprintSet first = of("A.java", SourceFingerprinterTest.solution("a"));
        FingerprintSet renamed = of("B.java", SourceFingerprinterTest.solution("qq"));

        Optional<SimilarityScorer.Comparison> comparison = compare(first, renamed);

        assertThat(comparison).isPresent();
        assertThat(comparison.get().score()).isGreaterThan(0.95);
        assertThat(comparison.get().fragments()).isNotEmpty();
        assertThat(comparison.get().fragments().get(0).fileA()).isEqualTo("A.java");
        assertThat(comparison.get().fragments().get(0).fileB()).isEqualTo("B.java");
    }

    @Test
    void aContinuousCopyIsOneFragmentAndNotManySmallPieces() {
        FingerprintSet first = of("A.java", SourceFingerprinterTest.solution("a"));
        FingerprintSet second = of("B.java", SourceFingerprinterTest.solution("b"));

        List<MatchedFragment> fragments = compare(first, second).orElseThrow().fragments();

        assertThat(fragments).hasSize(1);
        assertThat(fragments.get(0).linesA()).isGreaterThan(80);
    }

    @Test
    void twoIndependentSolutionsScoreLow() {
        FingerprintSet first = of("A.java", SourceFingerprinterTest.solution("a"));
        FingerprintSet other = of("B.java", independentSolution());

        Optional<SimilarityScorer.Comparison> comparison = compare(first, other);

        assertThat(comparison.map(SimilarityScorer.Comparison::score).orElse(0.0)).isLessThan(0.10);
    }

    @Test
    void aShortCoincidenceDoesNotCountButTheSameStretchLongerDoes() {
        String shared = "if (value > limit) { total = total + value; }\n";
        String first = independentSolution().replace("class Other {", "class Other {\n" + shared);
        String second = SourceFingerprinterTest.solution("b") + shared;

        assertThat(compare(of("A.java", first), of("B.java", second))).isEmpty();
        String longer = shared.repeat(6);
        Optional<SimilarityScorer.Comparison> copied = compare(
                of("A.java", independentSolution().replace("class Other {", "class Other {\n" + longer)),
                of("B.java", SourceFingerprinterTest.solution("b") + longer));
        assertThat(copied).isPresent();
        assertThat(copied.get().fragments()).isNotEmpty();
    }

    @Test
    void aCopyWithALineAddedInTheMiddleStaysHigh() {
        String original = SourceFingerprinterTest.solution("a");
        int middle = original.indexOf("int aCalc6");
        String edited = original.substring(0, middle) + "int extra = 0;\n" + original.substring(middle);

        double score = compare(of("A.java", original), of("B.java", edited)).orElseThrow().score();

        assertThat(score).isGreaterThan(0.80);
    }

    private static String accessors(String type, int count) {
        StringBuilder code = new StringBuilder("class " + type + " {\n");
        for (int index = 0; index < count; index++) {
            code.append("  private String f").append(index).append(";\n");
        }
        for (int index = 0; index < count; index++) {
            code.append("  public String getF").append(index).append("() {\n    return this.f").append(index)
                    .append(";\n  }\n  public void setF").append(index).append("(String value) {\n    this.f")
                    .append(index).append(" = value;\n  }\n");
        }
        return code.append("}\n").toString();
    }

    @Test
    void aCopyOfRepetitiveCodeIsFollowedAlongItsAlignmentAndScoresAsACopy() {
        FingerprintSet copied = of("A.java", accessors("Person", 20) + independentSolution());
        FingerprintSet original = of("B.java", "class Lead {}\n" + accessors("Client", 20)
                + SourceFingerprinterTest.solution("z"));

        Optional<SimilarityScorer.Comparison> comparison = compare(copied, original);

        assertThat(comparison).isPresent();
        assertThat(comparison.get().fragments().get(0).linesA()).isGreaterThan(60);
    }

    @Test
    void fingerprintsCommonToTheClassAreIgnored() {
        FingerprintSet first = of("A.java", SourceFingerprinterTest.solution("a"));
        FingerprintSet second = of("B.java", SourceFingerprinterTest.solution("b"));
        Set<Long> everything = first.prints().stream().map(Fingerprint::hash).collect(Collectors.toSet());

        assertThat(SimilarityScorer.compare(first, second, everything, RULES)).isEmpty();
    }

    @Test
    void aSolutionTooSmallToJudgeIsNotComparedAtAll() {
        FingerprintSet tiny = of("A.java", "int a = 1; int b = 2;");
        FingerprintSet normal = of("B.java", SourceFingerprinterTest.solution("a"));

        assertThat(compare(tiny, normal)).isEmpty();
        assertThat(compare(normal, tiny)).isEmpty();
    }

    @Test
    void theScoreIsSymmetricAndAWholeCopyInsideABiggerSubmissionScoresAsACopy() {
        FingerprintSet bigger = of("A.java", SourceFingerprinterTest.solution("a") + independentSolution());
        FingerprintSet copied = of("B.java", SourceFingerprinterTest.solution("b"));

        double forward = compare(bigger, copied).orElseThrow().score();
        double backward = compare(copied, bigger).orElseThrow().score();

        assertThat(forward).isEqualTo(backward);
        assertThat(forward).isGreaterThan(0.95);
    }

    @Test
    void aPartialCopyScoresTheShareOfTheSmallerSubmission() {
        String own = independentSolution();
        String half = SourceFingerprinterTest.solution("a");
        FingerprintSet first = of("A.java", half + own);
        FingerprintSet second = of("B.java", SourceFingerprinterTest.solution("b") + parserSolution());

        double score = compare(first, second).orElseThrow().score();

        assertThat(score).isBetween(0.3, 0.9);
    }

    @Test
    void keepsAtMostTheRequestedFragmentsLongestFirst() {
        String first = SourceFingerprinterTest.solution("a") + independentSolution()
                + SourceFingerprinterTest.solution("c");
        String second = SourceFingerprinterTest.solution("b") + "class Gap { int g; }\n"
                + SourceFingerprinterTest.solution("d");

        List<MatchedFragment> all = compare(of("A.java", first), of("B.java", second)).orElseThrow().fragments();
        List<MatchedFragment> one = SimilarityScorer.compare(of("A.java", first), of("B.java", second), Set.of(),
                new SimilarityScorer.Rules(MIN_TOKENS, K, W, MIN_MATCH, 1)).orElseThrow().fragments();

        assertThat(all.size()).isGreaterThan(1);
        assertThat(one).hasSize(1);
        assertThat(one.get(0).linesA()).isEqualTo(all.get(0).linesA());
    }

    @Test
    void fragmentsCarryTheirSnippetsAndSerializeInSnakeCase() {
        MatchedFragment fragment = new MatchedFragment("A.java", 1, 3, "B.java", 4, 6, null, null)
                .withSnippets("one", "two");

        assertThat(fragment.snippetA()).isEqualTo("one");
        assertThat(fragment.snippetB()).isEqualTo("two");
        assertThat(fragment.linesA()).isEqualTo(3);
    }
}
