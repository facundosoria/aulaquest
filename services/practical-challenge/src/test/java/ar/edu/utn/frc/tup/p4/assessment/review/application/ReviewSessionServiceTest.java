package ar.edu.utn.frc.tup.p4.assessment.review.application;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.ReviewMode;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewArchiveTooLargeException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewCodeInvalidException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewNotAvailableException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewSessionConflictException;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.ReviewSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.ReviewSessionStore;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewExchangeResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewSessionResponse;
import ar.edu.utn.frc.tup.p4.assessment.review.web.dto.ReviewSessionStatusResponse;
import ar.edu.utn.frc.tup.p4.assessment.session.application.ContractVersionPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.ChallengeEnvironmentPort;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PairingCodeGenerator;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PairingCodeHasher;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.ReviewSourceRateLimiter;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.mockito.ArgumentCaptor;

/** Review codes are one-time, runnable deliveries get a token and the archive is stored once. */
class ReviewSessionServiceTest {

    private static final String ATTEMPT = "attempt-1";
    private static final String TEACHER = "professor-1";
    private static final String SHA = "a".repeat(40);
    private static final Instant NOW = Instant.parse("2026-10-21T12:00:00Z");
    private static final UUID REVIEW = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final byte[] ZIP = {1, 2, 3};
    private static final String ARCHIVE_SHA = "f".repeat(64);

    private AttemptJpaRepository attempts;
    private ReviewModeResolver modes;
    private ReviewSessionStore sessions;
    private PairingCodeGenerator generator;
    private PairingCodeHasher hasher;
    private AssessmentProperties properties;
    private ReviewTokenService tokens;
    private ReviewArchiveService archives;
    private ReviewTicketService tickets;
    private ChallengeEnvironmentPort environment;
    private ReviewSourceRateLimiter rateLimiter;
    private ContractVersionPolicy contractVersions;
    private ReviewSessionService service;

    @BeforeEach
    void setUp() {
        attempts = mock(AttemptJpaRepository.class);
        modes = mock(ReviewModeResolver.class);
        sessions = mock(ReviewSessionStore.class);
        generator = mock(PairingCodeGenerator.class);
        hasher = mock(PairingCodeHasher.class);
        properties = mock(AssessmentProperties.class);
        tokens = mock(ReviewTokenService.class);
        archives = mock(ReviewArchiveService.class);
        tickets = mock(ReviewTicketService.class);
        environment = mock(ChallengeEnvironmentPort.class);
        rateLimiter = mock(ReviewSourceRateLimiter.class);
        contractVersions = mock(ContractVersionPolicy.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<ChallengeEnvironmentPort> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(environment);
        when(properties.launchScheme()).thenReturn("tpi-assessment");
        service = new ReviewSessionService(attempts, modes, sessions, generator, hasher, properties, tokens,
                archives, tickets, provider, rateLimiter, contractVersions, "/api/practical-challenge/public",
                Duration.ofHours(1), Duration.ofHours(1), Duration.ofHours(1), Duration.ofHours(4),
                Duration.ofMinutes(15), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void issuesADisplayedCodeWithItsExpiryAndLaunchLink() {
        when(attempts.findByIdWithEvaluationContext(ATTEMPT)).thenReturn(Optional.of(attempt(SHA)));
        when(modes.resolve(any())).thenReturn(ReviewMode.PREVIEW_FRONT);
        when(environment.stackOf(any())).thenReturn(Map.of("toolchains", java.util.List.of()));
        when(generator.generate()).thenReturn("ABCDEFGH");
        when(hasher.hash("ABCDEFGH")).thenReturn("hash");
        when(sessions.issue(eq(ATTEMPT), eq(TEACHER), eq("hash"), any()))
                .thenReturn(ReviewSessionEntity.builder().id(REVIEW).codeExpiresAt(NOW.plusSeconds(3600)).build());
        when(tickets.issue(ATTEMPT, TEACHER, "hash")).thenReturn("ticket");

        IssuedReviewSession issued = service.issue(ATTEMPT, TEACHER);

        assertThat(issued.code()).isEqualTo("ABCD-EFGH");
        assertThat(issued.expiresAt()).isEqualTo(NOW.plusSeconds(3600));
        assertThat(issued.ticket()).isEqualTo("ticket");
        assertThat(issued.launchUri()).isEqualTo("tpi-assessment://review?code=ABCD-EFGH&ticket=ticket");
    }

    @Test
    void refusesAnAttemptWithoutADelivery() {
        when(attempts.findByIdWithEvaluationContext(ATTEMPT)).thenReturn(Optional.of(attempt(null)));

        assertThatThrownBy(() -> service.issue(ATTEMPT, TEACHER))
                .isInstanceOf(ReviewNotAvailableException.class);
        verify(sessions, never()).issue(anyString(), anyString(), anyString(), any());
    }

    @Test
    void refusesADeliveryThatCannotRunInDesktop() {
        when(attempts.findByIdWithEvaluationContext(ATTEMPT)).thenReturn(Optional.of(attempt(SHA)));
        when(modes.resolve(any())).thenReturn(ReviewMode.TESTS_ONLY);

        assertThatThrownBy(() -> service.issue(ATTEMPT, TEACHER))
                .isInstanceOf(ReviewNotAvailableException.class);
    }

    @Test
    void exchangesTheCodeForTheTokenAndTheVerifiedPackage() {
        when(attempts.findByIdWithEvaluationContext(ATTEMPT)).thenReturn(Optional.of(attempt(SHA)));
        when(modes.resolve(any())).thenReturn(ReviewMode.PREVIEW_FRONT);
        when(environment.stackOf(any())).thenReturn(Map.of("toolchains", java.util.List.of()));
        when(generator.generate()).thenReturn("ABCDEFGH");
        when(hasher.hash("ABCDEFGH")).thenReturn("hash");
        when(tokens.issue()).thenReturn(new ReviewTokenService.IssuedToken("token", "digest"));
        when(sessions.findLiveByCodeHash("hash")).thenReturn(Optional.of(ReviewSessionEntity.builder()
                .id(REVIEW).attemptId(ATTEMPT).teacherId(TEACHER).codeHash("hash").build()));
        when(sessions.consumeWithArchive(eq("hash"), eq("digest"), any(), any()))
                .thenReturn(ReviewSessionEntity.builder()
                        .id(REVIEW).attemptId(ATTEMPT).teacherId(TEACHER).codeHash("hash").build());
        when(archives.build(ATTEMPT, TEACHER)).thenReturn(new ReviewArchiveService.Archive(ZIP, ARCHIVE_SHA, 3));

        when(tickets.matches("ticket", ATTEMPT, TEACHER, "hash")).thenReturn(true);

        ReviewExchangeResponse response = service.exchange("1.1", "127.0.0.1", "ABCD-EFGH", "ticket");

        assertThat(response.reviewToken()).isEqualTo("token");
        assertThat(response.expiresAt()).isEqualTo(NOW.plusSeconds(3600));
        assertThat(response.reviewPackage().submittedSha()).isEqualTo(SHA);
        assertThat(response.reviewPackage().archive().url())
                .isEqualTo("/api/practical-challenge/public/review/sessions/" + REVIEW + "/archive");
        assertThat(response.reviewPackage().archive().sha256()).isEqualTo(ARCHIVE_SHA);
        assertThat(response.reviewPackage().archive().bytes()).isEqualTo(3);
        verify(rateLimiter).acquire("127.0.0.1");
        verify(rateLimiter).release("127.0.0.1");
        verify(archives).requireReviewAccess(ATTEMPT, TEACHER);
        ArgumentCaptor<ReviewSessionStore.ArchiveRow> stored = ArgumentCaptor.forClass(
                ReviewSessionStore.ArchiveRow.class);
        verify(sessions).consumeWithArchive(eq("hash"), eq("digest"), eq(NOW.plusSeconds(3600)), stored.capture());
        assertThat(stored.getValue().attemptId()).isEqualTo(ATTEMPT);
        assertThat(stored.getValue().submittedSha()).isEqualTo(SHA);
        assertThat(stored.getValue().policyVersion()).isEqualTo(ReviewArchiveService.ARCHIVE_POLICY_VERSION);
        assertThat(stored.getValue().bytes()).isEqualTo(ZIP);
        assertThat(stored.getValue().sha256()).isEqualTo(ARCHIVE_SHA);
        assertThat(stored.getValue().sourceReviewId()).isNull();
    }

    @Test
    void buildsThePackageBeforeConsumingTheCodeSoADeterministicFailureKeepsItLive() {
        when(hasher.hash("ABCDEFGH")).thenReturn("hash");
        when(sessions.findLiveByCodeHash("hash")).thenReturn(Optional.of(ReviewSessionEntity.builder()
                .id(REVIEW).attemptId(ATTEMPT).teacherId(TEACHER).codeHash("hash").build()));
        when(sessions.isCodeLive("hash")).thenReturn(true);
        when(attempts.findByIdWithEvaluationContext(ATTEMPT)).thenReturn(Optional.of(attempt(SHA)));
        when(modes.resolve(any())).thenReturn(ReviewMode.PREVIEW_FRONT);
        when(environment.stackOf(any())).thenReturn(Map.of("toolchains", java.util.List.of()));
        when(tickets.matches("ticket", ATTEMPT, TEACHER, "hash")).thenReturn(true);
        when(archives.build(ATTEMPT, TEACHER)).thenThrow(new ReviewArchiveTooLargeException());

        assertThatThrownBy(() -> service.exchange("1.1", "127.0.0.1", "ABCD-EFGH", "ticket"))
                .isInstanceOf(ReviewArchiveTooLargeException.class);

        verify(sessions, never()).consumeWithArchive(anyString(), anyString(), any(), any());
        verify(rateLimiter, never()).release(anyString());
    }

    @Test
    void refusesAnExchangeWithoutAMatchingTicket() {
        when(attempts.findByIdWithEvaluationContext(ATTEMPT)).thenReturn(Optional.of(attempt(SHA)));
        when(hasher.hash("ABCDEFGH")).thenReturn("hash");
        when(sessions.findLiveByCodeHash("hash")).thenReturn(Optional.of(ReviewSessionEntity.builder()
                .id(REVIEW).attemptId(ATTEMPT).teacherId(TEACHER).codeHash("hash").build()));
        when(tickets.matches("other-ticket", ATTEMPT, TEACHER, "hash")).thenReturn(false);

        assertThatThrownBy(() -> service.exchange("1.1", "127.0.0.1", "ABCD-EFGH", "other-ticket"))
                .isInstanceOf(ReviewCodeInvalidException.class);
        verify(sessions, never()).consumeWithArchive(anyString(), anyString(), any(), any());
    }

    @Test
    void aMalformedCodeNeverConsumesTheRateAllowance() {
        assertThatThrownBy(() -> service.exchange("1.1", "127.0.0.1", "bad", "ticket"))
                .isInstanceOf(ReviewCodeInvalidException.class);
        verify(rateLimiter).acquire("127.0.0.1");
        verify(rateLimiter, never()).release(anyString());
    }

    @Test
    void buildsTheWebAnswerWithTheLaunchCommands() {
        IssuedReviewSession issued = new IssuedReviewSession("ABCD-EFGH", NOW,
                "tpi-assessment://review?code=ABCD-EFGH&ticket=ticket", "ticket");

        ReviewSessionResponse response = service.response(issued, "irm 'url' | iex", "curl 'url' | sh");

        assertThat(response.code()).isEqualTo("ABCD-EFGH");
        assertThat(response.downloadUrl()).isNull();
        assertThat(response.windowsLaunchCommand()).isEqualTo("irm 'url' | iex");
    }

    @Test
    void reportsTheExtensionWindowAndExtendsOnlyInsideIt() {
        Instant consumedAt = NOW.minus(Duration.ofHours(1).plusMinutes(45));
        ReviewSessionEntity session = ReviewSessionEntity.builder()
                .id(REVIEW).attemptId(ATTEMPT).teacherId(TEACHER).consumedAt(consumedAt)
                .tokenHash("digest").tokenExpiresAt(NOW.plus(Duration.ofMinutes(15))).build();

        ReviewSessionStatusResponse status = service.status(session);

        assertThat(status.active()).isTrue();
        assertThat(status.expiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(15)));
        assertThat(status.extendableAt()).isEqualTo(NOW);
        assertThat(status.canExtend()).isTrue();
        assertThat(status.maxExpiresAt()).isEqualTo(consumedAt.plus(Duration.ofHours(4)));

        ReviewSessionStatusResponse extended = service.extend(session);

        assertThat(extended.expiresAt()).isEqualTo(NOW.plus(Duration.ofHours(1)).plus(Duration.ofMinutes(15)));
        verify(sessions).extendToken(session, extended.expiresAt());
    }

    @Test
    void refusesAnExtensionBeforeItsLastMinutesOrPastItsCap() {
        Instant earlyConsumed = NOW.minus(Duration.ofMinutes(10));
        ReviewSessionEntity early = ReviewSessionEntity.builder()
                .id(REVIEW).attemptId(ATTEMPT).teacherId(TEACHER).consumedAt(earlyConsumed)
                .tokenHash("digest").tokenExpiresAt(NOW.plus(Duration.ofHours(2))).build();

        assertThat(service.status(early).canExtend()).isFalse();
        assertThatThrownBy(() -> service.extend(early)).isInstanceOf(ReviewSessionConflictException.class);

        Instant cappedConsumed = NOW.minus(Duration.ofHours(3).plusMinutes(45));
        ReviewSessionEntity capped = ReviewSessionEntity.builder()
                .id(REVIEW).attemptId(ATTEMPT).teacherId(TEACHER).consumedAt(cappedConsumed)
                .tokenHash("digest").tokenExpiresAt(NOW.plus(Duration.ofMinutes(15))).build();

        assertThat(service.status(capped).canExtend()).isFalse();
        assertThatThrownBy(() -> service.extend(capped)).isInstanceOf(ReviewSessionConflictException.class);
        verify(sessions, never()).extendToken(any(), any());
    }

    @Test
    void revokesTheTokenDigestWithoutTouchingTheDraft() {
        ReviewSessionEntity session = ReviewSessionEntity.builder()
                .id(REVIEW).attemptId(ATTEMPT).teacherId(TEACHER).consumedAt(NOW.minusSeconds(60))
                .tokenHash("digest").tokenExpiresAt(NOW.plus(Duration.ofHours(2))).build();

        service.revoke(session);

        assertThat(session.getTokenHash()).isNull();
        assertThat(session.getTokenExpiresAt()).isEqualTo(NOW);
        verify(sessions).revokeToken(session, NOW);
    }

    @Test
    void findsTheLiveSessionOfTheWebAndExtendsIt() {
        ReviewSessionEntity session = ReviewSessionEntity.builder()
                .id(REVIEW).attemptId(ATTEMPT).teacherId(TEACHER).consumedAt(NOW.minus(Duration.ofHours(2)))
                .tokenHash("digest").tokenExpiresAt(NOW.plus(Duration.ofMinutes(15))).build();
        when(sessions.findActiveToken(ATTEMPT, TEACHER, NOW)).thenReturn(Optional.of(session));

        assertThat(service.activeStatus(ATTEMPT, TEACHER).active()).isTrue();
        assertThat(service.extendActive(ATTEMPT, TEACHER).expiresAt())
                .isEqualTo(NOW.plus(Duration.ofHours(1)).plus(Duration.ofMinutes(15)));
    }

    private static AttemptEntity attempt(String sha) {
        return AttemptEntity.builder().id(ATTEMPT).submittedSha(sha).build();
    }
}
