package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web;

import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.config.AuthzConfiguration;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitAccessMode;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityAction;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityChange;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityOutcome;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityReason;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitActivityFilter;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitActivityQueryService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitActivityView;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitAuthorizationNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCredentialFilter;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCredentialGroupService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCredentialStatus;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCredentialView;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitGroupView;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitPage;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitProfileService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitProfileSummary;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitProfileValidationException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitRevocationResult;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP contract of the profile API: snake_case envelopes, no-store answers,
 * pagination, filters and the required problem codes, without any secret.
 */
@WebMvcTest(controllers = {TeacherGitProfileController.class, TeacherGitCredentialGroupController.class,
        TeacherGitActivityController.class})
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({SecurityConfig.class, GatewayIdentityFilter.class, AuthzConfiguration.class})
class TeacherGitProfileControllerTest {

    private static final String PRIVATE = "/api/practical-challenge";

    private static final String AUTHORIZATIONS = PRIVATE + "/git-local/authorizations";

    private static final String GROUPS = PRIVATE + "/git-local/credential-groups";

    private static final String ACTIVITY = PRIVATE + "/git-local/activity";

    private static final String CALLER = "10000000-0000-4000-8000-000000000001";

    private static final Instant NOW = Instant.parse("2026-11-01T15:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private TeacherGitProfileService profileService;

    @MockitoBean
    private TeacherGitCredentialGroupService groupService;

    @MockitoBean
    private TeacherGitActivityQueryService activityService;

    @org.springframework.boot.test.context.TestConfiguration
    @org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    @Test
    void listReturnsThePaginatedSnakeCaseEnvelopeAndPassesEveryFilter() throws Exception {
        TeacherGitCredentialView view = credential(UUID.randomUUID());
        when(profileService.list(eq(CALLER), any())).thenReturn(new TeacherGitPage<>(List.of(view), 9, 1, 8));

        String body = mockMvc.perform(get(AUTHORIZATIONS)
                        .headers(professor())
                        .queryParam("q", "Notebook")
                        .queryParam("status", "ACTIVE")
                        .queryParam("access_mode", "READ_ONLY")
                        .queryParam("sort", "expires_at_asc")
                        .queryParam("page", "1")
                        .queryParam("page_size", "8"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.pagination.page").value(1))
                .andExpect(jsonPath("$.pagination.page_size").value(8))
                .andExpect(jsonPath("$.pagination.total_items").value(9))
                .andExpect(jsonPath("$.pagination.total_pages").value(2))
                .andExpect(jsonPath("$.data[0].authorization_id").value(view.authorizationId().toString()))
                .andExpect(jsonPath("$.data[0].token_prefix").value("abcdef"))
                .andExpect(jsonPath("$.data[0].group.group_id").value(view.groupId().toString()))
                .andExpect(jsonPath("$.data[0].access_mode").value("READ_ONLY"))
                .andExpect(jsonPath("$.data[0].status").value("ACTIVE"))
                .andReturn().getResponse().getContentAsString();

        ArgumentCaptor<TeacherGitCredentialFilter> filter = ArgumentCaptor.forClass(TeacherGitCredentialFilter.class);
        verify(profileService).list(eq(CALLER), filter.capture());
        assertThat(filter.getValue().q()).isEqualTo("Notebook");
        assertThat(filter.getValue().status()).isEqualTo("ACTIVE");
        assertThat(filter.getValue().accessMode()).isEqualTo("READ_ONLY");
        assertThat(filter.getValue().sort()).isEqualTo("expires_at_asc");
        assertThat(body).doesNotContain("bearer", "token_hash", "repository_url", "command");
        JsonNode data = JsonMapper.builder().build().readTree(body).get("data").get(0);
        assertThat(data.propertyNames()).containsExactlyInAnyOrder("authorization_id", "device_label",
                "token_prefix", "challenge_id", "challenge_title", "challenge_accessible", "group",
                "access_mode", "status", "created_at", "last_used_at", "expires_at", "revoked_at",
                "history_complete");
    }

    @Test
    void unknownQueryMemberAndMutuallyExclusiveGroupFiltersAreRejected() throws Exception {
        mockMvc.perform(get(AUTHORIZATIONS).headers(professor()).queryParam("unknown_member", "1"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mockMvc.perform(get(AUTHORIZATIONS).headers(professor())
                        .queryParam("group_id", UUID.randomUUID().toString())
                        .queryParam("ungrouped", "true"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(profileService);
    }

    @Test
    void hiddenGroupActionsAreRejectedLikeUnknownActions() throws Exception {
        for (String action : List.of("GROUP_RENAMED", "GROUP_DELETED", "NOPE")) {
            mockMvc.perform(get(ACTIVITY).headers(professor()).queryParam("action", action))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }
        verifyNoInteractions(activityService);
    }

    @Test
    void summaryReturnsTheExactUnfilteredCounts() throws Exception {
        when(profileService.summary(CALLER)).thenReturn(new TeacherGitProfileSummary(3, 2, 1, 0, 1, 4));

        mockMvc.perform(get(AUTHORIZATIONS + "/summary").headers(professor()))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.total_count").value(3))
                .andExpect(jsonPath("$.data.active_count").value(2))
                .andExpect(jsonPath("$.data.expired_count").value(1))
                .andExpect(jsonPath("$.data.revoked_count").value(0))
                .andExpect(jsonPath("$.data.group_count").value(1))
                .andExpect(jsonPath("$.data.pending_bootstrap_count").value(4));
    }

    @Test
    void aForeignOrAbsentCredentialIsTheSameGenericNotFound() throws Exception {
        UUID id = UUID.randomUUID();
        when(profileService.get(eq(CALLER), eq(id))).thenThrow(new TeacherGitAuthorizationNotFoundException());

        String body = mockMvc.perform(get(AUTHORIZATIONS + "/" + id).headers(professor()))
                .andExpect(status().isNotFound())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("other-owner", "bearer");
    }

    @Test
    void metadataPatchPassesThePresenceOfAnExplicitNullGroup() throws Exception {
        UUID id = UUID.randomUUID();
        when(profileService.updateMetadata(eq(CALLER), eq(id), any(), anyBoolean(), any(), anyBoolean(),
                any())).thenReturn(credential(id));

        mockMvc.perform(patch(AUTHORIZATIONS + "/" + id).headers(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"device_label\":\"PC\",\"group_id\":null}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.authorization_id").value(id.toString()));

        verify(profileService).updateMetadata(eq(CALLER), eq(id), eq("PC"), eq(true), isNull(), eq(true), any());
    }

    @Test
    void accessReductionDelegatesTheRequestedMode() throws Exception {
        UUID id = UUID.randomUUID();
        when(profileService.reduceAccess(eq(CALLER), eq(id), eq("READ_ONLY"))).thenReturn(credential(id));

        mockMvc.perform(patch(AUTHORIZATIONS + "/" + id + "/access-mode").headers(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"access_mode\":\"READ_ONLY\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.access_mode").value("READ_ONLY"));
    }

    @Test
    void deletingOneCredentialAnswersNoContentAndIsNotStored() throws Exception {
        UUID id = UUID.randomUUID();
        mockMvc.perform(delete(AUTHORIZATIONS + "/" + id).headers(professor()))
                .andExpect(status().isNoContent())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
        verify(profileService).revoke(CALLER, id);
    }

    @Test
    void aMalformedIdIsA400ProblemAndIsNotStored() throws Exception {
        mockMvc.perform(get(AUTHORIZATIONS + "/not-a-uuid").headers(professor()))
                .andExpect(status().isBadRequest())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
    }

    @Test
    void allCannotCarryAGroupAndSelectedCannotCarryAnExplicitNullGroup() throws Exception {
        mockMvc.perform(post(AUTHORIZATIONS + "/revocations").headers(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\":\"ALL\",\"group_id\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(AUTHORIZATIONS + "/revocations").headers(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\":\"SELECTED\",\"authorization_ids\":[\"" + UUID.randomUUID()
                                + "\"],\"group_id\":null}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(AUTHORIZATIONS + "/revocations").headers(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\":\"GROUP\",\"group_id\":\"" + UUID.randomUUID()
                                + "\",\"authorization_ids\":null}"))
                .andExpect(status().isBadRequest());
        verify(profileService, never()).revokeBulk(any(), any(), any(), any());
    }

    @Test
    void aSelectorOfAnotherVariantIsRejectedBeforeAnyEffect() throws Exception {
        mockMvc.perform(post(AUTHORIZATIONS + "/revocations").headers(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\":\"ALL\",\"authorization_ids\":[\"" + UUID.randomUUID() + "\"]}"))
                .andExpect(status().isBadRequest());
        verify(profileService, never()).revokeBulk(any(), any(), any(), any());
    }

    @Test
    void aNullElementOfTheSelectedScopeIsAValidationErrorAndIsNotDelegated() throws Exception {
        mockMvc.perform(post(AUTHORIZATIONS + "/revocations").headers(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\":\"SELECTED\",\"authorization_ids\":[null]}"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("authorization_ids"));

        mockMvc.perform(post(AUTHORIZATIONS + "/revocations").headers(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\":\"SELECTED\",\"authorization_ids\":[\"" + UUID.randomUUID()
                                + "\",null]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("authorization_ids"));

        verify(profileService, never()).revokeBulk(any(), any(), any(), any());
    }

    @Test
    void aBulkSelectionReturnsTheActualCounts() throws Exception {
        UUID id = UUID.randomUUID();
        when(profileService.revokeBulk(eq(CALLER), eq("SELECTED"), eq(List.of(id)), eq(null)))
                .thenReturn(new TeacherGitRevocationResult(1, 0));

        mockMvc.perform(post(AUTHORIZATIONS + "/revocations").headers(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\":\"SELECTED\",\"authorization_ids\":[\"" + id + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.revoked_count").value(1))
                .andExpect(jsonPath("$.data.cancelled_bootstrap_count").value(0));
    }

    @Test
    void groupsExposeTheirCountsAndTheCreatedGroupIs201() throws Exception {
        UUID id = UUID.randomUUID();
        TeacherGitGroupView view = new TeacherGitGroupView(id, "Notebook", NOW, NOW, 3, 2, 1, 0, 0);
        when(groupService.create(CALLER, "Notebook")).thenReturn(view);
        when(groupService.list(eq(CALLER), any(), eq(0), eq(8)))
                .thenReturn(new TeacherGitPage<>(List.of(view), 1, 0, 8));

        mockMvc.perform(post(GROUPS).headers(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Notebook\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.group_id").value(id.toString()))
                .andExpect(jsonPath("$.data.pending_bootstrap_count").value(0));

        mockMvc.perform(get(GROUPS).headers(professor()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].credential_count").value(3))
                .andExpect(jsonPath("$.data[0].active_count").value(2))
                .andExpect(jsonPath("$.data[0].expired_count").value(1))
                .andExpect(jsonPath("$.data[0].revoked_count").value(0));
    }

    @Test
    void deletingAGroupReturnsTheActualRevocationCounts() throws Exception {
        UUID id = UUID.randomUUID();
        when(groupService.delete(CALLER, id)).thenReturn(new TeacherGitRevocationResult(2, 1));

        mockMvc.perform(delete(GROUPS + "/" + id).headers(professor()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.revoked_count").value(2))
                .andExpect(jsonPath("$.data.cancelled_bootstrap_count").value(1));
    }

    @Test
    void historyIsPaginatedAndFilteredWithTheContractMembers() throws Exception {
        UUID authorization = UUID.randomUUID();
        UUID group = UUID.randomUUID();
        when(activityService.list(eq(CALLER), any())).thenReturn(new TeacherGitPage<>(List.of(
                new TeacherGitActivityView(UUID.randomUUID(), NOW, authorization, "Laptop", "challenge-1", group,
                        "Notebook", TeacherGitActivityAction.GIT_WRITE, TeacherGitActivityOutcome.REJECTED,
                        TeacherGitActivityReason.READ_ONLY,
                        List.of(new TeacherGitActivityChange("device_label", "A", "B")))), 1, 0, 8));

        mockMvc.perform(get(ACTIVITY).headers(professor())
                        .queryParam("authorization_id", authorization.toString())
                        .queryParam("group_id", group.toString())
                        .queryParam("action", "GIT_WRITE")
                        .queryParam("outcome", "REJECTED")
                        .queryParam("from", "2026-11-01T00:00:00Z")
                        .queryParam("to", "2026-11-02T00:00:00Z"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].action").value("GIT_WRITE"))
                .andExpect(jsonPath("$.data[0].outcome").value("REJECTED"))
                .andExpect(jsonPath("$.data[0].reason_code").value("READ_ONLY"))
                .andExpect(jsonPath("$.data[0].changes[0].field").value("device_label"));

        ArgumentCaptor<TeacherGitActivityFilter> filter = ArgumentCaptor.forClass(TeacherGitActivityFilter.class);
        verify(activityService).list(eq(CALLER), filter.capture());
        assertThat(filter.getValue().authorizationId()).isEqualTo(authorization);
        assertThat(filter.getValue().groupId()).isEqualTo(group);
        assertThat(filter.getValue().fromTime()).isEqualTo(Instant.parse("2026-11-01T00:00:00Z"));
        assertThat(filter.getValue().toTime()).isEqualTo(Instant.parse("2026-11-02T00:00:00Z"));
    }

    @Test
    void aValidationFailureOfTheServiceIsAProblemWithItsSnakeCaseField() throws Exception {
        UUID id = UUID.randomUUID();
        when(profileService.updateMetadata(eq(CALLER), eq(id), any(), anyBoolean(), any(), anyBoolean(),
                any())).thenThrow(new TeacherGitProfileValidationException("expiration", "this member cannot be changed"));

        mockMvc.perform(patch(AUTHORIZATIONS + "/" + id).headers(professor())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"device_label\":\"PC\",\"expiration\":{\"mode\":\"NEVER\"}}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("expiration"));
    }

    @Test
    void aStudentCannotReachTheProfileApi() throws Exception {
        mockMvc.perform(get(AUTHORIZATIONS).headers(user("10000000-0000-4000-8000-000000000002", "STUDENT")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(profileService);
    }

    private static TeacherGitCredentialView credential(UUID authorizationId) {
        return new TeacherGitCredentialView(authorizationId, "Notebook personal", "abcdef", "challenge-1",
                "Practical example", true, UUID.randomUUID(), "Notebook", false, TeacherGitAccessMode.READ_ONLY,
                TeacherGitCredentialStatus.ACTIVE, NOW.minusSeconds(60), null, NOW.plusSeconds(3600), null, true);
    }

    private static HttpHeaders professor() {
        return user(CALLER, "PROFESSOR");
    }

    private static HttpHeaders user(String id, String role) {
        HttpHeaders headers = new HttpHeaders();
        headers.add(IdentityHeaders.PRINCIPAL_TYPE, "user");
        headers.add(IdentityHeaders.USER_ID, id);
        headers.add(IdentityHeaders.USER_ROLES, role);
        headers.add(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
        return headers;
    }
}
