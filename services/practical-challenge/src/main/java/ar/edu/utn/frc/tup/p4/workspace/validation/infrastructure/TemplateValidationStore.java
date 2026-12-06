package ar.edu.utn.frc.tup.p4.workspace.validation.infrastructure;

import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationReport;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Stores and recalls the validation reports. Every operation is its own short transaction, so a Git read never
 * happens inside one and the report is saved even when the caller is a listener that runs after another commit. A
 * report in {@code ERROR} is retryable by definition, so it never counts as a stored result: looking it up removes
 * it and the validation runs again.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class TemplateValidationStore {

    /** Stored in place of a tests commit when the branch does not exist. */
    private static final String NO_TESTS = "";

    /** JPA repository of the reports. */
    private final ChallengeTemplateValidationJpaRepository repository;

    /** JSON mapper of the application. */
    private final ObjectMapper mapper;

    /** Template of the short transactions of every operation. */
    private final TransactionTemplate transaction;

    /**
     * Creates the store.
     * @param jpa the JPA repository
     * @param json the JSON mapper of the application
     * @param transactionManager the transaction manager
     */
    public TemplateValidationStore(ChallengeTemplateValidationJpaRepository jpa, ObjectMapper json,
            PlatformTransactionManager transactionManager) {
        this.repository = jpa;
        this.mapper = json;
        this.transaction = new TransactionTemplate(transactionManager);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Recalls the report of an exact pair of commits, unless it was a retryable failure.
     * @param challengeId the challenge
     * @param mainSha the main commit
     * @param testsSha the tests commit, null when the branch does not exist
     * @param validatorVersion the version of the rule set
     * @return the stored report, empty when there is none or it was a failure that is dropped to be retried
     */
    public Optional<TemplateValidationReport> find(String challengeId, String mainSha, String testsSha,
            String validatorVersion) {
        return transaction.execute(status -> {
            Optional<ChallengeTemplateValidationEntity> stored = repository
                    .findByChallengeIdAndMainShaAndTestsShaAndValidatorVersion(challengeId, mainSha,
                            testsKey(testsSha), validatorVersion);
            if (stored.isPresent() && "ERROR".equals(stored.get().getStatus())) {
                repository.delete(stored.get());
                repository.flush();
                return Optional.<TemplateValidationReport>empty();
            }
            return stored.map(this::read);
        });
    }

    /**
     * Reads the report of an exact pair of commits without any side effect, whatever its outcome. Unlike
     * {@link #find}, it keeps a retryable failure in place, so a status read never erases evidence.
     * @param challengeId the challenge
     * @param mainSha the main commit
     * @param testsSha the tests commit, null when the branch does not exist
     * @param validatorVersion the version of the rule set
     * @return the stored report, empty when there is none
     */
    public Optional<TemplateValidationReport> peek(String challengeId, String mainSha, String testsSha,
            String validatorVersion) {
        return transaction.execute(status -> repository
                .findByChallengeIdAndMainShaAndTestsShaAndValidatorVersion(challengeId, mainSha, testsKey(testsSha),
                        validatorVersion).map(this::read));
    }

    /**
     * Returns the most recent report of a challenge, whatever its outcome.
     * @param challengeId the challenge
     * @return the report, empty when the challenge was never validated
     */
    public Optional<TemplateValidationReport> latest(String challengeId) {
        return transaction.execute(status -> repository.findFirstByChallengeIdOrderByCreatedAtDesc(challengeId)
                .map(this::read));
    }

    /**
     * Saves a report. A concurrent validation of the same commits that saved first wins and its report is returned,
     * which is what makes the validation idempotent.
     * @param challengeId the challenge
     * @param versionId the template version, when known
     * @param report the report
     * @return the report that is stored for those commits
     */
    public TemplateValidationReport save(String challengeId, UUID versionId, TemplateValidationReport report) {
        try {
            transaction.executeWithoutResult(status -> repository.saveAndFlush(ChallengeTemplateValidationEntity
                    .builder().id(UUID.randomUUID()).challengeId(challengeId).versionId(versionId)
                    .mainSha(report.mainSha()).testsSha(testsKey(report.testsSha()))
                    .validatorVersion(report.validatorVersion()).status(report.status().name())
                    .report(write(report)).createdAt(Instant.now()).build()));
            return report;
        } catch (org.springframework.dao.DataIntegrityViolationException concurrent) {
            return find(challengeId, report.mainSha(), report.testsSha(), report.validatorVersion()).orElse(report);
        }
    }

    private static String testsKey(String testsSha) {
        return testsSha == null ? NO_TESTS : testsSha;
    }

    private String write(TemplateValidationReport report) {
        try {
            return mapper.writeValueAsString(report);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("The validation report cannot be serialized", failure);
        }
    }

    private TemplateValidationReport read(ChallengeTemplateValidationEntity entity) {
        try {
            return mapper.readValue(entity.getReport(), TemplateValidationReport.class);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("The stored validation report cannot be read", failure);
        }
    }
}
