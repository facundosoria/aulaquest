package ar.edu.utn.frc.tup.p4.workspace.domain;

/**
 * @param path the repository relative path of the file in the submission
 * @param previousPath the path before the rename, RENAMED only
 * @param status the change kind
 * @param additions the number of added lines
 * @param deletions the number of removed lines
 * @param patch the unified diff, or null when GitHub omits it
 */
public record SubmissionFileChange(String path, String previousPath, SubmissionFileChangeStatus status,
        int additions, int deletions, String patch) {
}
