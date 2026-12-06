package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.web;

import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityAction;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityOutcome;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityReason;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityRecorder;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitCommand;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitProxyService;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeProvisioningException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Teacher Git Smart HTTP endpoint. The authentication filter has already
 * authenticated the request and left an immutable context attribute; this
 * controller only reads the body and relays the answer.
 */
@RestController
@SuppressWarnings("PMD.CommentSize")
public class TeacherGitController {

    /** Streaming relay. */
    private final TeacherGitProxyService service;

    /** A's operation history recorder. */
    private final TeacherGitActivityRecorder recorder;

    /**
     * Creates the controller.
     * @param proxyService the proxy service
     * @param activityRecorder A's operation history recorder
     */
    public TeacherGitController(TeacherGitProxyService proxyService, TeacherGitActivityRecorder activityRecorder) {
        this.service = proxyService;
        this.recorder = activityRecorder;
    }

    /**
     * Serves one Smart HTTP request.
     * @param request client request
     * @param response client response
     * @throws IOException when relaying fails
     */
    @RequestMapping(value = "${app.api.private-path}/challenges/{challengeId}/git-local/repository.git/**",
            method = {RequestMethod.GET, RequestMethod.POST})
    public void proxy(HttpServletRequest request, HttpServletResponse response) throws IOException {
        TeacherGitRequestContext context = (TeacherGitRequestContext) request.getAttribute(
                TeacherGitRequestContext.ATTRIBUTE);
        if (context == null) {
            writeText(response, TeacherGitHttpStatus.UNAUTHORIZED, "The teacher Git request was not authenticated", true);
            return;
        }
        try {
            TeacherGitResult result = service.forward(command(request, context));
            response.setStatus(result.status());
            response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
            if (result.contentType() != null) {
                response.setContentType(result.contentType());
            }
            try (InputStream body = result.body()) {
                TeacherGitProxyService.relay(body, response.getOutputStream());
            } catch (IOException | RuntimeException interrupted) {
                // The stream did not complete: a read is not successful until the whole answer reached the client.
                record(context, TeacherGitActivityOutcome.FAILED, TeacherGitActivityReason.INTERRUPTED);
                throw interrupted;
            }
            record(context, result.outcome(), result.reason());
        } catch (ChallengeProvisioningException provisioning) {
            record(context, TeacherGitActivityOutcome.FAILED, TeacherGitActivityReason.CHALLENGE_ACCESS_DENIED);
            writeText(response, provisioning.getStatus() == ProvisioningStatus.PROVISIONING
                    ? TeacherGitHttpStatus.UNAVAILABLE : TeacherGitHttpStatus.CONFLICT,
                    provisioning.getMessage(), false);
        }
    }

    private void record(TeacherGitRequestContext context, TeacherGitActivityOutcome outcome,
            TeacherGitActivityReason reason) {
        try {
            recorder.recordGitOperation(context.principal().authorizationId(), action(context.service()),
                    outcome, reason);
        } catch (RuntimeException ignored) {
            // Audit persistence must never turn an accepted Git request into a different answer.
        }
    }

    private static TeacherGitActivityAction action(TeacherGitService service) {
        return switch (service) {
            case INFO_REFS_UPLOAD, INFO_REFS_RECEIVE -> TeacherGitActivityAction.GIT_DISCOVERY;
            case UPLOAD_PACK -> TeacherGitActivityAction.GIT_READ;
            case RECEIVE_PACK -> TeacherGitActivityAction.GIT_WRITE;
        };
    }

    private static TeacherGitCommand command(HttpServletRequest request, TeacherGitRequestContext context) {
        boolean hasBody = "POST".equalsIgnoreCase(request.getMethod());
        try {
            return new TeacherGitCommand(context.challengeId(), context.challengeAccess().canonicalRepositoryUrl(),
                    context.service(), hasBody ? request.getInputStream() : null,
                    request.getContentLengthLong(), request.getContentType(), request.getHeader("Accept"),
                    request.getHeader("Git-Protocol"));
        } catch (IOException unavailable) {
            throw new IllegalStateException("The teacher Git request body is not available", unavailable);
        }
    }

    private static void writeText(HttpServletResponse response, int status, String message, boolean basicChallenge)
            throws IOException {
        response.setStatus(status);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        if (basicChallenge) {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Basic realm=\"practical-challenge-git\"");
        }
        response.setContentType(MediaType.TEXT_PLAIN_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(message == null ? "Teacher Git request refused" : message);
    }
}
