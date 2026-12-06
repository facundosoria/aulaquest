package ar.edu.utn.frc.tup.p4.assessment.similarity.domain;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Which fingerprints count as common to the class. */
class CommonFingerprintsTest {

    private static final int MIN_CLASS = 10;
    private static final int MIN_STUDENTS = 4;
    private static final double SHARE = 0.5;

    private static FingerprintSet withHashes(long... hashes) {
        List<Fingerprint> prints = new ArrayList<>();
        for (int index = 0; index < hashes.length; index++) {
            prints.add(new Fingerprint(hashes[index], 0, index + 1, index + 1, index));
        }
        return new FingerprintSet(List.of("A.java"), prints, 200);
    }

    private static Map<String, List<FingerprintSet>> students(int count, long shared, int sharing) {
        Map<String, List<FingerprintSet>> byStudent = new HashMap<>();
        for (int index = 0; index < count; index++) {
            byStudent.put("s" + index, List.of(index < sharing ? withHashes(shared, 1000L + index)
                    : withHashes(1000L + index)));
        }
        return byStudent;
    }

    private static Set<Long> common(Map<String, List<FingerprintSet>> byStudent) {
        return CommonFingerprints.of(byStudent, MIN_CLASS, MIN_STUDENTS, SHARE);
    }

    @Test
    void aFingerprintMostOfTheClassHasIsCommonAndAPrivateOneIsNot() {
        assertThat(common(students(30, 7L, 20))).containsExactly(7L);
    }

    @Test
    void aGroupThatSharesASolutionStaysVisibleUpToHalfOfTheClass() {
        assertThat(common(students(30, 7L, 5))).isEmpty();
        assertThat(common(students(30, 7L, 15))).isEmpty();
        assertThat(common(students(30, 7L, 16))).containsExactly(7L);
    }

    @Test
    void inAClassSmallerThanTheMinimumNothingIsCommonSoACopyRingIsNeverHidden() {
        assertThat(common(students(8, 7L, 5))).isEmpty();
        assertThat(common(students(9, 7L, 9))).isEmpty();
        assertThat(common(students(10, 7L, 6))).containsExactly(7L);
    }

    @Test
    void severalAttemptsOfOneStudentCountOnce() {
        Map<String, List<FingerprintSet>> byStudent = new HashMap<>(students(12, 9L, 0));
        byStudent.put("repeater", List.of(withHashes(7L), withHashes(7L), withHashes(7L), withHashes(7L),
                withHashes(7L), withHashes(7L), withHashes(7L)));

        assertThat(common(byStudent)).doesNotContain(7L);
    }
}
