package ar.edu.utn.frc.tup.p4.assessment.similarity.domain;

import ar.edu.utn.frc.tup.p4.assessment.similarity.application.SimilarityReadPolicy;
import ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure.SimilarityProperties;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The calibration of winnow-v2 on a labelled class, with the production defaults: four independent solutions of
 * one exercise, two of them inside an Angular project with its generated files and different style sheets, a
 * renamed copy, and two partial copies. The class has nine submissions, fewer than the minimum for the common
 * filter, so this is the worst case: nothing is ignored as common. Independent solutions must never ask for
 * attention, a whole copy must ask to be opened first and a copy of half a solution must be worth a look. A change
 * to the algorithm or to the thresholds that breaks these bounds is a change of behavior, not a refactor.
 */
class SimilarityCorpusTest {

    private static final SimilarityProperties DEFAULTS =
            ar.edu.utn.frc.tup.p4.assessment.similarity.SimilaritySettings.defaults();
    private static final SimilarityReadPolicy LEVELS =
            ar.edu.utn.frc.tup.p4.assessment.similarity.SimilaritySettings.readPolicy();
    private static final List<List<String>> INDEPENDENT = List.of(List.of("s1", "s2"), List.of("s1", "s3"),
            List.of("s1", "s4"), List.of("s2", "s3"), List.of("s2", "s4"), List.of("s3", "s4"),
            List.of("angular_s1", "angular_s3"), List.of("angular_s1", "s2"), List.of("angular_s3", "s4"),
            List.of("renamed_copy_of_s2", "s3"), List.of("s1_with_one_method_of_s2", "s3"));

    private static Map<String, FingerprintSet> submissions;
    private static Set<Long> common;

    @BeforeAll
    static void fingerprintTheClass() throws IOException, URISyntaxException {
        Path root = Path.of(Objects.requireNonNull(SimilarityCorpusTest.class.getResource("/similarity-corpus"))
                .toURI());
        Set<Long> starter = SourceFingerprinter.kgramHashes(read(root.resolve("starter")), DEFAULTS.kgram());
        submissions = new HashMap<>();
        Map<String, List<FingerprintSet>> byStudent = new HashMap<>();
        try (Stream<Path> folders = Files.list(root)) {
            for (Path folder : folders.filter(Files::isDirectory).toList()) {
                String name = folder.getFileName().toString();
                if (!"starter".equals(name)) {
                    FingerprintSet set = SourceFingerprinter.fingerprint(read(folder), starter, DEFAULTS.kgram(),
                            DEFAULTS.window());
                    submissions.put(name, set);
                    byStudent.put(name, List.of(set));
                }
            }
        }
        common = CommonFingerprints.of(byStudent, DEFAULTS.commonMinClass(), DEFAULTS.commonMinStudents(),
                DEFAULTS.commonShare());
    }

    private static List<SourceText> read(Path folder) throws IOException {
        List<SourceText> files = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(folder)) {
            for (Path file : paths.filter(Files::isRegularFile).toList()) {
                files.add(new SourceText(folder.relativize(file).toString().replace('\\', '/'),
                        Files.readString(file)));
            }
        }
        return files;
    }

    private static double score(String first, String second) {
        SimilarityScorer.Rules rules = new SimilarityScorer.Rules(DEFAULTS.minTokens(), DEFAULTS.kgram(),
                DEFAULTS.window(), DEFAULTS.minMatchTokens(), DEFAULTS.maxFragments());
        return SimilarityScorer.compare(submissions.get(first), submissions.get(second), common, rules)
                .map(SimilarityScorer.Comparison::score).orElse(0.0);
    }

    @Test
    void independentSolutionsNeverAskForAttention() {
        for (List<String> pair : INDEPENDENT) {
            double score = score(pair.get(0), pair.get(1));

            assertThat(LEVELS.levelOf(score)).as("%s ~ %s scored %.2f", pair.get(0), pair.get(1), score)
                    .isEqualTo(SimilarityReadPolicy.LOW);
        }
    }

    @Test
    void aWholeCopyAsksToBeOpenedFirstEvenRenamedOrInsideAnotherProject() {
        assertThat(LEVELS.levelOf(score("renamed_copy_of_s2", "s2"))).isEqualTo(SimilarityReadPolicy.HIGH);
        assertThat(LEVELS.levelOf(score("angular_s1", "s1"))).isEqualTo(SimilarityReadPolicy.HIGH);
        assertThat(LEVELS.levelOf(score("angular_s3", "s3"))).isEqualTo(SimilarityReadPolicy.HIGH);
    }

    @Test
    void aCopyOfHalfASolutionIsWorthALookAndOneCopiedMethodIsStillStored() {
        assertThat(LEVELS.levelOf(score("s4_with_two_methods_of_s2", "s2"))).isEqualTo(SimilarityReadPolicy.MEDIUM);
        assertThat(score("s1_with_one_method_of_s2", "s2")).isGreaterThanOrEqualTo(DEFAULTS.minScore());
    }
}
