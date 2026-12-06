package com.utn.socialnotifications.notifications.channels.mail.transport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.notifications.channels.mail.catalog.MailingProperties;
import com.utn.socialnotifications.notifications.channels.mail.core.MailComposition;
import com.utn.socialnotifications.notifications.channels.mail.entities.FailureReason;
import jakarta.mail.BodyPart;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.util.Map;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;

class SmtpMailTransportTest {

    private final JavaMailSender mailSender = mock(JavaMailSender.class);
    private final SmtpMailTransport transport = new SmtpMailTransport(mailSender,
            new MailingProperties("smtp", "no-reply@tup.local", 30, null, null, Map.of()));
    private final MailComposition composition = new MailComposition("a@b.com", "subject", "html");

    @Test
    void sendsMimeMessageWithCompositionFields() throws Exception {
        MimeMessage message = mock(MimeMessage.class);
        when(mailSender.createMimeMessage()).thenReturn(message);

        transport.send(composition);

        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender).send(captor.capture());
        assertEquals(message, captor.getValue());
    }

    @Test
    void usesOrganizationDisplayNameAndConfiguredDomainAddress() throws Exception {
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        when(mailSender.createMimeMessage()).thenReturn(message);
        MailComposition branded = new MailComposition("a@b.com", "subject", "html",
                "no-reply@uba.example.test", "Universidad de Buenos Aires");

        transport.send(branded);

        InternetAddress from = (InternetAddress) message.getFrom()[0];
        assertEquals("no-reply@uba.example.test", from.getAddress());
        assertEquals("Universidad de Buenos Aires", from.getPersonal());
    }

    @Test
    void embedsMascotImageTheHtmlReferences() throws Exception {
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        when(mailSender.createMimeMessage()).thenReturn(message);

        transport.send(new MailComposition("a@b.com", "subject", "<img src=\"cid:robot-thinking\" alt=\"\">"));
        message.saveChanges();

        BodyPart robot = findByContentId(message.getContent(), "<robot-thinking>");
        assertNotNull(robot);
        assertTrue(robot.isMimeType("image/png"));
    }

    @Test
    void attachesNothingWhenHtmlReferencesNoImage() throws Exception {
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        when(mailSender.createMimeMessage()).thenReturn(message);

        transport.send(composition);

        assertNull(findByContentId(message.getContent(), "<robot-happy>"));
    }

    @Test
    void mapsSendExceptionToTransient() {
        MimeMessage message = mock(MimeMessage.class);
        when(mailSender.createMimeMessage()).thenReturn(message);
        doThrow(new MailSendException("all servers failed")).when(mailSender).send(any(MimeMessage.class));

        MailTransportException exception =
                assertThrows(MailTransportException.class, () -> transport.send(composition));

        assertEquals(FailureReason.TRANSPORT_TRANSIENT, exception.getReason());
    }

    @Test
    void mapsAuthenticationExceptionToPermanent() {
        MimeMessage message = mock(MimeMessage.class);
        when(mailSender.createMimeMessage()).thenReturn(message);
        doThrow(new MailAuthenticationException("bad credentials")).when(mailSender).send(any(MimeMessage.class));

        MailTransportException exception =
                assertThrows(MailTransportException.class, () -> transport.send(composition));

        assertEquals(FailureReason.TRANSPORT_PERMANENT, exception.getReason());
    }

    @Test
    void mapsMessagingExceptionToPermanent() throws Exception {
        MimeMessage message = mock(MimeMessage.class);
        when(mailSender.createMimeMessage()).thenReturn(message);
        doThrow(new MessagingException("protocol error")).when(message).setSubject(any(String.class));
        doThrow(new MessagingException("protocol error")).when(message).setSubject(any(String.class), any());

        MailTransportException exception =
                assertThrows(MailTransportException.class, () -> transport.send(composition));

        assertEquals(FailureReason.TRANSPORT_PERMANENT, exception.getReason());
    }

    @Test
    void mapsGenericMailExceptionToTransient() {
        MimeMessage message = mock(MimeMessage.class);
        when(mailSender.createMimeMessage()).thenReturn(message);
        doThrow(new MailException("unclassified") {
        }).when(mailSender).send(any(MimeMessage.class));

        MailTransportException exception =
                assertThrows(MailTransportException.class, () -> transport.send(composition));

        assertEquals(FailureReason.TRANSPORT_TRANSIENT, exception.getReason());
    }

    private static BodyPart findByContentId(final Object content, final String contentId) throws Exception {
        if (!(content instanceof Multipart multipart)) {
            return null;
        }
        for (int index = 0; index < multipart.getCount(); index++) {
            BodyPart part = multipart.getBodyPart(index);
            String[] ids = part.getHeader("Content-ID");
            if (ids != null && contentId.equals(ids[0])) {
                return part;
            }
            BodyPart nested = findByContentId(part.getContent(), contentId);
            if (nested != null) {
                return nested;
            }
        }
        return null;
    }
}
