package com.utn.socialnotifications.notifications.externalgroup;

/**
 * The broadcast still has a channel to deliver. Kafka retries it.
 */
class ExternalDeliveryPending extends RuntimeException {

    /** Serialization version. */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the signal. The message has no URL and no token.
     */
    ExternalDeliveryPending() {
        super("External group delivery will be retried");
    }
}
