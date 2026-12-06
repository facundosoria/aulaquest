package ar.edu.utn.frc.tup.p4.assessment.git.application;

import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyException;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyFailure;
import ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineUploadClaimService;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.IssuedSignatureChallenge;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AttemptNotActiveException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionExpiredException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionNotActiveException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionRevokedException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.InMemorySignatureChallengeStore;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;
import ar.edu.utn.frc.tup.p4.support.DeviceKeyFixture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GitProxyAuthenticatorTest {

    private static final Instant NOW = Instant.parse("2026-10-05T12:00:00Z");
    private static final UUID SESSION_ID = UUID.randomUUID();
    private static final String ATTEMPT = "attempt-1";
    private final UUID installId = UUID.randomUUID();
    private final DeviceKeyFixture device = new DeviceKeyFixture();
    private final SessionStore sessions = mock(SessionStore.class);
    private final SessionAccessPolicy policy = mock(SessionAccessPolicy.class);
    private final InMemorySignatureChallengeStore challenges = new InMemorySignatureChallengeStore();
    private GitProxyAuthenticator authenticator;

    @BeforeEach
    void setUp() {
        authenticator = new GitProxyAuthenticator(sessions, policy, challenges, mock(DeadlineUploadClaimService.class));
        AssessmentSessionEntity session = AssessmentSessionEntity.builder().id(SESSION_ID).attemptId(ATTEMPT)
                .studentId("student-1").activeAttemptId(ATTEMPT).deviceKeyId(device.keyId())
                .devicePublicKey(spki(device)).installId(installId).tokenExpiresAt(NOW.plusSeconds(600))
                .scopes("GIT,INGEST").createdAt(NOW).state(ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionState.ACTIVE)
                .liveness(ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionLiveness.ONLINE).build();
        when(sessions.activeOf(ATTEMPT)).thenReturn(java.util.Optional.of(session));
        doNothing().when(policy).authorize(any(), eq(SessionScope.GIT), eq(NOW));
    }

    @Test
    void acceptsGatewayAttemptIdentityWithDeviceProof() {
        assertThat(authenticator.authenticate(validAttempt(), null).session().getId()).isEqualTo(SESSION_ID);
    }

    @Test
    void deniesMismatchedSessionOrAttemptAndMissingGitScope() {
        GitAuthAttempt wrongPath = withPath(validAttempt(), UUID.randomUUID());
        assertFailure(wrongPath, GitProxyFailure.ACCESS_DENIED);
        GitAuthAttempt wrongAttempt = new GitAuthAttempt("other-attempt", Set.of(SessionScope.GIT),
                "missing", installId.toString(), "bad", SESSION_ID, NOW);
        assertFailure(wrongAttempt, GitProxyFailure.SESSION_TOKEN_INVALID);
        GitAuthAttempt noGit = new GitAuthAttempt(ATTEMPT, Set.of(SessionScope.INGEST),
                "missing", installId.toString(), "bad", SESSION_ID, NOW);
        assertFailure(noGit, GitProxyFailure.ACCESS_DENIED);
    }

    @Test
    void refusesInvalidDeviceProof() {
        GitAuthAttempt invalid = new GitAuthAttempt(ATTEMPT, Set.of(SessionScope.GIT),
                "missing", installId.toString(), "bad", SESSION_ID, NOW);
        assertFailure(invalid, GitProxyFailure.DEVICE_PROOF_INVALID);
    }

    @Test
    void requiresGatewayValidatedAttemptIdentity() {
        GitAuthAttempt withoutAttempt = new GitAuthAttempt(" ", Set.of(SessionScope.GIT),
                "challenge", installId.toString(), "proof", SESSION_ID, NOW);
        assertFailure(withoutAttempt, GitProxyFailure.AUTHENTICATION_REQUIRED);
    }

    @Test
    void translatesARevokedSession() {
        doThrow(new SessionRevokedException()).when(policy).authorize(any(), eq(SessionScope.GIT), eq(NOW));
        assertFailure(validAttempt(), GitProxyFailure.SESSION_REVOKED);
    }

    @Test
    void translatesAnExpiredSession() {
        doThrow(new SessionExpiredException()).when(policy).authorize(any(), eq(SessionScope.GIT), eq(NOW));
        assertFailure(validAttempt(), GitProxyFailure.SESSION_EXPIRED);
    }

    @Test
    void translatesAnAccessDenial() {
        doThrow(new AssessmentAccessDeniedException()).when(policy).authorize(any(), eq(SessionScope.GIT), eq(NOW));
        assertFailure(validAttempt(), GitProxyFailure.ACCESS_DENIED);
    }

    @Test
    void translatesASessionThatIsNoLongerActive() {
        doThrow(new SessionNotActiveException()).when(policy).authorize(any(), eq(SessionScope.GIT), eq(NOW));
        assertFailure(validAttempt(), GitProxyFailure.SESSION_NOT_ACTIVE);
    }

    @Test
    void translatesAnAttemptThatIsNoLongerActive() {
        doThrow(new AttemptNotActiveException()).when(policy).authorize(any(), eq(SessionScope.GIT), eq(NOW));
        assertFailure(validAttempt(), GitProxyFailure.ATTEMPT_NOT_ACTIVE);
    }

    private GitAuthAttempt validAttempt() {
        IssuedSignatureChallenge issued = challenges.issue(SESSION_ID.toString(), ATTEMPT, NOW, Duration.ofSeconds(60));
        return new GitAuthAttempt(ATTEMPT, Set.of(SessionScope.GIT), issued.challengeId(), installId.toString(),
                device.sign(issued.challenge()), SESSION_ID, NOW);
    }

    private static GitAuthAttempt withPath(GitAuthAttempt attempt, UUID path) {
        return new GitAuthAttempt(attempt.attemptId(), attempt.scopes(), attempt.challengeId(), attempt.installId(),
                attempt.deviceProof(), path, attempt.now());
    }

    private void assertFailure(GitAuthAttempt attempt, GitProxyFailure expected) {
        assertThatThrownBy(() -> authenticator.authenticate(attempt, null)).isInstanceOf(GitProxyException.class)
                .extracting(failure -> ((GitProxyException) failure).failure()).isEqualTo(expected);
    }

    private static String spki(DeviceKeyFixture key) {
        byte[] prefix = java.util.HexFormat.of().parseHex("302a300506032b6570032100");
        byte[] raw = Base64.getDecoder().decode(key.publicKeyBase64());
        byte[] encoded = java.util.Arrays.copyOf(prefix, prefix.length + raw.length);
        System.arraycopy(raw, 0, encoded, prefix.length, raw.length);
        return Base64.getEncoder().encodeToString(encoded);
    }
}
