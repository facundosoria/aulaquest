package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application;

import java.io.InputStream;

/**
 * An upstream answer. The body belongs to the upstream connection and must be
 * closed by the caller.
 *
 * @param status HTTP status
 * @param contentType response media type, may be null
 * @param body streaming body
 */
public record TeacherGitUpstreamResponse(int status, String contentType, InputStream body) {
}
