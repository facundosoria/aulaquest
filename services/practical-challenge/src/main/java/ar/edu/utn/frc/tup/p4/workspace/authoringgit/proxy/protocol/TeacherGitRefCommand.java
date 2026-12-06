package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.protocol;

/**
 * One fully validated ref update of a teacher push.
 *
 * @param refName full ref name, always under {@code refs/heads/}
 * @param oldSha sha the ref had, all zeroes when it is created
 * @param newSha sha the ref becomes, all zeroes when it is deleted
 * @param kind shape of the update
 */
public record TeacherGitRefCommand(String refName, String oldSha, String newSha, TeacherGitRefKind kind) {

    /**
     * Tells whether this command deletes the ref.
     * @return true for a deletion
     */
    public boolean isDelete() {
        return kind == TeacherGitRefKind.DELETE;
    }
}
