package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.web;

/**
 * Raw-path match result of a teacher Git request.
 *
 * @param challengeId challenge named by the path
 * @param service matched Smart HTTP endpoint
 */
public record TeacherGitSmartRequest(String challengeId, TeacherGitService service) {
}
