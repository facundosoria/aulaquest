package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.prereceive;

import java.util.List;

/**
 * What the proxy must do with a push after the validation.
 *
 * @param reject whether the push must be refused without forwarding anything
 * @param code short code of the refusal, kept in the journal of the write
 * @param summary one line for a client that did not ask for side-band messages
 * @param lines the lines to show the teacher as {@code remote:} messages
 */
@SuppressWarnings("PMD.CommentSize")
public record PreReceiveVerdict(boolean reject, String code, String summary, List<String> lines) {

    /** Keeps the lines immutable. */
    public PreReceiveVerdict {
        lines = List.copyOf(lines);
    }

    /**
     * The push goes on and there is nothing to say.
     * @return the verdict
     */
    public static PreReceiveVerdict proceed() {
        return new PreReceiveVerdict(false, null, null, List.of());
    }

    /**
     * The push goes on, and the teacher is told what the validation found.
     * @param lines the messages
     * @return the verdict
     */
    public static PreReceiveVerdict proceedWith(List<String> lines) {
        return new PreReceiveVerdict(false, null, null, lines);
    }

    /**
     * The push is refused.
     * @param code short code of the refusal
     * @param summary one line for a client without side-band
     * @param lines the messages
     * @return the verdict
     */
    public static PreReceiveVerdict refuse(String code, String summary, List<String> lines) {
        return new PreReceiveVerdict(true, code, summary, lines);
    }
}
