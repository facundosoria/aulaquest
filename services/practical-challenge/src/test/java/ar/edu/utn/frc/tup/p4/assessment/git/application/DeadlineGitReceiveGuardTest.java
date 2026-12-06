package ar.edu.utn.frc.tup.p4.assessment.git.application;

import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyException;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyFailure;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.PktLineRefUpdateParser;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A final upload can only forward its reserved ref update. */
class DeadlineGitReceiveGuardTest {

    private static final String BASE = "1111111111111111111111111111111111111111";

    private static final String SEALED = "2222222222222222222222222222222222222222";

    private static final String OTHER = "3333333333333333333333333333333333333333";

    private static final String DELIVERY_REF = "refs/heads/main";

    private static final int PREFIX_LIMIT = 256;

    private final DeadlineGitReceiveGuard guard = new DeadlineGitReceiveGuard(new PktLineRefUpdateParser());

    @Test
    void relaysTheOriginalBodyForTheReservedCommit() throws IOException {
        String push = packet(BASE + " " + SEALED + " " + DELIVERY_REF + "\0 report-status side-band-64k\n")
                + "0000PACK" + "a".repeat(PREFIX_LIMIT);

        try (InputStream allowed = check(push)) {
            assertThat(allowed.readAllBytes()).isEqualTo(push.getBytes(StandardCharsets.US_ASCII));
        }
    }

    @Test
    void allowsGitToProbeWithAnEmptyCommandSection() throws IOException {
        try (InputStream allowed = check("0000")) {
            assertThat(allowed.readAllBytes()).containsExactly((byte) '0', (byte) '0', (byte) '0', (byte) '0');
        }
    }

    @Test
    void refusesWritesOutsideTheReservation() {
        refuses(command(DELIVERY_REF, OTHER) + "0000");
        refuses(command("refs/heads/other", SEALED) + "0000");
        refuses(command(DELIVERY_REF, SEALED) + command("refs/heads/other", OTHER) + "0000");
        refuses(command(DELIVERY_REF, SEALED));
    }

    @Test
    void refusesDeletingTheDeliveryRef() {
        refuses(command(DELIVERY_REF, PktLineRefUpdateParser.ZERO_SHA) + "0000");
    }

    @Test
    void refusesTwoCommandsEvenWhenBothMatchTheReservation() {
        String update = command(DELIVERY_REF, SEALED);
        refuses(update + update + "0000");
    }

    @Test
    void refusesShallowDeclarations() {
        refuses(packet("shallow " + BASE + "\n") + command(DELIVERY_REF, SEALED) + "0000");
    }

    @Test
    void refusesSignedPushCertificates() {
        refuses(packet("push-cert\0 report-status\n") + command(DELIVERY_REF, SEALED) + "0000");
    }

    private void refuses(String push) {
        assertThatThrownBy(() -> check(push)).isInstanceOfSatisfying(GitProxyException.class,
                failure -> assertThat(failure.failure()).isEqualTo(GitProxyFailure.ACCESS_DENIED));
    }

    private InputStream check(String push) {
        return guard.check(new ByteArrayInputStream(push.getBytes(StandardCharsets.US_ASCII)),
                PREFIX_LIMIT, DELIVERY_REF, SEALED);
    }

    private static String command(String ref, String sha) {
        return packet(BASE + " " + sha + " " + ref + "\n");
    }

    private static String packet(String line) {
        return String.format(Locale.ROOT, "%04x", line.length() + 4) + line;
    }
}
