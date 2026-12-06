package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.protocol;

import java.util.List;
import java.util.Set;

/**
 * Fully parsed command section of a {@code git-receive-pack} request.
 *
 * @param commands validated ref commands in request order
 * @param capabilities capabilities declared on the first command line
 * @param consumedBytes bytes of the command section, including its flush
 * @param packPresent whether a pack signature follows the command section
 */
public record TeacherGitCommandSection(List<TeacherGitRefCommand> commands, Set<String> capabilities,
        int consumedBytes, boolean packPresent) {

    /** Keeps the collections immutable. */
    public TeacherGitCommandSection {
        commands = List.copyOf(commands);
        capabilities = Set.copyOf(capabilities);
    }
}
