package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Computes CON-203 receipt hashes from their exact wire timestamp. */
public final class AssessmentReceiptHash {

    private AssessmentReceiptHash() {
    }

    /** Hashes the ASCII hash strings and the exact UTF-8 serverTs wire value.
     *
     * @param previousServerHash previous receipt hash in lowercase hexadecimal
     * @param batchHash accepted batch hash in lowercase hexadecimal
     * @param serverTs exact UTC millisecond wire timestamp
     * @return lowercase hexadecimal SHA-256 receipt hash
     */
    public static String calculate(String previousServerHash, String batchHash, String serverTs) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(previousServerHash.getBytes(StandardCharsets.US_ASCII));
            digest.update(batchHash.getBytes(StandardCharsets.US_ASCII));
            digest.update(serverTs.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required by the Java runtime", exception);
        }
    }
}
