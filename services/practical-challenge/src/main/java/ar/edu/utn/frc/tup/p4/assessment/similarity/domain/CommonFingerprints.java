package ar.edu.utn.frc.tup.p4.assessment.similarity.domain;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * The fingerprints common to most of a class. A stretch most students wrote is what the exercise asks for or an
 * idiom of the language, not a sign that two of them copied, so the comparison ignores it, like MOSS and Dolos do.
 * It only applies to a class of at least {@code minClass} students: in a smaller one a group that shares a solution
 * can be a large part of the class, and hiding it would hide exactly the copy. In a class big enough, a fingerprint
 * is common when more students than the larger of {@code minStudents} and {@code share} of the class have it, so a
 * group below that share always stays visible. Every student counts once, however many attempts they delivered.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops"})
public final class CommonFingerprints {

    private CommonFingerprints() {
    }

    /**
     * Finds the common fingerprints of a class.
     * @param byStudent the fingerprints of each student, every attempt of one student under one key
     * @param minClass fewest students a class needs before anything can be common
     * @param minStudents fewest students that may share a fingerprint before it can be common
     * @param share fraction of the class above which a fingerprint is common
     * @return the hashes to ignore, empty for a class smaller than {@code minClass}
     */
    public static Set<Long> of(Map<String, ? extends Collection<FingerprintSet>> byStudent, int minClass,
            int minStudents, double share) {
        if (byStudent.size() < minClass) {
            return Set.of();
        }
        int limit = Math.max(minStudents, (int) Math.floor(share * byStudent.size()));
        Map<Long, Integer> students = new HashMap<>();
        for (Collection<FingerprintSet> sets : byStudent.values()) {
            Set<Long> hashes = new HashSet<>();
            sets.forEach(set -> set.prints().forEach(print -> hashes.add(print.hash())));
            hashes.forEach(hash -> students.merge(hash, 1, Integer::sum));
        }
        Set<Long> common = new HashSet<>();
        students.forEach((hash, count) -> {
            if (count > limit) {
                common.add(hash);
            }
        });
        return common;
    }
}
