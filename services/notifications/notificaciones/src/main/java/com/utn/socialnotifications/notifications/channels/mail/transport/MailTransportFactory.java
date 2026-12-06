package com.utn.socialnotifications.notifications.channels.mail.transport;

import com.utn.socialnotifications.notifications.channels.mail.catalog.MailingProperties;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

@Component
public class MailTransportFactory implements EnvironmentAware {

    private final MailingProperties properties;
    private final SmtpMailTransport smtp;
    private final RecordingMailTransport recording;
    private Environment environment;

    public MailTransportFactory(final MailingProperties mailingProperties, final SmtpMailTransport smtpTransport,
                                final RecordingMailTransport recordingTransport) {
        this.properties = mailingProperties;
        this.smtp = smtpTransport;
        this.recording = recordingTransport;
    }

    public MailTransport resolve() {
        String transport = properties.transport() == null ? "smtp" : properties.transport();
        if ("smtp".equalsIgnoreCase(transport)) {
            return smtp;
        }
        if ("recording".equalsIgnoreCase(transport)) {
            if (environment != null && !environment.acceptsProfiles(Profiles.of("test"))) {
                throw new IllegalStateException("app.mailing.transport=recording is only allowed in test profile");
            }
            return recording;
        }
        throw new IllegalStateException("Unknown mail transport: " + transport);
    }

    @Override
    public void setEnvironment(final Environment environmentValue) {
        this.environment = environmentValue;
    }
}
