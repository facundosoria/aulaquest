package ar.edu.utn.frc.tup.p4.workspace.validation.rules;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.ValidationContext;

/**
 * Decides whether a file is binary: by its extension when its content was not read, and by its content (a NUL byte
 * or bytes that are not UTF-8) when it was.
 */
@SuppressWarnings("PMD.CommentSize")
public final class BinaryFiles {

    private BinaryFiles() {
    }

    /**
     * Tells whether a file is binary or not valid UTF-8 text.
     * @param entry the inventory entry
     * @param content the bytes the validation read, null when it did not read the file
     * @return true when the file is binary
     */
    public static boolean isBinary(GitTreeEntry entry, byte[] content) {
        if (!entry.isRegularFile()) {
            return false;
        }
        if (content != null) {
            return hasNul(content) || ValidationContext.decode(content).isEmpty();
        }
        return FileNames.hasBinaryExtension(entry.path());
    }

    private static boolean hasNul(byte[] content) {
        for (byte value : content) {
            if (value == 0) {
                return true;
            }
        }
        return false;
    }
}
