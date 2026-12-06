package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptDeadlinePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.EnvironmentEligibilityPort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AttemptNotActiveException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.EnvironmentNotEligibleException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.PairingCodeInvalidException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.PairingCodeIssueConflictException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.PairingCodeRateLimitedException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PairingCodeEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PairingCodeGenerator;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PairingCodeHasher;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PairingCodeJpaRepository;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PairingCodeStore;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.MutableClock;
import ar.edu.utn.frc.tup.p4.support.TestRequestIdentity;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;

/**
 * Issuing and consuming of pairing codes against the real schema, with a fixed clock and the two
 * mocked ports (eligibility and deadline) stubbed per test. No test is
 * transactional: the service commits its own transactions.
 */
@SpringBootTest(properties = {
        "app.assessment.mock.enabled=true",
        "app.assessment.pairing-pepper-ref=inline:test-pepper",
        "app.assessment.max-codes-per-attempt=3"})
@ExtendWith(OutputCaptureExtension.class)
class PairingCodeServiceTest {

    private static final Instant START = Instant.parse("2026-10-03T12:00:00Z");

    private static final String STUDENT = "student-1";

    private static final String CODE_PATTERN = "[A-HJ-NP-Z2-9]{4}-[A-HJ-NP-Z2-9]{4}";

    @Autowired
    private PairingCodeService service;

    @Autowired
    private PairingCodeJpaRepository codeRepository;

    @Autowired
    private PairingCodeHasher hasher;

    @Autowired
    private PairingCodeStore store;

    @MockitoSpyBean
    private PairingCodeGenerator generator;

    @Autowired
    private MutableClock clock;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private AttemptJpaRepository attemptRepository;

    @Autowired
    private LanguageJpaRepository languageRepository;

    @Autowired
    private ProfileJpaRepository profileRepository;

    @Autowired
    private ChallengeTypeJpaRepository challengeTypeRepository;

    @Autowired
    private PracticalChallengeJpaRepository challengeRepository;

    @MockitoBean
    private EnvironmentEligibilityPort eligibility;

    @MockitoBean(answers = org.mockito.Answers.CALLS_REAL_METHODS)
    private AttemptDeadlinePort deadlines;

    private AttemptFixture fixture;

    private TestRequestIdentity requestIdentity;

    @TestConfiguration
    static class FixedClockConfig {

        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(START);
        }
    }

    @BeforeEach
    void setUp() {
        requestIdentity = TestRequestIdentity.inheritableService(
                UUID.fromString("7e570000-0000-4000-8000-000000000001"));
        clock.set(START);
        fixture = new AttemptFixture(languageRepository, profileRepository, challengeTypeRepository,
                challengeRepository, attemptRepository);
        when(eligibility.isEligible(any())).thenReturn(true);
        when(deadlines.deadlineOf(any())).thenReturn(Optional.of(START.plus(Duration.ofHours(2))));
    }

    @AfterEach
    void clearsRequestIdentity() {
        requestIdentity.close();
    }

    @Test
    void issuesACodeWithItsExpiryAndLaunchLink() {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);

        IssuedPairingCode issued = service.issue(attempt.getId(), STUDENT);

        assertThat(issued.code()).matches(CODE_PATTERN);
        assertThat(issued.expiresAt()).isEqualTo(START.plus(Duration.ofMinutes(5)));
        assertThat(issued.launchUri()).isEqualTo("tpi-assessment://pair?code=" + issued.code());
    }

    @Test
    void storesOnlyTheHashOfTheCode() {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);

        IssuedPairingCode issued = service.issue(attempt.getId(), STUDENT);

        String plain = issued.code().replace("-", "");
        Map<String, Object> row = jdbc.queryForMap(
                "select * from assessment_pairing_codes where attempt_id = ?", attempt.getId());
        assertThat(row.values().stream().map(String::valueOf).toList())
                .noneMatch(value -> value.contains(plain) || value.contains(issued.code()));
        assertThat(codeRepository.findByCodeHash(hasher.hash(plain))).isPresent();
    }

    @Test
    void theIssuedCodeIsNotLogged(CapturedOutput output) {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);

        IssuedPairingCode issued = service.issue(attempt.getId(), STUDENT);

        assertThat(output.getAll()).doesNotContain(issued.code()).doesNotContain(issued.code().replace("-", ""));
        assertThat(issued.toString()).doesNotContain(issued.code());
    }

    @Test
    void deniesAnAttemptOfAnotherStudent() {
        AttemptEntity attempt = fixture.createAttempt("someone-else");

        assertThatThrownBy(() -> service.issue(attempt.getId(), STUDENT))
                .isInstanceOf(AssessmentAccessDeniedException.class);
        assertThat(codeRepository.countByAttemptIdAndCreatedAtAfter(attempt.getId(), Instant.EPOCH)).isZero();
    }

    @Test
    void anUnknownAttemptIsNotFoundWhileAForeignOwnersAttemptIsDenied() {
        AttemptEntity foreign = fixture.createAttempt("someone-else");

        Throwable unknown = catchThrowable(
                () -> service.issue("does-not-exist", STUDENT));
        Throwable other = catchThrowable(
                () -> service.issue(foreign.getId(), STUDENT));

        assertThat(unknown).isInstanceOf(ResourceNotFoundException.class);
        assertThat(other).isInstanceOf(AssessmentAccessDeniedException.class);
    }

    @Test
    void refusesASubmittedAttempt() {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        attempt.recordSubmission("abc123");
        attemptRepository.save(attempt);

        assertThatThrownBy(() -> service.issue(attempt.getId(), STUDENT))
                .isInstanceOf(AttemptNotActiveException.class);
    }

    @Test
    void refusesAnAttemptPastItsDeadline() {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        when(deadlines.deadlineOf(any())).thenReturn(Optional.of(START.minusSeconds(1)));

        assertThatThrownBy(() -> service.issue(attempt.getId(), STUDENT))
                .isInstanceOf(AttemptNotActiveException.class);
    }

    @Test
    void theDeadlineInstantItselfIsAlreadyOver() {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        when(deadlines.deadlineOf(any())).thenReturn(Optional.of(START));

        assertThatThrownBy(() -> service.issue(attempt.getId(), STUDENT))
                .isInstanceOf(AttemptNotActiveException.class);
    }

    @Test
    void issuesACodeForAnUnlimitedAttempt() {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        when(deadlines.deadlineOf(any())).thenReturn(Optional.empty());

        assertThat(service.issue(attempt.getId(), STUDENT).code()).matches(CODE_PATTERN);
    }

    @Test
    void refusesAnIneligibleAttempt() {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        when(eligibility.isEligible(any())).thenReturn(false);

        assertThatThrownBy(() -> service.issue(attempt.getId(), STUDENT))
                .isInstanceOf(EnvironmentNotEligibleException.class);
        assertThat(codeRepository.countByAttemptIdAndCreatedAtAfter(attempt.getId(), Instant.EPOCH)).isZero();
    }

    @Test
    void checksOwnerFirstThenStateThenEligibility() {
        AttemptEntity foreign = fixture.createAttempt("someone-else");
        AttemptEntity submitted = fixture.createAttempt(STUDENT);
        submitted.recordSubmission("abc123");
        attemptRepository.save(submitted);
        when(eligibility.isEligible(any())).thenReturn(false);

        assertThatThrownBy(() -> service.issue(foreign.getId(), STUDENT))
                .isInstanceOf(AssessmentAccessDeniedException.class);
        assertThatThrownBy(() -> service.issue(submitted.getId(), STUDENT))
                .isInstanceOf(AttemptNotActiveException.class);
    }

    @Test
    void aNewCodeInvalidatesThePreviousOne() {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);

        IssuedPairingCode first = service.issue(attempt.getId(), STUDENT);
        clock.advance(Duration.ofSeconds(30));
        IssuedPairingCode second = service.issue(attempt.getId(), STUDENT);

        PairingCodeEntity old = codeRepository.findByCodeHash(hasher.hash(first.code().replace("-", ""))).orElseThrow();
        PairingCodeEntity current = codeRepository.findByCodeHash(hasher.hash(second.code().replace("-", "")))
                .orElseThrow();
        assertThat(old.getInvalidatedAt()).isEqualTo(START.plusSeconds(30));
        assertThat(old.getLiveAttemptId()).isNull();
        assertThat(current.getInvalidatedAt()).isNull();
        assertThat(current.getLiveAttemptId()).isEqualTo(attempt.getId());
        assertThat(liveCodesOf(attempt)).hasSize(1);
    }

    @Test
    void anAttemptOnlyHasItsOwnLiveCode() {
        AttemptEntity mine = fixture.createAttempt(STUDENT);
        AttemptEntity other = fixture.createAttempt("student-2");

        service.issue(mine.getId(), STUDENT);
        service.issue(other.getId(), "student-2");

        assertThat(liveCodesOf(mine)).hasSize(1);
        assertThat(liveCodesOf(other)).hasSize(1);
    }

    @Test
    void limitsTheCodesAnAttemptCanAskFor() {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        service.issue(attempt.getId(), STUDENT);
        clock.advance(Duration.ofMinutes(10));
        service.issue(attempt.getId(), STUDENT);
        service.issue(attempt.getId(), STUDENT);

        assertThatThrownBy(() -> service.issue(attempt.getId(), STUDENT))
                .isInstanceOfSatisfying(PairingCodeRateLimitedException.class,
                        limited -> assertThat(limited.getRetryAfterSeconds())
                                .isEqualTo(Duration.ofMinutes(50).toSeconds()));
    }

    @Test
    void theLimitLiftsWhenTheOldestCodeLeavesTheWindow() {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        for (int i = 0; i < 3; i++) {
            service.issue(attempt.getId(), STUDENT);
        }
        when(deadlines.deadlineOf(any())).thenReturn(Optional.of(START.plus(Duration.ofDays(1))));
        clock.advance(Duration.ofHours(1).plusSeconds(1));

        assertThat(service.issue(attempt.getId(), STUDENT).code()).matches(CODE_PATTERN);
    }

    @Test
    void theLimitIsPerAttempt() {
        AttemptEntity busy = fixture.createAttempt(STUDENT);
        AttemptEntity quiet = fixture.createAttempt(STUDENT);
        for (int i = 0; i < 3; i++) {
            service.issue(busy.getId(), STUDENT);
        }

        assertThat(service.issue(quiet.getId(), STUDENT).code()).matches(CODE_PATTERN);
    }

    @Test
    void concurrentRequestsLeaveOneLiveCode() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);

        List<Object> outcomes = runTogether(3, () -> service.issue(attempt.getId(), STUDENT));

        assertThat(outcomes).allSatisfy(outcome -> assertThat(outcome).isInstanceOf(IssuedPairingCode.class));
        assertThat(liveCodesOf(attempt)).hasSize(1);
        assertThat(codeRepository.countByAttemptIdAndCreatedAtAfter(attempt.getId(), Instant.EPOCH)).isEqualTo(3);
    }

    @Test
    void concurrentRequestsCannotSlipPastTheLimit() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);

        List<Object> outcomes = runTogether(8, () -> service.issue(attempt.getId(), STUDENT));

        assertThat(outcomes).filteredOn(IssuedPairingCode.class::isInstance).hasSize(3);
        assertThat(outcomes).filteredOn(PairingCodeRateLimitedException.class::isInstance).hasSize(5);
        assertThat(codeRepository.countByAttemptIdAndCreatedAtAfter(attempt.getId(), Instant.EPOCH)).isEqualTo(3);
        assertThat(liveCodesOf(attempt)).hasSize(1);
    }

    @Test
    void aHashCollisionDrawsAnotherCodeInsteadOfFailing() {
        AttemptEntity first = fixture.createAttempt(STUDENT);
        AttemptEntity second = fixture.createAttempt(STUDENT);
        String taken = service.issue(first.getId(), STUDENT).code().replace("-", "");
        doReturn(taken).doCallRealMethod().when(generator).generate();

        IssuedPairingCode issued = service.issue(second.getId(), STUDENT);

        assertThat(issued.code().replace("-", "")).isNotEqualTo(taken);
        assertThat(liveCodesOf(first)).hasSize(1);
        assertThat(liveCodesOf(second)).hasSize(1);
    }

    @Test
    void keepsAnswering409WhenNoFreeCodeCanBeDrawn() {
        AttemptEntity first = fixture.createAttempt(STUDENT);
        AttemptEntity second = fixture.createAttempt(STUDENT);
        String taken = service.issue(first.getId(), STUDENT).code().replace("-", "");
        doReturn(taken).when(generator).generate();

        assertThatThrownBy(() -> service.issue(second.getId(), STUDENT))
                .isInstanceOf(PairingCodeIssueConflictException.class);
        assertThat(liveCodesOf(second)).isEmpty();
        assertThat(liveCodesOf(first)).hasSize(1);
    }

    @Test
    void consumingReturnsTheStoredStateOfTheCode() {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        IssuedPairingCode issued = service.issue(attempt.getId(), STUDENT);
        clock.advance(Duration.ofSeconds(20));

        PairingCodeEntity consumed = store.consume(issued.code().replace("-", ""), clock.instant()).orElseThrow();

        assertThat(consumed.getConsumedAt()).isEqualTo(START.plusSeconds(20));
        assertThat(consumed.getLiveAttemptId()).isNull();
    }

    @Test
    void consumingACodeRevealsItsAttemptAndMarksItUsed() {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        IssuedPairingCode issued = service.issue(attempt.getId(), STUDENT);

        ConsumedPairingCode consumed = service.consume(issued.code());

        assertThat(consumed).isEqualTo(new ConsumedPairingCode(attempt.getId(), STUDENT));
        PairingCodeEntity row = codeRepository.findByCodeHash(hasher.hash(issued.code().replace("-", "")))
                .orElseThrow();
        assertThat(row.getConsumedAt()).isEqualTo(START);
        assertThat(row.getLiveAttemptId()).isNull();
    }

    @Test
    void aCodeCanOnlyBeConsumedOnce() {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        IssuedPairingCode issued = service.issue(attempt.getId(), STUDENT);
        service.consume(issued.code());

        assertThatThrownBy(() -> service.consume(issued.code())).isInstanceOf(PairingCodeInvalidException.class);
    }

    @Test
    void acceptsTheCodeTypedInLowerCaseWithoutTheDash() {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        IssuedPairingCode issued = service.issue(attempt.getId(), STUDENT);

        ConsumedPairingCode consumed = service.consume(issued.code().replace("-", "").toLowerCase(Locale.ROOT));

        assertThat(consumed.attemptId()).isEqualTo(attempt.getId());
    }

    @Test
    void aCodeExpiresWhenItsTtlHasElapsed() {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        IssuedPairingCode issued = service.issue(attempt.getId(), STUDENT);
        clock.advance(Duration.ofMinutes(5).plusSeconds(1));

        assertThatThrownBy(() -> service.consume(issued.code())).isInstanceOf(PairingCodeInvalidException.class);
    }

    @Test
    void aCodeStillWorksJustBeforeItExpires() {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        IssuedPairingCode issued = service.issue(attempt.getId(), STUDENT);
        clock.advance(Duration.ofMinutes(5).minusSeconds(1));

        assertThat(service.consume(issued.code()).attemptId()).isEqualTo(attempt.getId());
    }

    @Test
    void aCodeStopsWorkingAtItsExactExpiryInstant() {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        IssuedPairingCode issued = service.issue(attempt.getId(), STUDENT);
        clock.set(issued.expiresAt());

        assertThatThrownBy(() -> service.consume(issued.code())).isInstanceOf(PairingCodeInvalidException.class);
    }

    @Test
    void aReplacedCodeNeverLinksTheApp() {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        IssuedPairingCode first = service.issue(attempt.getId(), STUDENT);
        IssuedPairingCode second = service.issue(attempt.getId(), STUDENT);

        assertThatThrownBy(() -> service.consume(first.code())).isInstanceOf(PairingCodeInvalidException.class);
        assertThat(service.consume(second.code()).attemptId()).isEqualTo(attempt.getId());
    }

    @Test
    void aConsumedCodeDoesNotBlockIssuingANewOne() {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        IssuedPairingCode first = service.issue(attempt.getId(), STUDENT);
        service.consume(first.code());

        IssuedPairingCode second = service.issue(attempt.getId(), STUDENT);

        assertThat(service.consume(second.code()).attemptId()).isEqualTo(attempt.getId());
        assertThatThrownBy(() -> service.consume(first.code())).isInstanceOf(PairingCodeInvalidException.class);
    }

    @Test
    void unknownMalformedUsedExpiredAndReplacedCodesGetTheSameAnswer() {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        IssuedPairingCode used = service.issue(attempt.getId(), STUDENT);
        service.consume(used.code());
        IssuedPairingCode replaced = service.issue(attempt.getId(), STUDENT);
        IssuedPairingCode current = service.issue(attempt.getId(), STUDENT);
        clock.advance(Duration.ofMinutes(10));

        List<Throwable> answers = Stream.of("ZZZZ-ZZZZ", "not a code", "", null, used.code(), replaced.code(),
                        current.code())
                .map(code -> catchThrowable(() -> service.consume(code)))
                .toList();

        assertThat(answers).allSatisfy(answer -> assertThat(answer)
                .isInstanceOf(PairingCodeInvalidException.class)
                .hasMessage(answers.get(0).getMessage()));
    }

    @Test
    void twoParallelConsumesLeaveExactlyOneWinner() throws Exception {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        IssuedPairingCode issued = service.issue(attempt.getId(), STUDENT);

        List<Object> outcomes = runTogether(8, () -> service.consume(issued.code()));

        assertThat(outcomes).filteredOn(ConsumedPairingCode.class::isInstance).hasSize(1);
        assertThat(outcomes).filteredOn(PairingCodeInvalidException.class::isInstance).hasSize(7);
    }

    @Test
    void aLiveCodeIsReportedLiveWithoutBeingConsumed() {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        IssuedPairingCode issued = service.issue(attempt.getId(), STUDENT);

        assertThat(service.isLive(issued.code())).isTrue();
        assertThat(service.isLive(issued.code())).isTrue();
        assertThat(service.isLive(issued.code().replace("-", "").toLowerCase(Locale.ROOT))).isTrue();
        assertThat(codeRepository.findByCodeHash(hasher.hash(issued.code().replace("-", ""))))
                .hasValueSatisfying(stored -> {
                    assertThat(stored.getConsumedAt()).isNull();
                    assertThat(stored.getLiveAttemptId()).isEqualTo(attempt.getId());
                });
        assertThat(service.consume(issued.code()).attemptId()).isEqualTo(attempt.getId());
    }

    @Test
    void aConsumedCodeIsNotLive() {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        IssuedPairingCode issued = service.issue(attempt.getId(), STUDENT);
        service.consume(issued.code());

        assertThat(service.isLive(issued.code())).isFalse();
    }

    @Test
    void anExpiredCodeIsNotLiveFromItsExactExpiryInstant() {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        IssuedPairingCode issued = service.issue(attempt.getId(), STUDENT);
        clock.set(issued.expiresAt().minusSeconds(1));
        assertThat(service.isLive(issued.code())).isTrue();

        clock.set(issued.expiresAt());

        assertThat(service.isLive(issued.code())).isFalse();
    }

    @Test
    void aReplacedCodeIsNotLiveButItsReplacementIs() {
        AttemptEntity attempt = fixture.createAttempt(STUDENT);
        IssuedPairingCode first = service.issue(attempt.getId(), STUDENT);
        IssuedPairingCode second = service.issue(attempt.getId(), STUDENT);

        assertThat(service.isLive(first.code())).isFalse();
        assertThat(service.isLive(second.code())).isTrue();
    }

    @Test
    void unknownAndMalformedCodesAreNotLive() {
        assertThat(service.isLive("ABCD-EFGH")).isFalse();
        assertThat(service.isLive("not a code")).isFalse();
        assertThat(service.isLive("")).isFalse();
        assertThat(service.isLive(null)).isFalse();
    }

    /**
     * Runs the same call from several threads that are all released by a barrier at
     * the same moment, so they really overlap instead of running one after the other.
     * @return each call's result, or the exception it threw
     */
    private static <T> List<Object> runTogether(int callers, Callable<T> call) throws Exception {
        CyclicBarrier barrier = new CyclicBarrier(callers);
        ExecutorService executor = Executors.newFixedThreadPool(callers);
        try {
            List<Future<Object>> futures = new ArrayList<>();
            for (int i = 0; i < callers; i++) {
                futures.add(executor.submit(() -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    try {
                        return call.call();
                    } catch (RuntimeException failure) {
                        return failure;
                    }
                }));
            }
            List<Object> outcomes = new ArrayList<>();
            for (Future<Object> future : futures) {
                outcomes.add(future.get(30, TimeUnit.SECONDS));
            }
            return outcomes;
        } finally {
            executor.shutdownNow();
        }
    }

    private List<PairingCodeEntity> liveCodesOf(AttemptEntity attempt) {
        return codeRepository.findAll().stream()
                .filter(code -> attempt.getId().equals(code.getLiveAttemptId()))
                .toList();
    }
}
