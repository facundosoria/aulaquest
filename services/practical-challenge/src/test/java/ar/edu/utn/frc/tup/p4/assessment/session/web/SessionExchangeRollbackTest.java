package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.ExchangeCommand;
import ar.edu.utn.frc.tup.p4.assessment.session.application.PairingCodeService;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionExchangeService;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.ConsentRecord;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.GitRemote;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.GitRemotePort;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentConsentJpaRepository;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.ConsentCatalog;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PairingCodeJpaRepository;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.DeviceKeyFixture;
import ar.edu.utn.frc.tup.p4.support.TestRequestIdentity;
import ar.edu.utn.frc.tup.p4.workspace.application.port.StudentIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.domain.StudentIdentity;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;

/**
 * The consent and the session go in one transaction: if anything fails after the
 * consent was inserted, neither row exists and the code is not burnt.
 */
@SpringBootTest(properties = {
        "app.assessment.mock.enabled=true",
        "app.assessment.pairing-pepper-ref=inline:test-pepper"})
class SessionExchangeRollbackTest {

    @TestConfiguration
    static class AuthorIdentityConfig {

        @Bean
        StudentIdentityProvider authorIdentityProvider() {
            return studentId -> StudentIdentity.of("12345678", studentId, null, null);
        }
    }

    private static final String STUDENT = "student-1";

    @Autowired
    private PairingCodeService pairingCodes;

    @Autowired
    private SessionExchangeService exchanges;

    @Autowired
    private ConsentCatalog catalog;

    @Autowired
    private AssessmentConsentJpaRepository consents;

    @Autowired
    private PairingCodeJpaRepository codes;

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
    private GitRemotePort gitRemote;

    @Test
    void aFailureAfterTheConsentInsertLeavesNoConsentNoSessionAndTheCodeUnburnt() {
        AttemptEntity attempt = new AttemptFixture(languageRepository, profileRepository, challengeTypeRepository,
                challengeRepository, attemptRepository).createAttempt(STUDENT);
        String code;
        try (var identity = TestRequestIdentity.service(attempt.getOrganizationId())) {
            code = pairingCodes.issue(attempt.getId(), STUDENT).code();
        }
        ExchangeCommand command = new ExchangeCommand(code, spki(new DeviceKeyFixture()),
                UUID.randomUUID().toString(), new ConsentRecord(catalog.current().version(),
                        Instant.now().minusSeconds(30), catalog.current().textHash()), "1.0.0", "Windows 11",
                false);
        when(gitRemote.remoteFor(any())).thenThrow(new IllegalStateException("proxy down"));

        assertThatThrownBy(() -> exchanges.exchange("1.0", "10.0.0.1", command))
                .isInstanceOf(IllegalStateException.class);

        assertThat(consents.findByAttemptIdOrderByRecordedAtAsc(attempt.getId())).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from assessment_sessions where attempt_id = ?", Long.class,
                attempt.getId())).isZero();
        assertThat(codes.findAll().stream().filter(row -> attempt.getId().equals(row.getAttemptId()))
                .allMatch(row -> row.getConsumedAt() == null)).isTrue();

        doReturn(new GitRemote("http://proxy/repo.git", "main")).when(gitRemote).remoteFor(any());
        assertThat(exchanges.exchange("1.0", "10.0.0.1", command).sessionId()).isNotNull();
        assertThat(consents.findByAttemptIdOrderByRecordedAtAsc(attempt.getId())).hasSize(1);
    }

    private static String spki(DeviceKeyFixture device) {
        byte[] prefix = java.util.HexFormat.of().parseHex("302a300506032b6570032100");
        byte[] raw = java.util.Base64.getDecoder().decode(device.publicKeyBase64());
        byte[] encoded = java.util.Arrays.copyOf(prefix, prefix.length + raw.length);
        System.arraycopy(raw, 0, encoded, prefix.length, raw.length);
        return java.util.Base64.getEncoder().encodeToString(encoded);
    }
}
