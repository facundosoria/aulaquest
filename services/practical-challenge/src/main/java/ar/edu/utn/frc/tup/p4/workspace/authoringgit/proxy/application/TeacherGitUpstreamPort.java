package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application;

/**
 * Streams a teacher Smart HTTP request to the canonical upstream repository.
 */
public interface TeacherGitUpstreamPort {

    /**
     * Sends one request upstream.
     * @param request the streaming request
     * @return the streaming answer, whose body the caller must close
     */
    TeacherGitUpstreamResponse exchange(TeacherGitUpstreamRequest request);
}
