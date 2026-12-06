package ar.edu.utn.frc.tup.p4.assessment.git.web;

import ar.edu.utn.frc.tup.p4.assessment.git.application.GitForwardCommand;
import ar.edu.utn.frc.tup.p4.assessment.git.application.GitForwardResult;
import ar.edu.utn.frc.tup.p4.assessment.git.application.GitProxyService;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyException;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyFailure;
import ar.edu.utn.frc.tup.p4.assessment.session.application.ContractVersionPolicy;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.InputStream;

/**
 * The local Git Smart HTTP proxy (GIT-001). It only serves requests the
 * authentication filter already accepted, and it streams the answer back with a
 * fixed buffer, so the proxy never holds a pack whole.
 */
@RestController
@SuppressWarnings("PMD.CommentSize")
public class AssessmentGitController {

    /** Header that declares a push trigger, client-declared and copied to the event. */
    private static final String PUSH_TRIGGER_HEADER = "X-Assessment-Push-Trigger";

    /** The streaming relay. */
    private final GitProxyService service;
    /** Validates the public assessment contract version. */
    private final ContractVersionPolicy contractVersions;

    /**
     * Creates the controller.
     * @param proxyService the streaming relay
     * @param versions validates the public contract version
     */
    public AssessmentGitController(GitProxyService proxyService, ContractVersionPolicy versions) {
        this.service = proxyService;
        this.contractVersions = versions;
    }

    /**
     * Relays one Smart HTTP request to the upstream repository of the session.
     * @param request the client request
     * @param response the client response
     * @throws IOException when relaying fails
     */
    @RequestMapping(value = "${app.api.private-path}/assessment/git/**",
            method = {RequestMethod.GET, RequestMethod.POST})
    public void proxy(HttpServletRequest request, HttpServletResponse response) throws IOException {
        GitSessionContext context = (GitSessionContext) request.getAttribute(GitSessionContext.ATTRIBUTE);
        if (context == null) {
            throw new GitProxyException(GitProxyFailure.AUTHENTICATION_REQUIRED,
                    "The Git request was not authenticated");
        }
        contractVersions.require(request.getHeader("X-Assessment-Contract"));
        GitForwardResult result = service.forward(command(request, context));
        response.setStatus(result.status());
        response.setHeader("Cache-Control", "no-store");
        if (result.contentType() != null) {
            response.setContentType(result.contentType());
        }
        try (InputStream body = result.body()) {
            GitProxyService.relay(body, response.getOutputStream());
        }
    }

    private static GitForwardCommand command(HttpServletRequest request, GitSessionContext context) throws IOException {
        boolean hasBody = "POST".equalsIgnoreCase(request.getMethod());
        return new GitForwardCommand(context.sessionId(), context.attemptId(), context.request(),
                hasBody ? request.getInputStream() : null, request.getContentLengthLong(),
                request.getHeader("Content-Type"), request.getHeader("Accept"),
                request.getHeader("Git-Protocol"), request.getHeader(PUSH_TRIGGER_HEADER), context.deadlineUpload());
    }
}
