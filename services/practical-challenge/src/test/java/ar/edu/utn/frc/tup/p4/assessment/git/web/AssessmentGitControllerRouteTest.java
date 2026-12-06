package ar.edu.utn.frc.tup.p4.assessment.git.web;

import ar.edu.utn.frc.tup.p4.assessment.git.application.GitForwardResult;
import ar.edu.utn.frc.tup.p4.assessment.git.application.GitProxyService;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitService;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitSmartRequest;
import ar.edu.utn.frc.tup.p4.assessment.session.application.ContractVersionPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.support.SessionPropertiesFixture;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.bind.annotation.RequestMapping;

import java.io.ByteArrayInputStream;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Confirms the controller is mapped at the configured private Git proxy route. */
class AssessmentGitControllerRouteTest {

    private static final String PRIVATE_PATH = "/api/practical-challenge";

    @Test
    void mapsSmartHttpMethodsUnderTheConfiguredPrivatePath() throws Exception {
        RequestMapping mapping = AssessmentGitController.class
                .getMethod("proxy", jakarta.servlet.http.HttpServletRequest.class,
                        jakarta.servlet.http.HttpServletResponse.class)
                .getAnnotation(RequestMapping.class);

        assertThat(mapping.value()).containsExactly("${app.api.private-path}/assessment/git/**");
        assertThat(mapping.method()).containsExactlyInAnyOrder(
                org.springframework.web.bind.annotation.RequestMethod.GET,
                org.springframework.web.bind.annotation.RequestMethod.POST);
    }

    @Test
    void mapsARequestAtThePrivateGitRepositoryRouteAndForwardsItsSessionContext() throws Exception {
        UUID sessionId = UUID.randomUUID();
        GitProxyService service = mock(GitProxyService.class);
        AssessmentProperties properties = new AssessmentProperties(java.time.Duration.ofMinutes(5),
                "tpi-assessment", "env:test", 10, java.time.Duration.ofHours(1),
                new AssessmentProperties.Mock(false, java.util.Set.of(), java.time.Duration.ofHours(2)),
                SessionPropertiesFixture.defaults());
        AssessmentGitController controller = new AssessmentGitController(service,
                new ContractVersionPolicy(properties));
        GitSessionContext context = new GitSessionContext(sessionId, "attempt-1", "student-1",
                new GitSmartRequest(sessionId, GitService.UPLOAD_PACK), null);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", PRIVATE_PATH
                + "/assessment/git/" + sessionId + "/repo.git/info/refs");
        request.setAttribute(GitSessionContext.ATTRIBUTE, context);
        request.addHeader("X-Assessment-Contract", "1.0");
        when(service.forward(any())).thenReturn(new GitForwardResult(200, null,
                new ByteArrayInputStream(new byte[0])));

        controller.proxy(request, new MockHttpServletResponse());

        verify(service).forward(org.mockito.ArgumentMatchers.argThat(command ->
                command.sessionId().equals(sessionId)
                        && command.attemptId().equals("attempt-1")
                        && command.request().sessionId().equals(sessionId)));
    }
}
