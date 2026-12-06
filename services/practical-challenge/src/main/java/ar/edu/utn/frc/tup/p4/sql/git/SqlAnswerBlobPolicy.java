package ar.edu.utn.frc.tup.p4.sql.git;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

/**
 * Decides whether the file found at the answer path can be graded, and with which text. The provider returns the file
 * already decoded, so the limits are checked on the text.
 */
@SuppressWarnings("PMD.CommentSize")
public final class SqlAnswerBlobPolicy {

    /**
     * First line of every Git LFS pointer.
     */
    private static final String LFS_POINTER = "version https://git-lfs.github.com/spec/v1";

    /**
     * Character the decoder puts where the bytes were not valid UTF-8.
     */
    private static final char REPLACEMENT = '�';

    private SqlAnswerBlobPolicy() {
    }

    /**
     * Reads the answer out of the files of a commit.
     * @param files the files of the commit
     * @param tree the entries of the tree of the same commit, with their mode
     * @param answerPath the path of the answer, fixed by the version of the challenge
     * @param maxScriptChars the longest script a student may run
     * @return the answer, or why it grades as empty
     */
    public static SqlAnswerRead read(List<WorkspaceFile> files, List<GitTreeEntry> tree, String answerPath,
            int maxScriptChars) {
        // A symlink or a submodule is never followed: the text the provider decodes for it is not the student's script.
        Optional<GitTreeEntry> entry = tree.stream().filter(candidate -> answerPath.equals(candidate.path())).findFirst();
        if (entry.isPresent() && entry.get().isSymlink()) {
            return SqlAnswerRead.unusable(SqlAnswerOutcome.SYMLINK);
        }
        if (entry.isPresent() && entry.get().isSubmodule()) {
            return SqlAnswerRead.unusable(SqlAnswerOutcome.SUBMODULE);
        }
        Optional<WorkspaceFile> found = files.stream().filter(file -> answerPath.equals(file.path())).findFirst();
        if (found.isEmpty() || found.get().content() == null) {
            return SqlAnswerRead.unusable(SqlAnswerOutcome.MISSING);
        }
        String text = found.get().content();
        if (text.length() > maxScriptChars) {
            return SqlAnswerRead.unusable(SqlAnswerOutcome.TOO_LARGE);
        }
        if (text.indexOf('\0') >= 0 || text.indexOf(REPLACEMENT) >= 0) {
            return SqlAnswerRead.unusable(SqlAnswerOutcome.NOT_TEXT);
        }
        if (text.startsWith(LFS_POINTER)) {
            return SqlAnswerRead.unusable(SqlAnswerOutcome.LFS_POINTER);
        }
        return new SqlAnswerRead(SqlAnswerOutcome.PRESENT, text, blobSha(text));
    }

    /**
     * Computes the id Git gives to a blob with this text.
     * @param text the content of the file
     * @return the SHA-1 of {@code blob <length>\0<content>}, in hexadecimal
     */
    static String blobSha(String text) {
        byte[] content = text.getBytes(StandardCharsets.UTF_8);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            digest.update(("blob " + content.length + "\0").getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest(content));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-1 is not available", unavailable);
        }
    }
}
