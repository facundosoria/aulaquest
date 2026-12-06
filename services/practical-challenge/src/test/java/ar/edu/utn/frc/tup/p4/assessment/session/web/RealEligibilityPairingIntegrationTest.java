package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.PairingCodeJpaRepository;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptDeadlinePort;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.entities.AttemptTemplateBindingEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.util.Optional;
import java.time.temporal.ChronoUnit;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Full API regression coverage using the production eligibility adapter and durable binding rows. */
@SpringBootTest(properties = "app.assessment.pairing-pepper-ref=inline:integration-test-pepper")
@AutoConfigureMockMvc
class RealEligibilityPairingIntegrationTest {

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";
    private static final String STUDENT = "10000000-0000-4000-8000-000000000009";

    @Autowired private MockMvc mockMvc;
    @Autowired private AttemptJpaRepository attempts;
    @Autowired private AttemptTemplateBindingJpaRepository bindings;
    @Autowired private PairingCodeJpaRepository pairingCodes;
    @Autowired private LanguageJpaRepository languages;
    @Autowired private ProfileJpaRepository profiles;
    @Autowired private ChallengeTypeJpaRepository challengeTypes;
    @Autowired private PracticalChallengeJpaRepository challenges;
    @Autowired private JdbcTemplate jdbc;

    @MockitoBean(answers = org.mockito.Answers.CALLS_REAL_METHODS) private AttemptDeadlinePort deadlines;

    @Test
    void onlyAnAttemptWithMatchingPersistedSanitizedProviderProvenanceGetsAPairingCode() throws Exception {
        when(deadlines.deadlineOf(any())).thenReturn(Optional.of(Instant.now().plus(1, ChronoUnit.HOURS)));
        var attempt = new AttemptFixture(languages, profiles, challengeTypes, challenges, attempts)
                .createAttempt(STUDENT);
        jdbc.update("update practical_challenges set version_commit_sha = ?, sanitized_template_commit_sha = ? "
                + "where practical_challenge_id = ?", SHA, SHA, attempt.getPracticalChallenge().getId());
        var challenge = challenges.findById(attempt.getPracticalChallenge().getId()).orElseThrow();
        // Point the immutable persisted source at the challenge's trusted template URL.
        jdbc.update("update practical_challenges set repository_url = ? where practical_challenge_id = ?",
                "https://github.com/org/challenge", challenge.getId());
        attempts.flush();
        bindings.saveAndFlush(AttemptTemplateBindingEntity.builder().attemptId(attempt.getId())
                .templateRepository("https://github.com/org/challenge").templateCommitSha(SHA)
                .sanitizedTemplateCommitSha(SHA).workspaceCommitSha("abcdef0123456789abcdef0123456789abcdef01")
                .treeSha("fedcba9876543210fedcba9876543210fedcba98")
                .statementHash("a".repeat(64)).verifiedAt(Instant.now()).build());

        MvcResult issued = mockMvc.perform(post(pairingUrl(attempt.getId()))
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user").header(IdentityHeaders.USER_ID, STUDENT).header(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value(org.hamcrest.Matchers.matchesPattern("[A-HJ-NP-Z2-9]{4}-[A-HJ-NP-Z2-9]{4}")))
                .andReturn();
        String body = issued.getResponse().getContentAsString();
        assertThat(body).doesNotContain("integration-test-pepper", "pepper", "secret", "code_hash");
        assertThat(pairingCodes.findAll()).filteredOn(row -> row.getAttemptId().equals(attempt.getId())).hasSize(1);

        var unbound = new AttemptFixture(languages, profiles, challengeTypes, challenges, attempts)
                .createAttempt(STUDENT);
        jdbc.update("update practical_challenges set version_commit_sha = ?, sanitized_template_commit_sha = ? "
                + "where practical_challenge_id = ?", SHA, SHA, unbound.getPracticalChallenge().getId());
        jdbc.update("update attempts set repository_url = ? where attempt_id = ?",
                "https://github.com/org/url-only", unbound.getId());
        mockMvc.perform(post(pairingUrl(unbound.getId())).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT).header(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001").header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/environment-not-eligible"));
        assertThat(pairingCodes.findAll()).filteredOn(row -> row.getAttemptId().equals(unbound.getId())).isEmpty();
    }

    private String pairingUrl(String attemptId) {
        return "/api/practical-challenge/assessment/attempts/" + attemptId + "/pairing-codes";
    }
}
