package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * HU117: el aviso al alumno cuando el profesor lo contacta desde una alerta de integridad.
 *
 * <p>Igual que los avisos de HU96: el evento va a {@code notifications.events} solo si
 * {@code notificationsEnabled}. Apagado, el contacto se guarda pero no se publica, y la respuesta lo dice
 * ({@code notified=false}). Notificaciones descarta en silencio un tipo que no tiene registrado, por eso
 * queda apagado hasta que Tema 11 confirme el despliegue de {@code INTEGRITY_REVIEW_REQUESTED}.</p>
 *
 * @param notificationsEnabled si se escribe el aviso en el outbox
 * @param notificationsTopic   el topico de Notificaciones
 */
@ConfigurationProperties(prefix = "app.integrity.contact")
public record IntegrityContactSettings(boolean notificationsEnabled, String notificationsTopic) {

    /**
     * Valida el topico, que es obligatorio aunque los avisos esten apagados.
     *
     * @param notificationsEnabled si se escribe el aviso
     * @param notificationsTopic   el topico de Notificaciones
     * @throws IllegalArgumentException si el topico esta vacio
     */
    public IntegrityContactSettings {
        if (notificationsTopic == null || notificationsTopic.isBlank()) {
            throw new IllegalArgumentException("app.integrity.contact.notifications-topic es obligatorio");
        }
    }
}
