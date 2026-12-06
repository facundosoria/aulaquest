package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.entities.NetworkZone;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceTicketService.Ticket;
import ar.edu.utn.frc.tup.p4.services.attendance.network.ClientIpResolver;
import ar.edu.utn.frc.tup.p4.services.attendance.network.NetworkZoneClassifier;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class QrTokenAndTicketTest {

    /** A clock the tests move by hand. */
    static final class MovableClock extends Clock {
        private Instant now;

        MovableClock(Instant start) {
            this.now = start;
        }

        void advanceSeconds(long seconds) {
            now = now.plusSeconds(seconds);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private static final Instant START = Instant.parse("2026-10-15T12:00:00Z");
    private static final int STEP = 4;

    private final MovableClock clock = new MovableClock(START);
    private final QrTokenService tokens = new QrTokenService(clock);
    private final byte[] secret = tokens.newSecret();

    // ------------------------------------------------------------------ rotating token

    @Test
    void the_current_token_is_accepted_and_changes_every_step() {
        String first = tokens.currentToken(secret, STEP);

        assertThat(tokens.isValid(secret, first, STEP)).isTrue();
        clock.advanceSeconds(4);
        assertThat(tokens.currentToken(secret, STEP)).isNotEqualTo(first);
    }

    @Test
    void the_previous_window_is_still_accepted_but_nothing_older() {
        String first = tokens.currentToken(secret, STEP);

        clock.advanceSeconds(4);
        assertThat(tokens.isValid(secret, first, STEP)).isTrue();

        clock.advanceSeconds(4);
        assertThat(tokens.isValid(secret, first, STEP)).isFalse();
    }

    @Test
    void a_token_of_another_class_or_garbage_is_rejected() {
        String first = tokens.currentToken(secret, STEP);

        assertThat(tokens.isValid(tokens.newSecret(), first, STEP)).isFalse();
        assertThat(tokens.isValid(secret, "not-a-token", STEP)).isFalse();
        assertThat(tokens.isValid(secret, null, STEP)).isFalse();
        assertThat(tokens.isValid(null, first, STEP)).isFalse();
    }

    @Test
    void it_tells_how_long_the_current_token_lasts() {
        assertThat(tokens.secondsUntilRotation(STEP)).isEqualTo(4);

        clock.advanceSeconds(3);
        assertThat(tokens.secondsUntilRotation(STEP)).isEqualTo(1);
    }

    @Test
    void each_cohort_step_sets_how_long_a_token_lives() {
        assertThat(tokens.secondsUntilRotation(5)).isEqualTo(5);
        assertThat(tokens.currentToken(secret, 5)).isNotEqualTo(tokens.currentToken(secret, 3));
    }

    // ------------------------------------------------------------------ ticket

    private AttendanceTicketService tickets(String key) {
        return new AttendanceTicketService(key, 600, clock, tokens);
    }

    @Test
    void a_ticket_carries_the_class_and_the_scan_network() {
        UUID classId = UUID.randomUUID();
        AttendanceTicketService service = tickets("a-secret");

        Optional<Ticket> ticket = service.verify(service.issue(classId, "10.0.0.5"));

        assertThat(ticket).isPresent();
        assertThat(ticket.get().classId()).isEqualTo(classId);
        assertThat(ticket.get().claimIp()).isEqualTo("10.0.0.5");
        assertThat(ticket.get().claimedAt()).isEqualTo(START);
    }


    @Test
    void every_ticket_has_its_own_nonce() {
        AttendanceTicketService service = tickets("a-secret");
        UUID classId = UUID.randomUUID();

        Ticket first = service.verify(service.issue(classId, "10.0.0.5")).orElseThrow();
        Ticket second = service.verify(service.issue(classId, "10.0.0.5")).orElseThrow();

        assertThat(first.nonce()).isNotBlank().isNotEqualTo(second.nonce());
    }
    @Test
    void a_ticket_expires_after_ten_minutes() {
        AttendanceTicketService service = tickets("a-secret");
        String value = service.issue(UUID.randomUUID(), null);

        clock.advanceSeconds(599);
        assertThat(service.verify(value)).isPresent();

        clock.advanceSeconds(2);
        assertThat(service.verify(value)).isEmpty();
    }

    @Test
    void a_forged_or_foreign_ticket_is_rejected() {
        AttendanceTicketService service = tickets("a-secret");
        String value = service.issue(UUID.randomUUID(), "10.0.0.5");
        String otherClass = tickets("a-secret").issue(UUID.randomUUID(), "10.0.0.5");
        String payloadOfOther = otherClass.substring(0, otherClass.indexOf('.'));
        String signatureOfFirst = value.substring(value.indexOf('.') + 1);

        assertThat(tickets("another-secret").verify(value)).isEmpty();
        assertThat(service.verify(payloadOfOther + "." + signatureOfFirst)).isEmpty();
        assertThat(service.verify("garbage")).isEmpty();
        assertThat(service.verify(null)).isEmpty();
        assertThat(service.verify(".")).isEmpty();
    }

    @Test
    void a_ticket_is_only_issued_for_a_valid_token() {
        AttendanceTicketService service = tickets("a-secret");
        UUID classId = UUID.randomUUID();

        assertThat(service.issueIfValid(classId, secret, tokens.currentToken(secret, STEP), "10.0.0.5", STEP)).isPresent();
        assertThat(service.issueIfValid(classId, secret, "wrong", "10.0.0.5", STEP)).isEmpty();
    }

    @Test
    void instances_with_deterministic_secret_verify_each_others_tickets() {
        String deterministicSecret = "dev-attendance-ticket-secret-deterministic-32b";
        AttendanceTicketService replicaA = tickets(deterministicSecret);
        AttendanceTicketService replicaB = tickets(deterministicSecret);
        UUID classId = UUID.randomUUID();

        String ticketFromReplicaA = replicaA.issue(classId, "10.0.0.50");
        Optional<Ticket> verifiedByReplicaB = replicaB.verify(ticketFromReplicaA);

        assertThat(verifiedByReplicaB).isPresent();
        assertThat(verifiedByReplicaB.get().classId()).isEqualTo(classId);
        assertThat(verifiedByReplicaB.get().claimIp()).isEqualTo("10.0.0.50");
    }

    @Test
    void instances_with_blank_secret_generate_isolated_random_keys() {
        AttendanceTicketService replicaA = tickets("");
        AttendanceTicketService replicaB = tickets("");
        UUID classId = UUID.randomUUID();

        String ticketFromReplicaA = replicaA.issue(classId, "10.0.0.50");

        assertThat(replicaB.verify(ticketFromReplicaA)).isEmpty();
    }

    // ------------------------------------------------------------------ network

    @Test
    void ipv4_addresses_must_match_exactly_and_ipv6_by_the_64_bit_prefix() {
        assertThat(NetworkZoneClassifier.classify("200.1.1.1", "200.1.1.1")).isEqualTo(NetworkZone.CAMPUS);
        assertThat(NetworkZoneClassifier.classify("200.1.1.1", "200.1.1.2")).isEqualTo(NetworkZone.EXTERNAL);
        assertThat(NetworkZoneClassifier.classify("2001:db8:1:2::1", "2001:db8:1:2:aaaa::9"))
                .isEqualTo(NetworkZone.CAMPUS);
        assertThat(NetworkZoneClassifier.classify("2001:db8:1:2::1", "2001:db8:1:3::1"))
                .isEqualTo(NetworkZone.EXTERNAL);
    }

    @Test
    void an_unknown_address_gives_an_unknown_zone() {
        assertThat(NetworkZoneClassifier.classify(null, "200.1.1.1")).isEqualTo(NetworkZone.UNKNOWN);
        assertThat(NetworkZoneClassifier.classify("200.1.1.1", "not an ip")).isEqualTo(NetworkZone.UNKNOWN);
        assertThat(NetworkZoneClassifier.sameNetwork("not an ip", "200.1.1.1")).isFalse();
    }

    private MockHttpServletRequest request(String peer, String realIp, String forwardedFor) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(peer);
        if (realIp != null) {
            request.addHeader("X-Real-IP", realIp);
        }
        if (forwardedFor != null) {
            request.addHeader("X-Forwarded-For", forwardedFor);
        }
        return request;
    }

    @Test
    void behind_a_trusted_proxy_two_different_forwarded_addresses_give_two_clients() {
        ClientIpResolver resolver = new ClientIpResolver("172.16.0.0/12,127.0.0.1/32");

        assertThat(resolver.resolve(request("172.18.0.5", null, "200.1.1.10"))).isEqualTo("200.1.1.10");
        assertThat(resolver.resolve(request("172.18.0.5", null, "200.1.1.20"))).isEqualTo("200.1.1.20");
    }

    @Test
    void the_chain_is_read_from_the_right_and_the_real_ip_header_is_not_believed() {
        ClientIpResolver resolver = new ClientIpResolver("172.16.0.0/12");

        assertThat(resolver.resolve(request("172.18.0.5", "200.1.1.30", "9.9.9.9"))).isEqualTo("9.9.9.9");
        assertThat(resolver.resolve(request("172.18.0.5", null, "9.9.9.9, 200.1.1.40, 172.18.0.9")))
                .isEqualTo("200.1.1.40");
    }

    @Test
    void headers_from_an_untrusted_peer_are_ignored() {
        ClientIpResolver resolver = new ClientIpResolver("172.16.0.0/12");

        assertThat(resolver.resolve(request("200.9.9.9", "1.2.3.4", "5.6.7.8"))).isEqualTo("200.9.9.9");
    }

    @Test
    void a_broken_forwarding_chain_falls_back_to_the_peer() {
        ClientIpResolver resolver = new ClientIpResolver("172.16.0.0/12");

        assertThat(resolver.resolve(request("172.18.0.5", null, "200.1.1.40, garbage"))).isEqualTo("172.18.0.5");
    }
}
