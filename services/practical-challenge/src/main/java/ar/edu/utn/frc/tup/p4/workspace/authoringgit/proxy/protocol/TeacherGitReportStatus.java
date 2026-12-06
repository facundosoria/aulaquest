package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.protocol;

import java.util.Collection;
import java.util.Set;

/**
 * Strictly parsed upstream {@code git-receive-pack} report-status.
 *
 * @param complete whether the response ended with complete pkt-line framing
 * @param unpackReported whether the mandatory {@code unpack} line was observed
 * @param unpackOk whether {@code unpack} reported success
 * @param acceptedRefs refs explicitly reported as {@code ok}
 * @param rejectedRefs refs explicitly reported as {@code ng}
 * @param reportedRefs every ref with an {@code ok} or {@code ng} line
 * @param fatalMessage safe text received on side-band fatal channel three, may be null
 * @param errorPacket whether the provider answered with an {@code ERR} pkt-line
 */
@SuppressWarnings("PMD.CommentSize")
public record TeacherGitReportStatus(boolean complete, boolean unpackReported, boolean unpackOk,
        Set<String> acceptedRefs, Set<String> rejectedRefs, Set<String> reportedRefs,
        String fatalMessage, boolean errorPacket) {

    /** Keeps the collections immutable and non-null. */
    public TeacherGitReportStatus {
        acceptedRefs = Set.copyOf(acceptedRefs);
        rejectedRefs = Set.copyOf(rejectedRefs);
        reportedRefs = Set.copyOf(reportedRefs);
    }

    /**
     * Tells whether the response is a definitive rejection, not an unknown
     * outcome. A fatal side-band message or an HTTP error is deliberately not a
     * definitive rejection: only a complete report-status can prove that zero
     * refs were applied.
     * @return true only for a complete report with {@code unpack} failure
     */
    public boolean definitivelyRejected() {
        return complete && unpackReported && !unpackOk;
    }

    /**
     * Tells whether this response proves that none of the requested refs was
     * accepted, using a complete report whose refs all carry {@code ng}.
     * @param requested every ref declared by the client
     * @return true when every requested ref is explicitly rejected
     */
    public boolean provesAllRejected(Collection<String> requested) {
        return complete && unpackReported && unpackOk && reportedRefs.containsAll(requested)
                && rejectedRefs.containsAll(requested) && acceptedRefs.isEmpty();
    }

    /**
     * Tells whether this response proves the exact outcome of every requested
     * ref: complete framing, successful unpack and exactly one status line per
     * requested ref, with no accepted ref outside the request.
     * @param requested every ref declared by the client
     * @return true when the report is complete proof
     */
    public boolean proves(Collection<String> requested) {
        Set<String> expected = Set.copyOf(requested);
        return complete && unpackReported && unpackOk
                && reportedRefs.equals(expected) && acceptedRefs.containsAll(expected);
    }

    /**
     * Tells whether the report covers every requested ref exactly once with a
     * successful unpack, without requiring all of them to be accepted.
     * @param requested every ref declared by the client
     * @return true when the per-ref outcome is fully proven, accepted or rejected
     */
    public boolean provesReported(Collection<String> requested) {
        Set<String> expected = Set.copyOf(requested);
        return complete && unpackReported && unpackOk && reportedRefs.equals(expected)
                && acceptedRefs.size() + rejectedRefs.size() == expected.size();
    }
}
