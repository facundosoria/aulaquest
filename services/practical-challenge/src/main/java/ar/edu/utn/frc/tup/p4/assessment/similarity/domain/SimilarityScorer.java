package ar.edu.utn.frc.tup.p4.assessment.similarity.domain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Compares the fingerprints of two submissions. Only long shared stretches count: matching fingerprints are
 * chained, in order on both sides, into stretches, and a stretch shorter than the minimum match is dropped,
 * because short coincidences appear between any two solutions of the same exercise while copied code leaves long
 * runs. Fingerprints common to much of the class are ignored before anything else. The score is the coverage of
 * the smaller submission: the distinct fingerprints that fall in kept stretches over the distinct fingerprints of
 * the smaller side, taking the smaller count of both directions, so it is symmetric, runs from 0 to 1 and reads as
 * "this share of one submission's own code appears in the other". A whole copy inside a bigger project scores as a
 * copy, which a Dice coefficient would dilute by the size of the extra code. A pair whose either side has too few
 * tokens left after the starter is removed is not compared at all: tiny solutions converge by themselves.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops", "PMD.CognitiveComplexity",
        "PMD.CyclomaticComplexity", "PMD.TooManyMethods"})
public final class SimilarityScorer {

    /** Occurrences of one hash on the other side followed at most, so a huge repetition stays bounded. */
    private static final int MAX_CANDIDATES = 32;

    private SimilarityScorer() {
    }

    /**
     * How two submissions are compared.
     *
     * @param minTokens fewest effective tokens each side needs
     * @param kgram tokens per k-gram the fingerprints were built with
     * @param window k-grams per winnowing window the fingerprints were built with
     * @param minMatchTokens fewest tokens a shared stretch needs to count
     * @param maxFragments most fragments kept
     */
    public record Rules(int minTokens, int kgram, int window, int minMatchTokens, int maxFragments) {
    }

    /**
     * Result of comparing two submissions.
     *
     * @param score similarity from 0 to 1
     * @param fragments the shared stretches, longest first, without snippets
     */
    public record Comparison(double score, List<MatchedFragment> fragments) {
    }

    /** A chain of matching fingerprints, in order on both sides. */
    private static final class Stretch {

        /** Fingerprints of the first side. */
        private final List<Fingerprint> first = new ArrayList<>();

        /** Matching fingerprints of the second side. */
        private final List<Fingerprint> second = new ArrayList<>();

        Fingerprint lastFirst() {
            return first.get(first.size() - 1);
        }

        Fingerprint lastSecond() {
            return second.get(second.size() - 1);
        }

        void add(Fingerprint own, Fingerprint other) {
            first.add(own);
            second.add(other);
        }

        int tokens(int kgram) {
            int firstSpan = lastFirst().token() - first.get(0).token();
            int secondSpan = lastSecond().token() - second.get(0).token();
            return Math.min(firstSpan, secondSpan) + kgram;
        }
    }

    /**
     * Compares two submissions.
     * @param first the first submission
     * @param second the second submission
     * @param common fingerprint hashes common to much of the class, ignored
     * @param rules how the submissions are compared
     * @return the comparison, empty when either side is too small or nothing long is shared
     */
    public static Optional<Comparison> compare(FingerprintSet first, FingerprintSet second, Set<Long> common,
            Rules rules) {
        if (first.effectiveTokens() < rules.minTokens() || second.effectiveTokens() < rules.minTokens()) {
            return Optional.empty();
        }
        List<Fingerprint> ownPrints = kept(first, common);
        List<Fingerprint> otherPrints = kept(second, common);
        long distinctFirst = ownPrints.stream().map(Fingerprint::hash).distinct().count();
        long distinctSecond = otherPrints.stream().map(Fingerprint::hash).distinct().count();
        if (distinctFirst == 0 || distinctSecond == 0) {
            return Optional.empty();
        }
        List<Stretch> forward = stretches(ownPrints, otherPrints, rules);
        List<Stretch> backward = stretches(otherPrints, ownPrints, rules);
        long shared = Math.min(sharedHashes(forward), sharedHashes(backward));
        if (shared == 0) {
            return Optional.empty();
        }
        double score = Math.min(1.0, (double) shared / Math.min(distinctFirst, distinctSecond));
        return Optional.of(new Comparison(score, fragments(first, second, forward, rules.maxFragments())));
    }

    private static List<Fingerprint> kept(FingerprintSet set, Set<Long> common) {
        return set.prints().stream().filter(print -> !common.contains(print.hash()))
                .sorted(Comparator.comparingInt(Fingerprint::file).thenComparingInt(Fingerprint::token)).toList();
    }

    private static long sharedHashes(List<Stretch> stretches) {
        Set<Long> hashes = new HashSet<>();
        stretches.forEach(stretch -> stretch.first.forEach(print -> hashes.add(print.hash())));
        return hashes.size();
    }

    /**
     * Chains the matches into stretches. Every occurrence of a hash on the other side is a candidate, so repeated
     * code (getters, similar methods) is followed along each of its alignments instead of only the first one: a
     * candidate extends the open stretch it continues with the least skew between both steps, otherwise it opens a
     * stretch of its own. A stretch closes when the next fingerprint of its side is too far away.
     * @param own the fingerprints of one side, in file and token order
     * @param other the fingerprints of the other side
     * @param rules how the submissions are compared
     * @return the stretches long enough to count
     */
    private static List<Stretch> stretches(List<Fingerprint> own, List<Fingerprint> other, Rules rules) {
        Map<Long, List<Fingerprint>> byHash = new HashMap<>();
        other.forEach(print -> byHash.computeIfAbsent(print.hash(), hash -> new ArrayList<>()).add(print));
        int maxGap = rules.window() + rules.kgram();
        List<Stretch> kept = new ArrayList<>();
        List<Stretch> open = new ArrayList<>();
        for (Fingerprint print : own) {
            List<Fingerprint> matches = byHash.get(print.hash());
            if (matches == null) {
                continue;
            }
            for (Iterator<Stretch> iterator = open.iterator(); iterator.hasNext();) {
                Stretch stretch = iterator.next();
                Fingerprint last = stretch.lastFirst();
                if (last.file() != print.file() || print.token() - last.token() > maxGap) {
                    keep(stretch, kept, rules);
                    iterator.remove();
                }
            }
            List<Stretch> extended = new ArrayList<>();
            for (Fingerprint candidate : matches.subList(0, Math.min(MAX_CANDIDATES, matches.size()))) {
                Stretch best = closest(open, extended, print, candidate, maxGap);
                if (best == null) {
                    best = new Stretch();
                    open.add(best);
                }
                best.add(print, candidate);
                extended.add(best);
            }
        }
        open.forEach(stretch -> keep(stretch, kept, rules));
        return kept;
    }

    private static Stretch closest(List<Stretch> open, List<Stretch> extended, Fingerprint print,
            Fingerprint candidate, int maxGap) {
        Stretch best = null;
        int bestSkew = Integer.MAX_VALUE;
        for (Stretch stretch : open) {
            Fingerprint lastOther = stretch.lastSecond();
            int stepOwn = print.token() - stretch.lastFirst().token();
            int stepOther = candidate.token() - lastOther.token();
            boolean continues = stepOwn > 0 && candidate.file() == lastOther.file() && stepOther > 0
                    && stepOther <= maxGap;
            int skew = Math.abs(stepOwn - stepOther);
            if (continues && skew < bestSkew && !extended.contains(stretch)) {
                best = stretch;
                bestSkew = skew;
            }
        }
        return best;
    }

    private static void keep(Stretch stretch, List<Stretch> kept, Rules rules) {
        if (stretch != null && stretch.tokens(rules.kgram()) >= rules.minMatchTokens()) {
            kept.add(stretch);
        }
    }

    private static List<MatchedFragment> fragments(FingerprintSet first, FingerprintSet second,
            List<Stretch> stretches, int maxFragments) {
        Map<String, List<MatchedFragment>> grouped = new HashMap<>();
        for (Stretch stretch : stretches) {
            String fileA = first.files().get(stretch.first.get(0).file());
            String fileB = second.files().get(stretch.second.get(0).file());
            int startB = stretch.second.stream().mapToInt(Fingerprint::startLine).min().orElse(0);
            int endB = stretch.second.stream().mapToInt(Fingerprint::endLine).max().orElse(0);
            grouped.computeIfAbsent(fileA + "\u0000" + fileB, key -> new ArrayList<>()).add(new MatchedFragment(
                    fileA, stretch.first.get(0).startLine(), stretch.lastFirst().endLine(), fileB, startB, endB,
                    null, null));
        }
        List<MatchedFragment> merged = new ArrayList<>();
        for (List<MatchedFragment> group : grouped.values()) {
            group.sort(Comparator.comparingInt(MatchedFragment::startLineA));
            MatchedFragment current = null;
            for (MatchedFragment next : group) {
                if (current != null && overlaps(current, next)) {
                    current = new MatchedFragment(current.fileA(), current.startLineA(),
                            Math.max(current.endLineA(), next.endLineA()), current.fileB(),
                            Math.min(current.startLineB(), next.startLineB()),
                            Math.max(current.endLineB(), next.endLineB()), null, null);
                } else {
                    if (current != null) {
                        merged.add(current);
                    }
                    current = next;
                }
            }
            if (current != null) {
                merged.add(current);
            }
        }
        merged.sort(Comparator.comparingInt(MatchedFragment::linesA).reversed()
                .thenComparing(MatchedFragment::fileA).thenComparingInt(MatchedFragment::startLineA));
        return List.copyOf(merged.subList(0, Math.min(maxFragments, merged.size())));
    }

    private static boolean overlaps(MatchedFragment current, MatchedFragment next) {
        return next.startLineA() <= current.endLineA() + 1 && next.startLineB() <= current.endLineB() + 1
                && next.endLineB() >= current.startLineB() - 1;
    }
}
