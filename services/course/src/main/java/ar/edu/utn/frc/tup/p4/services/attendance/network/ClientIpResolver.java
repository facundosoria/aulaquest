package ar.edu.utn.frc.tup.p4.services.attendance.network;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.InetAddress;
import java.util.Optional;

/**
 * Reads the real client IP of a request. {@code X-Forwarded-For} is believed only
 * when the TCP peer is inside the trusted proxy ranges, because anybody can send it,
 * and it is read from the right, skipping the trusted hops. {@code X-Real-IP} is
 * ignored: a gateway passes through the one a client sends. Any other peer gets its
 * own address recorded.
 */
@SuppressWarnings("PMD.CommentSize")
@Component
public class ClientIpResolver {

    /** Proxies whose forwarding headers are believed. */
    private final TrustedProxies trusted;

    /**
     * Creates the resolver.
     *
     * @param trustedProxies comma-separated ranges such as {@code 172.16.0.0/12,127.0.0.1/32}
     */
    public ClientIpResolver(
            @Value("${app.client-ip.trusted-proxies:172.16.0.0/12,127.0.0.1/32,::1/128}")
            String trustedProxies) {
        this.trusted = TrustedProxies.parse(trustedProxies);
    }

    /**
     * Resolves the client IP of a request.
     *
     * @param request the incoming request
     * @return the canonical client IP, or null when the peer is not an IP literal
     */
    public String resolve(HttpServletRequest request) {
        InetAddress peer = IpLiteral.parse(request.getRemoteAddr());
        InetAddress client = peer;
        if (peer != null && trusted.contains(peer)) {
            InetAddress forwarded = forwardedClient(request);
            if (forwarded != null) {
                client = forwarded;
            }
        }
        return client == null ? null : IpLiteral.canonical(client);
    }

    /**
     * Resolves the client IP of the request being served by the current thread.
     *
     * @return the canonical client IP, empty outside a web request
     */
    public Optional<String> resolveCurrent() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servlet) {
            return Optional.ofNullable(resolve(servlet.getRequest()));
        }
        return Optional.empty();
    }

    private InetAddress forwardedClient(HttpServletRequest request) {
        String forwardedFor = request.getHeader("X-Forwarded-For");
        if (forwardedFor == null) {
            return null;
        }
        String[] hops = forwardedFor.split(",");
        for (int index = hops.length - 1; index >= 0; index--) {
            InetAddress hop = IpLiteral.parse(hops[index]);
            if (hop == null) {
                // A broken entry means the chain cannot be trusted any further left.
                return null;
            }
            if (!trusted.contains(hop)) {
                return hop;
            }
        }
        return null;
    }
}
