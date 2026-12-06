package com.utn.socialnotifications.notifications.channels.mail.transport;

import com.utn.socialnotifications.notifications.channels.mail.core.MailComposition;

public interface MailTransport {

    void send(MailComposition composition);
}
