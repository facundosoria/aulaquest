package ar.edu.utn.frc.tup.p4.inline.application;

import ar.edu.utn.frc.tup.p4.entities.InlineGradingVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKey;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKeyParser;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKeyValidator;
import ar.edu.utn.frc.tup.p4.inline.domain.InvalidAnswerKeyException;
import ar.edu.utn.frc.tup.p4.repositories.InlineGradingVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.InlineTemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import lombok.RequiredArgsConstructor;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Resolves the immutable grading version an inline attempt is pinned to: the
 * source and the answer key read from the template at the challenge version.
 * The key is validated again here, because a push made outside the platform
 * skips the save-time validation.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class InlineGradingVersionService {

    /**
     * Problem type slug of an invalid challenge content.
     */
    static final PracticalErrorCode CONTENT_INVALID = PracticalErrorCode.PRACTICAL_CHALLENGE_CONTENT_INVALID;

    /**
     * Reads the template content.
     */
    private final WorkspaceService workspaceService;

    /**
     * Grading versions.
     */
    private final InlineGradingVersionJpaRepository versions;

    /**
     * Finds or creates the grading version of a challenge at its current
     * template version. The answer key lives on the tests branch, so the tests commit is part of the
     * version: a key saved without touching main gets a version of its own instead of reusing the one
     * of the previous key. A challenge that records no tests commit reads the branch name instead, so
     * its version still moves only with main.
     * @param challenge the challenge being attempted
     * @param type the inline type of the challenge
     * @return the grading version
     * @throws InlineAttemptConflictException when the content is not valid
     */
    public InlineGradingVersionEntity resolve(PracticalChallengeEntity challenge, ChallengeType type) {
        InlineTemplateSnapshot snapshot = workspaceService.readInlineTemplate(challenge.getId());
        Optional<InlineGradingVersionEntity> existing = find(challenge.getId(), snapshot);
        if (existing.isPresent()) {
            return existing.get();
        }
        AnswerKey key = validKey(snapshot, type);
        InlineGradingVersionEntity version = InlineGradingVersionEntity.builder()
                .practicalChallengeId(challenge.getId())
                .templateCommitSha(snapshot.mainCommitSha())
                .testsCommitSha(snapshot.testsCommitSha())
                .source(startingText(snapshot, key, type))
                .answerKey(InlineJson.write(key))
                .createdAt(Instant.now())
                .build();
        try {
            return versions.saveAndFlush(version);
        } catch (DataIntegrityViolationException concurrentStart) {
            return find(challenge.getId(), snapshot).orElseThrow(() -> concurrentStart);
        }
    }

    // Both commits identify the content; the main one alone is kept for a snapshot that did not read tests.
    private Optional<InlineGradingVersionEntity> find(String challengeId, InlineTemplateSnapshot snapshot) {
        return snapshot.testsCommitSha() == null
                ? versions.findByPracticalChallengeIdAndTemplateCommitSha(challengeId, snapshot.mainCommitSha())
                : versions.findByPracticalChallengeIdAndTemplateCommitShaAndTestsCommitSha(challengeId,
                        snapshot.mainCommitSha(), snapshot.testsCommitSha());
    }

    /**
     * Reads the answer key of a grading version.
     * @param version the grading version
     * @return its answer key
     */
    public AnswerKey answerKey(InlineGradingVersionEntity version) {
        return InlineJson.read(version.getAnswerKey(), AnswerKey.class);
    }

    /**
     * Finds a grading version by id.
     * @param versionId the version id
     * @return the version
     */
    public InlineGradingVersionEntity find(UUID versionId) {
        return versions.findById(versionId).orElseThrow(() -> new IllegalStateException(
                "The inline grading version " + versionId + " does not exist"));
    }

    // The code the student reads. An SQL challenge may have no starter text: the editor then starts empty.
    private static String startingText(InlineTemplateSnapshot snapshot, AnswerKey key, ChallengeType type) {
        Optional<String> content = contentOf(snapshot.mainFiles(), key.source());
        return type == ChallengeType.SQL_QUERY ? content.orElse("") : content.orElseThrow();
    }

    private AnswerKey validKey(InlineTemplateSnapshot snapshot, ChallengeType type) {
        String yaml = contentOf(snapshot.hiddenFiles(), AnswerKey.PATH).orElseThrow(() ->
                new InlineAttemptConflictException(CONTENT_INVALID,
                        "The challenge has no answer key at " + AnswerKey.PATH));
        AnswerKey key;
        try {
            key = AnswerKeyParser.parse(yaml, snapshot.mainSource());
        } catch (InvalidAnswerKeyException invalid) {
            throw new InlineAttemptConflictException(CONTENT_INVALID, invalid.getMessage(), invalid);
        }
        List<String> problems = AnswerKeyValidator.validate(key, type,
                contentOf(snapshot.mainFiles(), key.source()).orElse(null));
        if (!problems.isEmpty()) {
            throw new InlineAttemptConflictException(CONTENT_INVALID,
                    "The answer key is invalid: " + String.join("; ", problems));
        }
        return key;
    }

    private static Optional<String> contentOf(List<WorkspaceFile> files, String path) {
        return files.stream()
                .filter(file -> path.equals(file.path()) && file.content() != null && !file.content().isBlank())
                .map(WorkspaceFile::content)
                .findFirst();
    }
}
