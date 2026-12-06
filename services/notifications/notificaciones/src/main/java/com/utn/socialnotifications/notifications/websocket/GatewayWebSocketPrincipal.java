package com.utn.socialnotifications.notifications.websocket;

import com.utn.socialnotifications.common.security.GatewayPrincipal;
import java.security.Principal;
import java.util.Objects;

/**
 * WebSocket principal resolved from gateway identity headers.
 *
 * @param name Spring user-destination name.
 * @param gatewayPrincipal gateway principal.
 */
public record GatewayWebSocketPrincipal(String name, GatewayPrincipal gatewayPrincipal) implements Principal {

    /**
     * Creates a WebSocket principal.
     *
     * @param name Spring user-destination name.
     * @param gatewayPrincipal gateway principal.
     */
    public GatewayWebSocketPrincipal {
        Objects.requireNonNull(name, "name is required");
        Objects.requireNonNull(gatewayPrincipal, "gatewayPrincipal is required");
    }

    @Override
    public String getName() {
        return name;
    }
}
