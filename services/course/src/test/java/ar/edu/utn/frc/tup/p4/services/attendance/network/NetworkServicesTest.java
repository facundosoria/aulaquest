package ar.edu.utn.frc.tup.p4.services.attendance.network;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.InetAddress;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NetworkServicesTest {

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void ipLiteralParsingAndValidation() {
        assertNull(IpLiteral.parse(null));
        assertNull(IpLiteral.parse("   "));
        assertNull(IpLiteral.parse("a".repeat(50))); // exceeds MAX_LENGTH
        assertNull(IpLiteral.parse("google.com")); // not numeric
        assertNull(IpLiteral.parse("999.999.999.999")); // invalid octets
        assertNull(IpLiteral.parse("1:2")); // ipv6 with < 2 colons
        assertNull(IpLiteral.parse(":::invalid:::")); // invalid ipv6 characters or structure

        InetAddress ipv4 = IpLiteral.parse("192.168.1.1");
        assertNotNull(ipv4);
        assertEquals("192.168.1.1", IpLiteral.canonical(ipv4));

        InetAddress ipv6 = IpLiteral.parse("2001:db8::1");
        assertNotNull(ipv6);
        assertNotNull(IpLiteral.canonical(ipv6));
    }

    @Test
    void trustedProxiesParseAndContains() throws Exception {
        TrustedProxies proxies = TrustedProxies.parse("192.168.1.0/24, 10.0.0.1, 2001:db8::/32");

        assertTrue(proxies.contains(InetAddress.getByName("192.168.1.50")));
        assertFalse(proxies.contains(InetAddress.getByName("192.168.2.1")));
        assertTrue(proxies.contains(InetAddress.getByName("10.0.0.1")));
        assertFalse(proxies.contains(InetAddress.getByName("10.0.0.2")));
        assertTrue(proxies.contains(InetAddress.getByName("2001:db8::ffff")));
        assertFalse(proxies.contains(InetAddress.getByName("2001:db9::1")));

        // Mismatched IP family length (IPv6 against IPv4-only range)
        TrustedProxies v4Only = TrustedProxies.parse("192.168.1.0/24");
        assertFalse(v4Only.contains(InetAddress.getByName("::1")));

        // Empty / null parsing
        TrustedProxies empty = TrustedProxies.parse(null);
        assertFalse(empty.contains(InetAddress.getByName("127.0.0.1")));

        TrustedProxies blank = TrustedProxies.parse("  ,  ,  ");
        assertFalse(blank.contains(InetAddress.getByName("127.0.0.1")));

        // Subnet prefix tests with partial byte mask
        TrustedProxies partial = TrustedProxies.parse("172.16.0.0/12");
        assertTrue(partial.contains(InetAddress.getByName("172.16.1.1")));
        assertTrue(partial.contains(InetAddress.getByName("172.31.255.255")));
        assertFalse(partial.contains(InetAddress.getByName("172.32.0.1")));

        // Exceptions
        assertThrows(IllegalArgumentException.class, () -> TrustedProxies.parse("invalid-host/24"));
        assertThrows(IllegalArgumentException.class, () -> TrustedProxies.parse("192.168.1.1/abc"));
        assertThrows(IllegalArgumentException.class, () -> TrustedProxies.parse("192.168.1.1/-1"));
        assertThrows(IllegalArgumentException.class, () -> TrustedProxies.parse("192.168.1.1/33"));
    }

    @Test
    void clientIpResolverTests() {
        ClientIpResolver resolver = new ClientIpResolver("127.0.0.1/32, 10.0.0.0/8");

        // Untrusted peer uses remote address directly
        MockHttpServletRequest req1 = new MockHttpServletRequest();
        req1.setRemoteAddr("192.168.1.100");
        req1.addHeader("X-Forwarded-For", "8.8.8.8");
        assertEquals("192.168.1.100", resolver.resolve(req1));

        // Trusted peer: X-Forwarded-For hops parsed from right to left
        MockHttpServletRequest req2 = new MockHttpServletRequest();
        req2.setRemoteAddr("10.0.0.5");
        req2.addHeader("X-Forwarded-For", "203.0.113.195, 10.0.0.2");
        assertEquals("203.0.113.195", resolver.resolve(req2));

        // Trusted peer without X-Forwarded-For returns peer address
        MockHttpServletRequest req3 = new MockHttpServletRequest();
        req3.setRemoteAddr("127.0.0.1");
        assertEquals("127.0.0.1", resolver.resolve(req3));

        // Trusted peer with all trusted hops in X-Forwarded-For returns peer address
        MockHttpServletRequest req4 = new MockHttpServletRequest();
        req4.setRemoteAddr("10.0.0.5");
        req4.addHeader("X-Forwarded-For", "10.0.0.1, 10.0.0.2");
        assertEquals("10.0.0.5", resolver.resolve(req4));

        // Trusted peer with invalid hop returns peer address
        MockHttpServletRequest req5 = new MockHttpServletRequest();
        req5.setRemoteAddr("10.0.0.5");
        req5.addHeader("X-Forwarded-For", "invalid-hop, 10.0.0.2");
        assertEquals("10.0.0.5", resolver.resolve(req5));

        // Peer is not valid IP literal returns null
        MockHttpServletRequest req6 = new MockHttpServletRequest();
        req6.setRemoteAddr("not-an-ip");
        assertNull(resolver.resolve(req6));

        // resolveCurrent without request context
        Optional<String> emptyCurrent = resolver.resolveCurrent();
        assertFalse(emptyCurrent.isPresent());

        // resolveCurrent with request context
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(req2));
        Optional<String> current = resolver.resolveCurrent();
        assertTrue(current.isPresent());
        assertEquals("203.0.113.195", current.get());
    }
}
