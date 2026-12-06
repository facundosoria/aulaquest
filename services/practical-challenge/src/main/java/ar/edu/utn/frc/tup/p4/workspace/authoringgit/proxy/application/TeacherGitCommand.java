package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.web.TeacherGitService;

import java.io.InputStream;

/**
 * One authenticated teacher Git request ready to be served.
 *
 * @param challengeId challenge resolved from the path
 * @param canonicalRepositoryUrl repository binding of the credential
 * @param service matched Smart HTTP endpoint
 * @param body client body, null when there is no body
 * @param bodyLength declared body length, negative when unknown
 * @param contentType client Content-Type, may be null
 * @param accept client Accept, may be null
 * @param gitProtocol client Git-Protocol, may be null
 */
@SuppressWarnings("PMD.CommentSize")
public record TeacherGitCommand(String challengeId, String canonicalRepositoryUrl, TeacherGitService service,
        InputStream body, long bodyLength, String contentType, String accept, String gitProtocol) {
}
