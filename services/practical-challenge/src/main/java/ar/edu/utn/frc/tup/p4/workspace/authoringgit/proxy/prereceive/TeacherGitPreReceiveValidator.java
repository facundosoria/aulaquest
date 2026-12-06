package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.prereceive;

/**
 * Decides, before anything is forwarded to the Git provider, whether the template a teacher push would produce
 * satisfies the static validation. It is a port: the proxy knows nothing about how the resulting tree is rebuilt.
 */
@FunctionalInterface
@SuppressWarnings("PMD.CommentSize")
public interface TeacherGitPreReceiveValidator {

    /**
     * Validates the push.
     * @param input the staged push and what the proxy already knows about it
     * @return what the proxy must do; it never throws for a problem of the push or of the validation itself
     */
    PreReceiveVerdict check(PreReceiveInput input);

    /**
     * A validator that lets every push through, the behavior before the validation existed.
     * @return the validator
     */
    static TeacherGitPreReceiveValidator none() {
        return input -> PreReceiveVerdict.proceed();
    }
}
