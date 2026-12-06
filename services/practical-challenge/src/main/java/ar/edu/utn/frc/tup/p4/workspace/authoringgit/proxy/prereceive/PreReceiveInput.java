package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.prereceive;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitUpstreamRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.infrastructure.TeacherGitStagingStore.StagedRequest;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.protocol.TeacherGitRefCommand;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefMap;

import java.util.List;

/**
 * A staged teacher push, as the proxy hands it to the validation.
 *
 * @param challengeId the challenge being pushed to
 * @param repository the canonical upstream repository with its server-side credential
 * @param staged the whole staged request body: the command section and then the pack
 * @param packOffset bytes of the command section, where the pack starts
 * @param packPresent whether a pack follows the command section
 * @param commands the validated ref commands
 * @param observed the refs the provider has now
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveParameterList"})
public record PreReceiveInput(String challengeId, TeacherGitUpstreamRepository repository, StagedRequest staged,
        int packOffset, boolean packPresent, List<TeacherGitRefCommand> commands, TemplateRefMap observed) {

    /** Keeps the commands immutable. */
    public PreReceiveInput {
        commands = List.copyOf(commands);
    }

    @Override
    public String toString() {
        return "PreReceiveInput[" + challengeId + "]";
    }
}
