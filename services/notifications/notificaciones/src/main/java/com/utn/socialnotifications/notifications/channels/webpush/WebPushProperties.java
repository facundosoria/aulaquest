package com.utn.socialnotifications.notifications.channels.webpush;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuration properties for WebPush (VAPID protocol).
 */
@Component
@ConfigurationProperties(prefix = "app.notifications.webpush")
public class WebPushProperties {

    /** Default demo public key for dev/test environments. */
    public static final String DEFAULT_PUBLIC_KEY =
            "BNcRdreALRFXTkOOUHK1EtK2wtaz5Ry4YfYCA_0QT9AcUbVUtuV70A1A-N6N0g6FvP0Z6P0k1234567890abcdef";

    /** Default subject (mailto:). */
    public static final String DEFAULT_SUBJECT = "mailto:soporte@notificaciones.utn.edu.ar";

    /** Whether WebPush is enabled. */
    private boolean enabled = true;

    /** VAPID application server public key. */
    private String vapidPublicKey = DEFAULT_PUBLIC_KEY;

    /** VAPID application server private key. */
    private String vapidPrivateKey = "default-private-key";

    /** Contact email or URL for the VAPID token (sub claim). */
    private String vapidSubject = DEFAULT_SUBJECT;

    /**
     * Checks if WebPush is enabled.
     *
     * @return true if enabled.
     */
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Sets whether WebPush is enabled.
     *
     * @param value enabled flag.
     */
    public void setEnabled(final boolean value) {
        this.enabled = value;
    }

    /**
     * Gets the VAPID public key.
     *
     * @return public key string.
     */
    public String getVapidPublicKey() {
        return vapidPublicKey;
    }

    /**
     * Sets the VAPID public key.
     *
     * @param value public key string.
     */
    public void setVapidPublicKey(final String value) {
        this.vapidPublicKey = value;
    }

    /**
     * Gets the VAPID private key.
     *
     * @return private key string.
     */
    public String getVapidPrivateKey() {
        return vapidPrivateKey;
    }

    /**
     * Sets the VAPID private key.
     *
     * @param value private key string.
     */
    public void setVapidPrivateKey(final String value) {
        this.vapidPrivateKey = value;
    }

    /**
     * Gets the VAPID subject contact.
     *
     * @return subject string.
     */
    public String getVapidSubject() {
        return vapidSubject;
    }

    /**
     * Sets the VAPID subject contact.
     *
     * @param value subject string.
     */
    public void setVapidSubject(final String value) {
        this.vapidSubject = value;
    }
}
