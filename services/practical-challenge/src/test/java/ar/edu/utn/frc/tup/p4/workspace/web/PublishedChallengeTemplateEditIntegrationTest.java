package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationStore;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.support.ProvisionedChallenges;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateVersionState;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator;
import ar.edu.utn.frc.tup.p4.workspace.support.TemplateSyncRequests;
import ar.edu.utn.frc.tup.p4.workspace.support.TestGitProviderConfiguration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Over HTTP, a published challenge keeps accepting authoring writes: the edit becomes the draft of its next
 * publication revision, and the attempts already started stay on the revision they were built from.
 */
@SpringBootTest(properties = {
        "app.git.default-provider=local",
        "authz.mode=on",
        "app.git.github.base-template-repository=https://git.test/org/base-template",
        "app.git.github.base-template-commit-sha=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
})
@AutoConfigureMockMvc
@Import(TestGitProviderConfiguration.class)
class PublishedChallengeTemplateEditIntegrationTest {

    private static final UUID ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");

    private static final Set<String> AUTHORIZED_PERMISSIONS = Set.of(
            "practical-challenge.challenge.read",
            "practical-challenge.challenge.write",
            "practical-challenge.challenge-authoring.read");

    private static final String CHALLENGES = "/api/practical-challenge/challenges";

    private static final String STATEMENT_PATH = "template/consigna.md";

    private static final String STARTER_PATH = "template/starter/Main.java";

    private static final String PUBLIC_CASE_PATH = "template/tests/public/SumaParesTest.java";

    private static final String RESERVED_CASE_PATH = "template/tests/private/ReservedTest.java";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PracticalChallengeJpaRepository challenges;

    @Autowired
    private TemplateWriteCoordinator versions;

    @MockitoBean
    private PublicationStore publications;

    @MockitoBean
    private PermissionSource permissionSource;

    @MockitoBean
    private ServiceTokenProvider serviceTokenProvider;

    @BeforeEach
    void grantsAuthoringPermissions() {
        when(permissionSource.load(any(UUID.class))).thenAnswer(invocation -> new PermissionSnapshot(
                invocation.getArgument(0), ORGANIZATION_ID, 1, AUTHORIZED_PERMISSIONS));
    }

    @Test
    void anUnpublishedChallengeStillSyncs() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        mockMvc.perform(save(challengeId, professor, "class First {}")).andExpect(status().isOk());
        String firstMain = versionCommitSha(challengeId);

        mockMvc.perform(save(challengeId, professor, "class Second {}")).andExpect(status().isOk());

        assertThat(versionCommitSha(challengeId)).isNotEqualTo(firstMain);
    }

    @Test
    void aPublishedChallengeAcceptsAnotherSaveThatBecomesItsNextRevisionDraft() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        mockMvc.perform(save(challengeId, professor, "class Main {}")).andExpect(status().isOk());
        publish(challengeId);
        String publishedMain = versionCommitSha(challengeId);
        long acceptedBefore = acceptedVersions(challengeId);

        mockMvc.perform(save(challengeId, professor, "class Edited {}")).andExpect(status().isOk());

        assertThat(versionCommitSha(challengeId)).isNotEqualTo(publishedMain);
        assertThat(acceptedVersions(challengeId)).isEqualTo(acceptedBefore + 1);
    }

    @Test
    void aPublishedChallengeAcceptsAStatementEdit() throws Exception {
        String professor = UUID.randomUUID().toString();
        String challengeId = createChallengeAs(professor);
        mockMvc.perform(save(challengeId, professor, "class Main {}")).andExpect(status().isOk());
        publish(challengeId);

        mockMvc.perform(editStatement(challengeId, professor, "# Edited statement"))
                .andExpect(status().is2xxSuccessful());
    }

    private long acceptedVersions(String challengeId) {
        return versions.history(challengeId, 100).stream()
                .filter(version -> version.state() == TemplateVersionState.ACCEPTED).count();
    }

    private void publish(String challengeId) {
        when(publications.findLatest(challengeId)).thenReturn(Optional.of(
                new PublicationStore.StoredPublication("freeze-1", "fingerprint", null, Instant.now())));
    }

    private String versionCommitSha(String challengeId) {
        return challenges.findById(challengeId).orElseThrow().getVersionCommitSha();
    }

    private MockHttpServletRequestBuilder save(String challengeId, String professor, String starter)
            throws Exception {
        HttpHeaders headers = user(professor);
        String files = "["
                + "{\"path\":\"" + STATEMENT_PATH + "\",\"content\":\"# Add two numbers\"},"
                + "{\"path\":\"" + STARTER_PATH + "\",\"content\":\"" + starter + "\"},"
                + "{\"path\":\"" + PUBLIC_CASE_PATH + "\",\"content\":\"class SumaParesTest {}\"},"
                + "{\"path\":\"" + RESERVED_CASE_PATH + "\",\"content\":\"class ReservedTest {}\"}]";
        return post(CHALLENGES + "/" + challengeId + "/template/sync")
                .headers(headers)
                .contentType(MediaType.APPLICATION_JSON)
                .content(TemplateSyncRequests.body(mockMvc, CHALLENGES, challengeId, headers, files));
    }

    private MockHttpServletRequestBuilder editStatement(String challengeId, String professor, String statement)
            throws Exception {
        HttpHeaders headers = user(professor);
        String mainSha = mockMvc.perform(get(CHALLENGES + "/" + challengeId + "/template/files").headers(headers))
                .andReturn().getResponse().getHeader("X-Template-Main-Sha");
        return patch(CHALLENGES + "/" + challengeId)
                .headers(headers)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"statement\":\"" + statement + "\",\"expected_main_sha\":\"" + mainSha + "\"}");
    }

    private String createChallengeAs(String professorId) throws Exception {
        String challengeId = UUID.randomUUID().toString();
        mockMvc.perform(post(CHALLENGES)
                        .headers(user(professorId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"challenge_id\":\"" + challengeId + "\",\"title\":\"Add two numbers\","
                                + "\"statement\":\"Read two numbers and print their sum.\","
                                + "\"difficulty\":\"BASIC\",\"type\":\"ALGORITHMS_WITH_AUTOMATIC_TESTS\","
                                + "\"language\":\"JAVA\",\"course_id\":\"course-1\"}"))
                .andExpect(status().isCreated());
        ProvisionedChallenges.awaitReady(mockMvc, challengeId);
        return challengeId;
    }

    private static HttpHeaders user(String userId) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, userId);
        headers.add(IdentityHeaders.USER_ROLES, "PROFESSOR");
        headers.add(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID.toString());
        return headers;
    }
}
