package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityOutcome;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityReason;

import java.io.InputStream;

/**
 * A streaming answer to the teacher Git client. The caller closes the body.
 *
 * <p>The HTTP status alone never proves what Git did: a push may be answered
 * with 200 and a rejected {@code report-status}. The semantic outcome travels
 * with the streaming answer so the controller can audit the real result.
 *
 * @param status HTTP status
 * @param contentType response media type
 * @param body streaming body
 * @param outcome semantic result of the operation
 * @param reason closed refusal reason, or {@code null} on success
 */
@SuppressWarnings("PMD.CommentSize")
public record TeacherGitResult(int status, String contentType, InputStream body,
        TeacherGitActivityOutcome outcome, TeacherGitActivityReason reason) {
}
