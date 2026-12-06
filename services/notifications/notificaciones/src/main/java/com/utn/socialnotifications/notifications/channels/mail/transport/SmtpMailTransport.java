package com.utn.socialnotifications.notifications.channels.mail.transport;

import com.utn.socialnotifications.notifications.channels.mail.catalog.MailingProperties;
import com.utn.socialnotifications.notifications.channels.mail.core.MailComposition;
import com.utn.socialnotifications.notifications.channels.mail.entities.FailureReason;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import java.io.UnsupportedEncodingException;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

@Component
public class SmtpMailTransport implements MailTransport {

    /** Embedded images a template uses, as {@code <img src="cid:robot-happy">} for {@code mail/robot-happy.png}. */
    private static final Pattern INLINE_IMAGE = Pattern.compile("src=\"cid:([a-z0-9-]+)\"");

    private final JavaMailSender mailSender;
    private final MailingProperties properties;

    public SmtpMailTransport(final JavaMailSender sender, final MailingProperties mailingProperties) {
        this.mailSender = sender;
        this.properties = mailingProperties;
    }

    @Override
    public void send(final MailComposition composition) {
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            String fromAddress = composition.fromAddress() == null || composition.fromAddress().isBlank()
                    ? properties.from() : composition.fromAddress();
            if (composition.fromDisplayName() == null || composition.fromDisplayName().isBlank()) {
                helper.setFrom(fromAddress);
            } else {
                helper.setFrom(fromAddress, composition.fromDisplayName());
            }
            helper.setTo(composition.to());
            helper.setSubject(composition.subject());
            helper.setText(composition.html(), true);
            // Embedded instead of linked: mail clients fetch remote images from the public internet,
            // which cannot reach the platform. Only the images the HTML uses are attached.
            addInlineImages(helper, composition.html());
            mailSender.send(message);
        } catch (MailAuthenticationException | MessagingException | UnsupportedEncodingException exception) {
            throw new MailTransportException(FailureReason.TRANSPORT_PERMANENT, exception.getMessage(), exception);
        } catch (MailSendException exception) {
            throw new MailTransportException(FailureReason.TRANSPORT_TRANSIENT, exception.getMessage(), exception);
        } catch (MailException exception) {
            throw new MailTransportException(FailureReason.TRANSPORT_TRANSIENT, exception.getMessage(), exception);
        }
    }

    private static void addInlineImages(final MimeMessageHelper helper, final String html) throws MessagingException {
        Set<String> contentIds = new LinkedHashSet<>();
        Matcher matcher = INLINE_IMAGE.matcher(html);
        while (matcher.find()) {
            contentIds.add(matcher.group(1));
        }
        for (String contentId : contentIds) {
            ClassPathResource image = new ClassPathResource("mail/" + contentId + ".png");
            if (image.exists()) {
                helper.addInline(contentId, image, "image/png");
            }
        }
    }
}
