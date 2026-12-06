package ar.edu.utn.frc.tup.p4.assessment.similarity.application;

import ar.edu.utn.frc.tup.p4.assessment.similarity.domain.CommonFingerprints;
import ar.edu.utn.frc.tup.p4.assessment.similarity.domain.FingerprintSet;
import ar.edu.utn.frc.tup.p4.assessment.similarity.domain.MatchedFragment;
import ar.edu.utn.frc.tup.p4.assessment.similarity.domain.SimilarityScorer;
import ar.edu.utn.frc.tup.p4.assessment.similarity.domain.SourceFingerprinter;
import ar.edu.utn.frc.tup.p4.assessment.similarity.domain.SourceText;
import ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure.SimilarityProperties;
import ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure.SimilarityRepository;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.AttemptAnswerSource;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Registers frozen attempts and compares them with the other submissions of the same challenge variant and course
 * cohort, in the same organization. Nothing here runs on a read: a delivery only writes a job row, and a worker
 * computes the fingerprints and the pairs later. The organization is stored on the job and re-checked against the
 * persisted attempt, so the worker needs no request context and a pair never crosses organizations.
 *
 * <p>What is common to most of the class is measured on the whole cohort, so every job rebuilds all the pairs of
 * its cohort from the stored fingerprints, also when its own attempt turns out to have nothing to compare: a
 * submission that joins or leaves the class can change what is common. A pair keeps its stored snippets only when
 * its fragments did not change; otherwise both sides are read again, so the highlighted code always matches the
 * score. Two attempts of the same student are never paired. Every write checks the lease of the job's claim, so a
 * job whose claim expired stops without writing. When the algorithm or its settings change, the version changes
 * and the finished jobs of the old one go back to the queue a batch at a time.
 */
@Slf4j
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidCatchingGenericException", "PMD.TooManyMethods",
        "PMD.AvoidInstantiatingObjectsInLoops", "PMD.CouplingBetweenObjects"})
public final class SimilarityJobService implements SimilarityJobPort {

    /** Closed error code of a job that could not be run. */
    private static final String ERROR_CODE = "COMPARISON_FAILED";

    /** Finished jobs of an older algorithm put back in the queue in one pass. */
    private static final int REQUEUE_BATCH = 50;

    /** Storage of the jobs, fingerprints and pairs. */
    private final SimilarityRepository repository;

    /** Reader of the frozen submissions; absent where no Git provider is configured. */
    private final ObjectProvider<SubmittedSourcePort> sources;

    /** Codec of the stored fingerprints. */
    private final FingerprintCodec codec;

    /** Settings of the job. */
    private final SimilarityProperties properties;

    /** Time source. */
    private final Clock clock;

    /** JSON codec of the matched fragments. */
    private final JsonMapper json;

    /** Version of the algorithm and its settings, stored with every fingerprint set and pair. */
    private final String version;

    /**
     * Creates the service.
     * @param similarityRepository storage
     * @param sourcePort reader of the frozen submissions
     * @param fingerprintCodec codec of the stored fingerprints
     * @param similarityProperties settings
     * @param timeSource time source
     * @param jsonMapper the shared JSON mapper
     */
    public SimilarityJobService(SimilarityRepository similarityRepository,
            ObjectProvider<SubmittedSourcePort> sourcePort, FingerprintCodec fingerprintCodec,
            SimilarityProperties similarityProperties, Clock timeSource, JsonMapper jsonMapper) {
        this.repository = similarityRepository;
        this.sources = sourcePort;
        this.codec = fingerprintCodec;
        this.properties = similarityProperties;
        this.clock = timeSource;
        this.json = jsonMapper;
        this.version = similarityProperties.algorithmVersion();
    }

    @Override
    public void register(AttemptEntity attempt) {
        if (!properties.enabled() || attempt.getOrganizationId() == null || attempt.getSubmittedSha() == null
                || attempt.getAnswerSource() != AttemptAnswerSource.GIT) {
            return;
        }
        try {
            String variantId = attempt.getPracticalChallenge().getId();
            String challengeId = attempt.getDrawnFromChallengeId() == null ? variantId
                    : attempt.getDrawnFromChallengeId();
            repository.enqueue(attempt.getId(), attempt.getOrganizationId(), challengeId, variantId,
                    clock.instant());
        } catch (RuntimeException failure) {
            log.warn("The similarity job of attempt {} could not be registered: {}", attempt.getId(),
                    failure.getClass().getSimpleName());
        }
    }

    /**
     * Puts the jobs of an older algorithm back in the queue, releases stale claims and runs the jobs that are due,
     * one after the other.
     * @return how many jobs ended, successfully or not
     */
    public int runOnce() {
        Instant now = clock.instant();
        int requeued = repository.requeueOutdated(version, REQUEUE_BATCH, now);
        if (requeued > 0) {
            log.info("Similarity put {} job(s) of an older algorithm back in the queue", requeued);
        }
        int released = repository.releaseStaleClaims(now.minus(properties.claimTimeout()));
        if (released > 0) {
            log.warn("Similarity gave back {} job(s) that a worker took and never finished", released);
        }
        int ended = 0;
        for (int taken = 0; taken < properties.batchSize(); taken++) {
            Optional<SimilarityRepository.Job> job = repository.claimNext(clock.instant());
            if (job.isEmpty()) {
                break;
            }
            run(job.get());
            ended++;
        }
        return ended;
    }

    private void run(SimilarityRepository.Job job) {
        try {
            String outcome = compare(job);
            if (!repository.complete(job, outcome, version, clock.instant())) {
                log.info("The similarity job of attempt {} lost its claim before closing", job.attemptId());
            }
        } catch (SimilarityRepository.LostClaimException lost) {
            log.info("The similarity job of attempt {} lost its claim and wrote nothing more", job.attemptId());
        } catch (RuntimeException failure) {
            boolean exhausted = job.tries() >= properties.maxTries();
            log.warn("The similarity job of attempt {} (organization {}) failed, try {}: {}", job.attemptId(),
                    job.organizationId(), job.tries(), failure.getClass().getSimpleName());
            repository.fail(job, exhausted, ERROR_CODE, clock.instant().plus(properties.retryDelay()));
        }
    }

    private String compare(SimilarityRepository.Job job) {
        Optional<SimilarityRepository.AttemptFacts> facts = repository.findAttempt(job.attemptId(),
                job.organizationId());
        SubmittedSourcePort reader = sources.getIfAvailable();
        Map<String, List<SourceText>> texts = new HashMap<>();
        if (facts.isEmpty() || facts.get().submittedSha() == null || !"GIT".equals(facts.get().answerSource())
                || reader == null) {
            return skip(job, reader, texts);
        }
        Optional<SubmittedSourcePort.Sources> own = reader.read(job.attemptId(), job.organizationId());
        if (own.isEmpty()) {
            return skip(job, reader, texts);
        }
        Set<Long> starter = SourceFingerprinter.kgramHashes(own.get().starter(), properties.kgram());
        FingerprintSet fingerprints = SourceFingerprinter.fingerprint(own.get().files(), starter,
                properties.kgram(), properties.window());
        if (fingerprints.prints().isEmpty() || fingerprints.effectiveTokens() < properties.minTokens()) {
            log.debug("Similarity skipped attempt {}: {} effective tokens", job.attemptId(),
                    fingerprints.effectiveTokens());
            return skip(job, reader, texts);
        }
        repository.saveFingerprints(job, version, fingerprints.effectiveTokens(), codec.write(fingerprints),
                clock.instant());
        texts.put(job.attemptId(), own.get().files());
        rebuild(job, reader, texts);
        return SimilarityRepository.DONE;
    }

    /**
     * An attempt with nothing to compare leaves the class: its fingerprints and pairs go, and the cohort is rebuilt.
     * @param job the job being run
     * @param reader reader of the frozen submissions, null where no Git provider is configured
     * @param texts the files read so far by attempt
     * @return SKIPPED
     */
    private String skip(SimilarityRepository.Job job, SubmittedSourcePort reader,
            Map<String, List<SourceText>> texts) {
        repository.forgetAttempt(job, version);
        rebuild(job, reader, texts);
        return SimilarityRepository.SKIPPED;
    }

    private void rebuild(SimilarityRepository.Job job, SubmittedSourcePort reader,
            Map<String, List<SourceText>> texts) {
        List<SimilarityRepository.SerializedFingerprints> stored = new ArrayList<>(
                repository.findCohort(job, version));
        stored.sort(Comparator.comparing(SimilarityRepository.SerializedFingerprints::attemptId));
        Map<String, FingerprintSet> sets = new HashMap<>();
        Map<String, List<FingerprintSet>> byStudent = new HashMap<>();
        for (SimilarityRepository.SerializedFingerprints row : stored) {
            FingerprintSet set = codec.read(row.json(), row.effectiveTokens());
            sets.put(row.attemptId(), set);
            String student = row.studentId() == null ? row.attemptId() : row.studentId();
            byStudent.computeIfAbsent(student, key -> new ArrayList<>()).add(set);
        }
        Cohort cohort = new Cohort(job, sets,
                CommonFingerprints.of(byStudent, properties.commonMinClass(), properties.commonMinStudents(),
                        properties.commonShare()),
                new SimilarityScorer.Rules(properties.minTokens(), properties.kgram(), properties.window(),
                        properties.minMatchTokens(), properties.maxFragments()),
                repository.findCohortFragments(job, version), reader, texts);
        List<SimilarityRepository.CohortPair> pairs = new ArrayList<>();
        for (int first = 0; first < stored.size(); first++) {
            for (int second = first + 1; second < stored.size(); second++) {
                pair(cohort, stored.get(first), stored.get(second)).ifPresent(pairs::add);
            }
        }
        repository.replaceCohortPairs(job, version, pairs, clock.instant());
    }

    /**
     * What one rebuild of a cohort shares between its pairs.
     *
     * @param job the job being run
     * @param sets the decoded fingerprints by attempt
     * @param common fingerprints common to the class
     * @param rules how two submissions are compared
     * @param previous the fragments already stored by pair key
     * @param reader reader of the frozen submissions, null where no Git provider is configured
     * @param texts the files read so far by attempt
     */
    private record Cohort(SimilarityRepository.Job job, Map<String, FingerprintSet> sets, Set<Long> common,
            SimilarityScorer.Rules rules, Map<String, String> previous, SubmittedSourcePort reader,
            Map<String, List<SourceText>> texts) {
    }

    /**
     * Compares two attempts of the cohort; {@code one} has the smaller id, so the fragments are written from its
     * side, the side the stored pair puts first.
     * @param cohort what the rebuild shares between its pairs
     * @param one the attempt with the smaller id
     * @param other the attempt with the larger id
     * @return the pair to store, empty when the two are of one student or below the threshold
     */
    private Optional<SimilarityRepository.CohortPair> pair(Cohort cohort,
            SimilarityRepository.SerializedFingerprints one, SimilarityRepository.SerializedFingerprints other) {
        if (one.studentId() != null && one.studentId().equals(other.studentId())) {
            return Optional.empty();
        }
        Optional<SimilarityScorer.Comparison> comparison = SimilarityScorer.compare(
                cohort.sets().get(one.attemptId()), cohort.sets().get(other.attemptId()), cohort.common(),
                cohort.rules());
        if (comparison.isEmpty() || comparison.get().score() < properties.minScore()) {
            return Optional.empty();
        }
        List<MatchedFragment> fragments = comparison.get().fragments();
        String previous = cohort.previous().get(SimilarityRepository.pairKey(one.attemptId(), other.attemptId()));
        String own = cohort.job().attemptId();
        boolean ownPair = own.equals(one.attemptId()) || own.equals(other.attemptId());
        String stored = !ownPair && previous != null && sameStretches(previous, fragments) ? previous
                : json.writeValueAsString(withSnippets(fragments, textOf(one.attemptId(), cohort),
                        textOf(other.attemptId(), cohort)));
        return Optional.of(new SimilarityRepository.CohortPair(one.attemptId(), other.attemptId(),
                comparison.get().score(), stored));
    }

    /**
     * Whether stored fragments cover the same lines as freshly computed ones, snippets aside.
     * @param stored the stored fragments as JSON
     * @param fresh the fragments just computed, without snippets
     * @return true when the stored snippets still describe the pair
     */
    private boolean sameStretches(String stored, List<MatchedFragment> fresh) {
        List<MatchedFragment> previous = new ArrayList<>();
        for (JsonNode node : json.readTree(stored)) {
            previous.add(json.treeToValue(node, MatchedFragment.class).withSnippets(null, null));
        }
        return previous.equals(fresh);
    }

    private Map<String, String> textOf(String attemptId, Cohort cohort) {
        if (cohort.reader() == null) {
            return Map.of();
        }
        List<SourceText> files = cohort.texts().computeIfAbsent(attemptId, id -> cohort.reader()
                .read(id, cohort.job().organizationId()).map(SubmittedSourcePort.Sources::files).orElse(List.of()));
        Map<String, String> byPath = new HashMap<>();
        files.forEach(file -> byPath.put(file.path(), file.content()));
        return byPath;
    }

    private List<MatchedFragment> withSnippets(List<MatchedFragment> fragments, Map<String, String> first,
            Map<String, String> second) {
        List<MatchedFragment> result = new ArrayList<>();
        for (MatchedFragment fragment : fragments) {
            result.add(fragment.withSnippets(
                    snippet(first.get(fragment.fileA()), fragment.startLineA(), fragment.endLineA()),
                    snippet(second.get(fragment.fileB()), fragment.startLineB(), fragment.endLineB())));
        }
        return result;
    }

    private String snippet(String content, int startLine, int endLine) {
        if (content == null) {
            return null;
        }
        List<String> lines = content.lines().toList();
        int from = Math.max(0, startLine - 1);
        int to = Math.min(lines.size(), endLine);
        if (from >= to) {
            return null;
        }
        String text = String.join("\n", lines.subList(from, to));
        int max = properties.snippetMaxChars();
        if (text.length() <= max) {
            return text;
        }
        // A cut in the middle of a line is unreadable: keep the whole lines that fit, or the first max characters
        // when even the first line does not fit.
        int lastLineBreak = text.lastIndexOf('\n', max);
        return lastLineBreak > 0 ? text.substring(0, lastLineBreak) : text.substring(0, max);
    }
}
