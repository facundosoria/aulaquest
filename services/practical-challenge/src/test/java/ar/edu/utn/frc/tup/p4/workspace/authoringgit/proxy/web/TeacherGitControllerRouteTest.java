package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.web;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitAccessMode;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitChallengeAccess;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitPrincipal;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityAction;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityOutcome;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityReason;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityRecorder;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitProxyService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitResult;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.bind.annotation.RequestMapping;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Exact controller mapping and the authenticated context hand-off. */
class TeacherGitControllerRouteTest {

    private static final String PRIVATE = "/api/practical-challenge";
    private static final String CHALLENGE = "8f1d0c2e-8d0d-4a38-9c2b-71b52c5f0b4a";

    private final TeacherGitActivityRecorder recorder = mock(TeacherGitActivityRecorder.class);
    private final TeacherGitRequestContext context = context();

    @Test
    void mapsTheCanonicalTeacherGitRoute() throws Exception {
        RequestMapping mapping = TeacherGitController.class
                .getMethod("proxy", jakarta.servlet.http.HttpServletRequest.class,
                        jakarta.servlet.http.HttpServletResponse.class)
                .getAnnotation(RequestMapping.class);

        assertThat(mapping.value()).containsExactly(
                "${app.api.private-path}/challenges/{challengeId}/git-local/repository.git/**");
        assertThat(mapping.method()).containsExactlyInAnyOrder(
                org.springframework.web.bind.annotation.RequestMethod.GET,
                org.springframework.web.bind.annotation.RequestMethod.POST);
    }

    @Test
    void forwardsTheAuthenticatedContextAndRecordsTheVerifiedOutcome() throws Exception {
        TeacherGitProxyService service = mock(TeacherGitProxyService.class);
        when(service.forward(any())).thenReturn(new TeacherGitResult(200,
                "application/x-git-receive-pack-result",
                new ByteArrayInputStream("ok".getBytes(StandardCharsets.UTF_8)),
                TeacherGitActivityOutcome.SUCCEEDED, null));
        TeacherGitController controller = new TeacherGitController(service, recorder);
        MockHttpServletRequest request = request();
        MockHttpServletResponse response = new MockHttpServletResponse();

        controller.proxy(request, response);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).isEqualTo("ok");
        verify(service).forward(org.mockito.ArgumentMatchers.argThat(command ->
                command.challengeId().equals(CHALLENGE)
                        && command.service() == TeacherGitService.RECEIVE_PACK));
        verify(recorder).recordGitOperation(context.principal().authorizationId(),
                TeacherGitActivityAction.GIT_WRITE, TeacherGitActivityOutcome.SUCCEEDED, null);
    }

    @Test
    void recordsAnHttp200RejectionAsRejectedNotSuccess() throws Exception {
        TeacherGitProxyService service = mock(TeacherGitProxyService.class);
        when(service.forward(any())).thenReturn(new TeacherGitResult(200,
                "application/x-git-receive-pack-result",
                new ByteArrayInputStream("ng refs/heads/main".getBytes(StandardCharsets.UTF_8)),
                TeacherGitActivityOutcome.REJECTED, TeacherGitActivityReason.CAS_CONFLICT));
        TeacherGitController controller = new TeacherGitController(service, recorder);

        controller.proxy(request(), new MockHttpServletResponse());

        verify(recorder).recordGitOperation(context.principal().authorizationId(),
                TeacherGitActivityAction.GIT_WRITE, TeacherGitActivityOutcome.REJECTED,
                TeacherGitActivityReason.CAS_CONFLICT);
    }

    @Test
    void recordsAnInterruptedReadOnlyAfterAFailedStream() throws Exception {
        TeacherGitProxyService service = mock(TeacherGitProxyService.class);
        when(service.forward(any())).thenReturn(new TeacherGitResult(200,
                "application/x-git-upload-pack-result",
                new ByteArrayInputStream("pack".getBytes(StandardCharsets.UTF_8)),
                TeacherGitActivityOutcome.SUCCEEDED, null));
        TeacherGitController controller = new TeacherGitController(service, recorder);
        MockHttpServletRequest request = request();
        request.setMethod("POST");
        request.setRequestURI(PRIVATE + "/challenges/" + CHALLENGE
                + "/git-local/repository.git/git-upload-pack");
        request.setAttribute(TeacherGitRequestContext.ATTRIBUTE, new TeacherGitRequestContext(
                context.principal(), context.challengeAccess(), CHALLENGE, TeacherGitService.UPLOAD_PACK));
        MockHttpServletResponse response = new MockHttpServletResponse() {
            @Override
            public jakarta.servlet.ServletOutputStream getOutputStream() {
                return new jakarta.servlet.ServletOutputStream() {
                    @Override
                    public void write(int value) throws IOException {
                        throw new IOException("The client went away");
                    }

                    @Override
                    public void write(byte[] buffer, int offset, int length) throws IOException {
                        throw new IOException("The client went away");
                    }

                    @Override
                    public boolean isReady() {
                        return true;
                    }

                    @Override
                    public void setWriteListener(jakarta.servlet.WriteListener listener) {
                        throw new UnsupportedOperationException("Asynchronous writes are not used");
                    }
                };
            }
        };

        assertThatThrownBy(() -> controller.proxy(request, response)).isInstanceOf(IOException.class);

        verify(recorder).recordGitOperation(context.principal().authorizationId(),
                TeacherGitActivityAction.GIT_READ, TeacherGitActivityOutcome.FAILED,
                TeacherGitActivityReason.INTERRUPTED);
    }

    @Test
    void auditFailureNeverChangesTheGitAnswer() throws Exception {
        TeacherGitProxyService service = mock(TeacherGitProxyService.class);
        when(service.forward(any())).thenReturn(new TeacherGitResult(200,
                "application/x-git-receive-pack-result",
                new ByteArrayInputStream("ok".getBytes(StandardCharsets.UTF_8)),
                TeacherGitActivityOutcome.SUCCEEDED, null));
        doThrow(new IllegalStateException("audit store down")).when(recorder)
                .recordGitOperation(any(), any(), any(), any());
        TeacherGitController controller = new TeacherGitController(service, recorder);
        MockHttpServletResponse response = new MockHttpServletResponse();

        controller.proxy(request(), response);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).isEqualTo("ok");
    }

    @Test
    void refusesWithoutAnAuthenticatedContext() throws Exception {
        TeacherGitProxyService service = mock(TeacherGitProxyService.class);
        TeacherGitController controller = new TeacherGitController(service, recorder);
        MockHttpServletResponse response = new MockHttpServletResponse();

        controller.proxy(new MockHttpServletRequest("GET",
                PRIVATE + "/challenges/" + CHALLENGE + "/git-local/repository.git/info/refs"), response);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getHeader("WWW-Authenticate")).contains("Basic realm=");
    }

    private MockHttpServletRequest request() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST",
                PRIVATE + "/challenges/" + CHALLENGE + "/git-local/repository.git/git-receive-pack");
        request.addHeader("Content-Type", "application/x-git-receive-pack-request");
        request.setAttribute(TeacherGitRequestContext.ATTRIBUTE, context);
        return request;
    }

    private static TeacherGitRequestContext context() {
        TeacherGitPrincipal principal = new TeacherGitPrincipal(UUID.randomUUID(), "professor-1", CHALLENGE,
                "laptop", "https://github.com/org/repository",
                java.time.Instant.now().plusSeconds(60), TeacherGitAccessMode.READ_WRITE);
        TeacherGitChallengeAccess access = new TeacherGitChallengeAccess(CHALLENGE, "professor-1",
                "https://github.com/org/repository", "repository");
        return new TeacherGitRequestContext(principal, access, CHALLENGE, TeacherGitService.RECEIVE_PACK);
    }
}
