package com.utn.socialnotifications.notifications.channels.mail.transport;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.notifications.channels.mail.catalog.MailingProperties;
import com.utn.socialnotifications.notifications.channels.mail.core.MailComposition;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

class MailTransportFactoryTest {

    private final SmtpMailTransport smtp = mock(SmtpMailTransport.class);
    private final RecordingMailTransport recording = mock(RecordingMailTransport.class);

    private MailTransportFactory factory(final MailingProperties properties) {
        return new MailTransportFactory(properties, smtp, recording);
    }

    @Test
    void defaultsToSmtpWhenTransportIsNull() {
        MailTransportFactory factory = factory(new MailingProperties(null, null, 30, null, null, Map.of()));
        assertSame(smtp, factory.resolve());
    }

    @Test
    void resolvesSmtpTransport() {
        MailTransportFactory factory = factory(new MailingProperties("smtp", null, 30, null, null, Map.of()));
        assertSame(smtp, factory.resolve());
    }

    @Test
    void resolvesRecordingTransportWhenNoEnvironmentSet() {
        MailTransportFactory factory = factory(new MailingProperties("recording", null, 30, null, null, Map.of()));
        assertSame(recording, factory.resolve());
    }

    @Test
    void resolvesRecordingTransportUnderTestProfile() {
        Environment environment = mock(Environment.class);
        when(environment.acceptsProfiles(Profiles.of("test"))).thenReturn(true);
        MailTransportFactory factory = factory(new MailingProperties("recording", null, 30, null, null, Map.of()));
        factory.setEnvironment(environment);
        assertSame(recording, factory.resolve());
    }

    @Test
    void rejectsRecordingTransportOutsideTestProfile() {
        Environment environment = mock(Environment.class);
        when(environment.acceptsProfiles(Profiles.of("test"))).thenReturn(false);
        MailTransportFactory factory = factory(new MailingProperties("recording", null, 30, null, null, Map.of()));
        factory.setEnvironment(environment);
        assertThrows(IllegalStateException.class, factory::resolve);
    }

    @Test
    void rejectsUnknownTransport() {
        MailTransportFactory factory = factory(new MailingProperties("webhook", null, 30, null, null, Map.of()));
        IllegalStateException exception = assertThrows(IllegalStateException.class, factory::resolve);
        assertTrue(exception.getMessage().contains("webhook"));
    }

    @Test
    void ignoresUppercaseWhenMatchingTransport() {
        MailTransportFactory factory = factory(new MailingProperties("SMTP", null, 30, null, null, Map.of()));
        assertSame(smtp, factory.resolve());
    }

    @Test
    void recordsCompositionsOnSend() {
        RecordingMailTransport real = new RecordingMailTransport();
        MailComposition composition = new MailComposition("a@b.com", "subject", "html");
        real.send(composition);
        assertTrue(real.sent().contains(composition));
    }
}