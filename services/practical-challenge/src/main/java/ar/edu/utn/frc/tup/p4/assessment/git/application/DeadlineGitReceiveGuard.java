package ar.edu.utn.frc.tup.p4.assessment.git.application;

import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyException;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyFailure;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.PktLineRefUpdateParser;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.RefUpdate;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.RefUpdateKind;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.util.List;

/** Checks deadline upload commands before sending the request upstream. */
final class DeadlineGitReceiveGuard {

    /** Git's standalone flush packet for a credential probe. */
    private static final int FLUSH_PACKET_BYTES = 4;

    /** Parser shared with normal Git evidence collection. */
    private final PktLineRefUpdateParser parser;

    DeadlineGitReceiveGuard(PktLineRefUpdateParser refParser) {
        this.parser = refParser;
    }

    /**
     * Validates the reserved ref and SHA, then replays the bounded prefix.
     * @param body the receive-pack body
     * @param prefixLimit the maximum command prefix to inspect
     * @param deliveryRef the reserved delivery ref
     * @param commitSha the reserved commit
     * @return the original bytes to relay
     */
    InputStream check(InputStream body, int prefixLimit, String deliveryRef, String commitSha) {
        byte[] prefix = readPrefix(body, prefixLimit);
        PktLineRefUpdateParser.ParsedRequest request = parser.parseRequest(prefix);
        if (!request.complete() || !authorized(request.updates(), prefix.length, deliveryRef, commitSha)) {
            throw new GitProxyException(GitProxyFailure.ACCESS_DENIED,
                    "A deadline upload can only write its reserved delivery ref and commit");
        }
        return new SequenceInputStream(new ByteArrayInputStream(prefix), body);
    }

    private static byte[] readPrefix(InputStream body, int limit) {
        if (body == null) {
            throw new GitProxyException(GitProxyFailure.BAD_REQUEST, "Missing receive-pack body");
        }
        try {
            return body.readNBytes(limit);
        } catch (IOException failure) {
            throw new GitProxyException(GitProxyFailure.BAD_REQUEST, "The Git commands could not be read", failure);
        }
    }

    private static boolean authorized(List<RefUpdate> updates, int prefixBytes, String ref, String sha) {
        return switch (updates.size()) {
            case 0 -> prefixBytes == FLUSH_PACKET_BYTES;
            case 1 -> {
                RefUpdate update = updates.getFirst();
                yield update.kind() != RefUpdateKind.DELETE
                        && ref.equals(update.refName()) && sha.equals(update.newSha());
            }
            default -> false;
        };
    }
}
