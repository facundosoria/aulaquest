package ar.edu.utn.frc.tup.p4.configs;

import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

/**
 * Settings of the HU09 export notifications (app.notifications prefix).
 */
@Getter
@Setter
@NoArgsConstructor
@Validated
@Component
@ConfigurationProperties(prefix = "app.notifications")
public class ExportNotificationProperties {

    /** Default topic of the notifications, provisioned by T11. */
    public static final String DEFAULT_TOPIC = "notifications.events";

    /** Destination topic of the EXPORT_READY events written to the outbox. */
    @NotBlank
    private String topic = DEFAULT_TOPIC;
}
