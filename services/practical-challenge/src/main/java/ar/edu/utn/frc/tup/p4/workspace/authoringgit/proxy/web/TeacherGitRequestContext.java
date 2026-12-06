package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.web;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitChallengeAccess;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitPrincipal;

/**
 * Authenticated teacher Git request, left by the authentication filter for the
 * controller. The controller never re-reads the path or the Authorization
 * header.
 *
 * @param principal authenticated device credential
 * @param challengeAccess current challenge owner and canonical repository
 * @param challengeId challenge named by the matched path
 * @param service matched Smart HTTP endpoint
 */
@SuppressWarnings("PMD.CommentSize")
public record TeacherGitRequestContext(TeacherGitPrincipal principal, TeacherGitChallengeAccess challengeAccess,
        String challengeId, TeacherGitService service) {

    /** Name of the request attribute that carries the context. */
    public static final String ATTRIBUTE = "teacherGitRequestContext";
}
