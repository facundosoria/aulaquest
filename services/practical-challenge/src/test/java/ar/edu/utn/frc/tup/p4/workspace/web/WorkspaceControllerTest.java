package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.ChallengeContentStatus;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitSummary;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceGitStatus;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.ChallengeContentStatusResponse;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.GitStatusResponse;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.TemplateSyncRequest;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.WorkspaceFilePayload;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.WorkspaceFileResponse;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.WorkspaceSyncRequest;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.WorkspaceSyncResponse;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.WorkspaceVersionResponse;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WorkspaceControllerTest {

    private WorkspaceService service;
    private ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningService provisioning;
    private WorkspaceController controller;
    private TemplateAuthoringController templateController;

    @BeforeEach
    void setUp() {
        service = mock(WorkspaceService.class);
        provisioning = mock(ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningService.class);
        controller = new WorkspaceController(service);
        templateController = new TemplateAuthoringController(service, provisioning);
    }

    @Test
    void contentExistsTellsTheMotorWhetherTheChallengeOwnsAnActiveGradingPlan() {
        var plans = mock(ar.edu.utn.frc.tup.p4.services.GradingPlanActivation.class);
        templateController.setPlans(plans);
        when(service.contentExists("ch-1")).thenReturn(true);
        when(plans.activePlan("ch-1")).thenReturn(java.util.Optional.of(java.util.UUID.randomUUID()));
        when(plans.activePlan("ch-2")).thenReturn(java.util.Optional.empty());
        when(service.contentExists("ch-2")).thenReturn(true);

        assertThat(templateController.contentExists("ch-1").gradingPlanActive()).isTrue();
        assertThat(templateController.contentExists("ch-2").gradingPlanActive()).isFalse();
    }

    @Test
    void contentExistsLeavesTheGradingPlanUnknownWhenThePlanReaderIsNotWired() {
        when(service.contentExists("ch-1")).thenReturn(true);

        assertThat(templateController.contentExists("ch-1").gradingPlanActive()).isNull();
    }

    @Test
    void syncMapsTheCommitResultToTheResponse() {
        Instant now = Instant.now();
        when(service.sync(eq("attempt-1"), eq("student-1"), any()))
                .thenReturn(new CommitResult("sha-1", "attempt-1", now));

        WorkspaceSyncResponse response = controller.sync("attempt-1", request(), "student-1");

        assertThat(response.commitSha()).isEqualTo("sha-1");
        assertThat(response.branch()).isEqualTo("attempt-1");
        assertThat(response.timestamp()).isEqualTo(now);
    }

    @Test
    void filesMapsTheDomainFiles() {
        when(service.getFiles("attempt-1", "student-1", "main"))
                .thenReturn(List.of(new WorkspaceFile("template/Main.java", "class Main {}")));

        List<WorkspaceFileResponse> files = controller.files("attempt-1", "main", "student-1");

        assertThat(files).hasSize(1);
        assertThat(files.get(0).path()).isEqualTo("template/Main.java");
        assertThat(files.get(0).content()).isEqualTo("class Main {}");
    }

    @Test
    void versionsMapsTheCommitSummariesToTheResponse() {
        Instant now = Instant.now();
        when(service.getVersions("attempt-1", "student-1", null))
                .thenReturn(List.of(new CommitSummary("sha-1", "Save attempt 1", "student-1", now)));

        List<WorkspaceVersionResponse> versions = controller.versions("attempt-1", null, "student-1");

        assertThat(versions).hasSize(1);
        assertThat(versions.get(0).commitSha()).isEqualTo("sha-1");
        assertThat(versions.get(0).message()).isEqualTo("Save attempt 1");
        assertThat(versions.get(0).author()).isEqualTo("student-1");
        assertThat(versions.get(0).committedAt()).isEqualTo(now);
    }

    @Test
    void versionsPassesAnAbsentLimitAsNullToTheService() {
        when(service.getVersions("attempt-1", "student-1", null)).thenReturn(List.of());

        controller.versions("attempt-1", null, "student-1");

        verify(service).getVersions("attempt-1", "student-1", null);
    }

    @Test
    void versionsPassesTheLimitThrough() {
        when(service.getVersions("attempt-1", "student-1", 7)).thenReturn(List.of());

        controller.versions("attempt-1", 7, "student-1");

        verify(service).getVersions("attempt-1", "student-1", 7);
    }

    @Test
    void gitStatusMapsTheDomainStatusToTheResponse() {
        Instant now = Instant.now();
        when(service.gitStatus("course-1", "professor-1"))
                .thenReturn(new WorkspaceGitStatus(true, "org", 7L, now, "authorized"));

        GitStatusResponse response = controller.gitStatus("course-1", "professor-1");

        assertThat(response.authorized()).isTrue();
        assertThat(response.organization()).isEqualTo("org");
        assertThat(response.installationId()).isEqualTo(7L);
        assertThat(response.checkedAt()).isEqualTo(now);
        assertThat(response.detail()).isEqualTo("authorized");
    }

    @Test
    void templateFilesMapsTheDomainFiles() {
        List<WorkspaceFile> files = List.of(new WorkspaceFile("template/Main.java", "class Main {}"));
        when(provisioning.professorTemplateFiles("challenge-1", "professor-1", null))
                .thenReturn(new ar.edu.utn.frc.tup.p4.workspace.provisioning.TemplateFilesRead(files, null));

        List<WorkspaceFileResponse> response = templateController.files("challenge-1", null, "professor-1",
                authenticated("professor-1", "ROLE_PROFESSOR")).getBody();

        assertThat(response).extracting(WorkspaceFileResponse::path).containsExactly("template/Main.java");
    }

    @Test
    void templateFilesServedFromTheSnapshotCarryTheSourceHeaders() {
        List<WorkspaceFile> files = List.of(new WorkspaceFile("README.md", "# snapshot"));
        when(provisioning.professorTemplateFiles("challenge-1", "professor-1", "main"))
                .thenReturn(new ar.edu.utn.frc.tup.p4.workspace.provisioning.TemplateFilesRead(files, "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"));

        org.springframework.http.ResponseEntity<List<WorkspaceFileResponse>> response = templateController.files(
                "challenge-1", "main", "professor-1", authenticated("professor-1", "ROLE_PROFESSOR"));

        assertThat(response.getHeaders().getFirst("X-Template-Source")).isEqualTo("SNAPSHOT");
        assertThat(response.getHeaders().getFirst("X-Template-Snapshot-Id")).isEqualTo("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
        assertThat(response.getBody()).extracting(WorkspaceFileResponse::path).containsExactly("README.md");
    }

    @Test
    void studentTemplateFilesUseThePublicOnlyServiceRead() {
        when(service.getStudentTemplateFiles("challenge-1", "student-1", null))
                .thenReturn(List.of(new WorkspaceFile("README.md", "# public")));

        List<WorkspaceFileResponse> files = templateController.files("challenge-1", "private-tests", "student-1",
                authenticated("student-1", "ROLE_STUDENT")).getBody();

        assertThat(files).extracting(WorkspaceFileResponse::path).containsExactly("README.md");
        verify(service).getStudentTemplateFiles("challenge-1", "student-1", null);
        verify(service, never()).getTemplateFiles("challenge-1", "student-1", null);
        verify(service, never()).getTemplateFiles("challenge-1", "student-1", "private-tests");
    }

    @Test
    void templateSyncMapsTheCommitResultAndPassesTheBodyMessage() {
        Instant now = Instant.now();
        when(service.syncTemplate(eq("challenge-1"), eq("professor-1"), any(), any(), eq("Fix"),
                eq(null), eq(java.util.Map.of())))
                .thenReturn(new CommitResult("sha-3", "main", now));

        WorkspaceSyncResponse response = templateController.sync("challenge-1", templateRequest(), "professor-1");

        assertThat(response.commitSha()).isEqualTo("sha-3");
        assertThat(response.branch()).isEqualTo("main");
        verify(service).syncTemplate(eq("challenge-1"), eq("professor-1"), any(), any(), eq("Fix"),
                eq(null), eq(java.util.Map.of()));
    }

    @Test
    void contentStatusMapsTheDomainStatusToTheResponse() {
        when(service.contentStatus("challenge-1", "professor-1", false))
                .thenReturn(new ChallengeContentStatus(false, List.of("template/starter/")));

        ChallengeContentStatusResponse response = templateController.contentStatus("challenge-1",
                authenticated("professor-1", "ROLE_PROFESSOR"));

        assertThat(response.complete()).isFalse();
        assertThat(response.missing()).containsExactly("template/starter/");
    }

    @Test
    void contentStatusTreatsTheChallengeServiceAsAServiceCaller() {
        when(service.contentStatus("challenge-1", "challenges-service", true))
                .thenReturn(new ChallengeContentStatus(true, List.of()));

        ChallengeContentStatusResponse response = templateController.contentStatus("challenge-1",
                authenticated("challenges-service", "ROLE_MS"));

        assertThat(response.complete()).isTrue();
        assertThat(response.missing()).isEmpty();
    }

    private static Authentication authenticated(String name, String authority) {
        return UsernamePasswordAuthenticationToken.authenticated(name, null,
                List.of(new SimpleGrantedAuthority(authority)));
    }

    private WorkspaceSyncRequest request() {
        return new WorkspaceSyncRequest(List.of(new WorkspaceFilePayload("template/Main.java", "class Main {}")));
    }

    private TemplateSyncRequest templateRequest() {
        return new TemplateSyncRequest(
                List.of(new WorkspaceFilePayload("template/Main.java", "class Main {}")), List.of(), List.of(), null,
                "Fix");
    }
}
