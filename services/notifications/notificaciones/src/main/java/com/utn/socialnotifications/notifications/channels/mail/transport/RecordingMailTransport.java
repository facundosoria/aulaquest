package com.utn.socialnotifications.notifications.channels.mail.transport;

import com.utn.socialnotifications.notifications.channels.mail.core.MailComposition;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class RecordingMailTransport implements MailTransport {

    private final List<MailComposition> sent = Collections.synchronizedList(new ArrayList<>());

    @Override
    public void send(final MailComposition composition) {
        sent.add(composition);
    }

    public List<MailComposition> sent() {
        return List.copyOf(sent);
    }
}
