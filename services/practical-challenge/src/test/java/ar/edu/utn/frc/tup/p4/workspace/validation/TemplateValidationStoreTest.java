package ar.edu.utn.frc.tup.p4.workspace.validation;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DetectedProject;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DiagnosticCategory;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateValidationReport;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationStatus;
import ar.edu.utn.frc.tup.p4.workspace.validation.infrastructure.ChallengeTemplateValidationJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.validation.infrastructure.TemplateValidationStore;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The store of the validation reports on a real JPA stack: a report is kept as JSON and read back unchanged, the
 * same commits resolve to the same report, a retryable failure is never kept as a result, and a concurrent second
 * save of the same commits answers with the one already stored.
 */
@DataJpaTest
@Import({TemplateValidationStore.class, TemplateValidationStoreTest.Json.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class TemplateValidationStoreTest {

    private static final String MAIN = "a".repeat(40);

    private static final String TESTS = "b".repeat(40);

    @Autowired
    private TemplateValidationStore store;

    @Autowired
    private ChallengeTemplateValidationJpaRepository repository;

    @Test
    void aReportRoundTripsThroughItsJsonUnchanged() {
        String challenge = id();
        TemplateValidationReport report = report(ValidationStatus.INVALID, MAIN, TESTS);

        store.save(challenge, UUID.randomUUID(), report);

        assertThat(store.find(challenge, MAIN, TESTS, "1")).contains(report);
        assertThat(repository.findAll()).filteredOn(row -> challenge.equals(row.getChallengeId())).singleElement()
                .satisfies(row -> assertThat(row.getReport()).contains("\"main_sha\"", "\"detected_projects\"")
                        .doesNotContain("mainSha"));
    }

    @Test
    void anAbsentTestsBranchIsStoredAndFoundAsAbsent() {
        String challenge = id();

        store.save(challenge, null, report(ValidationStatus.VALID, MAIN, null));

        assertThat(store.find(challenge, MAIN, null, "1")).isPresent();
        assertThat(store.find(challenge, MAIN, TESTS, "1")).isEmpty();
        assertThat(store.find(challenge, MAIN, null, "2")).isEmpty();
    }

    @Test
    void aRetryableFailureIsNotAStoredResultAndTheNextValidationReplacesIt() {
        String challenge = id();
        store.save(challenge, null, report(ValidationStatus.ERROR, MAIN, TESTS));

        assertThat(store.find(challenge, MAIN, TESTS, "1")).isEmpty();

        store.save(challenge, null, report(ValidationStatus.VALID, MAIN, TESTS));
        assertThat(store.find(challenge, MAIN, TESTS, "1")).get()
                .satisfies(found -> assertThat(found.status()).isEqualTo(ValidationStatus.VALID));
    }

    @Test
    void peekingKeepsARetryableFailureInPlaceWhileFindDropsIt() {
        String challenge = id();
        store.save(challenge, null, report(ValidationStatus.ERROR, MAIN, TESTS));

        assertThat(store.peek(challenge, MAIN, TESTS, "1")).get()
                .satisfies(found -> assertThat(found.status()).isEqualTo(ValidationStatus.ERROR));
        assertThat(store.peek(challenge, MAIN, TESTS, "1")).isPresent();
        assertThat(store.find(challenge, MAIN, TESTS, "1")).isEmpty();
        assertThat(store.peek(challenge, MAIN, TESTS, "1")).isEmpty();
    }

    @Test
    void aSecondSaveOfTheSameCommitsAnswersWithTheStoredReport() {
        String challenge = id();
        TemplateValidationReport first = report(ValidationStatus.VALID, MAIN, TESTS);
        store.save(challenge, null, first);

        TemplateValidationReport second = store.save(challenge, null, report(ValidationStatus.INVALID, MAIN, TESTS));

        assertThat(second.status()).isEqualTo(ValidationStatus.VALID);
        assertThat(repository.findAll()).filteredOn(row -> challenge.equals(row.getChallengeId())).hasSize(1);
    }

    @Test
    void theLatestReportOfAChallengeIsTheMostRecentOne() throws InterruptedException {
        String challenge = id();
        store.save(challenge, null, report(ValidationStatus.INVALID, MAIN, TESTS));
        Thread.sleep(5);
        store.save(challenge, null, report(ValidationStatus.VALID, "c".repeat(40), TESTS));

        assertThat(store.latest(challenge)).get().satisfies(latest -> {
            assertThat(latest.mainSha()).isEqualTo("c".repeat(40));
            assertThat(latest.status()).isEqualTo(ValidationStatus.VALID);
        });
        assertThat(store.latest(id())).isEmpty();
    }

    private static String id() {
        return UUID.randomUUID().toString();
    }

    private static TemplateValidationReport report(ValidationStatus status, String main, String tests) {
        return new TemplateValidationReport(status, "1", main, tests, 3, 120, 1, 1, 0,
                List.of(TemplateDiagnostic.error("INV-001", DiagnosticCategory.INVALID_CONTENT, "main", "src/aux.java",
                        "A name is a reserved device name on Windows", "Rename it.")),
                List.of(new DetectedProject("", "maven", "pom.xml", "main")), Instant.parse("2026-10-29T12:00:00Z"));
    }

    /** The JSON mapper the application provides, which the slice test does not load. */
    @TestConfiguration
    static class Json {

        @Bean
        ObjectMapper mapper() {
            return new ObjectMapper().findAndRegisterModules();
        }
    }
}
