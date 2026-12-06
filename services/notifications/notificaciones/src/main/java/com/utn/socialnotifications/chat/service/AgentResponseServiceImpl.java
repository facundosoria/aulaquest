package com.utn.socialnotifications.chat.service;

import com.utn.socialnotifications.chat.message.SendMessageUseCase;
import com.utn.socialnotifications.chat.model.ChatMessage;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Implementation of {@link AgentResponseService}. Delegates to the single send path so the generated
 * answer is validated, stored through {@code MessageWriter} and announced by the same fan-outs as any
 * other message.
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "checkstyle:DesignForExtension"})
public class AgentResponseServiceImpl implements AgentResponseService {

    /** The only way a message may enter a channel. */
    private final SendMessageUseCase sendMessages;

    /**
     * Creates the service.
     *
     * @param sendMessageUseCase the send path.
     */
    public AgentResponseServiceImpl(final SendMessageUseCase sendMessageUseCase) {
        this.sendMessages = Objects.requireNonNull(sendMessageUseCase, "sendMessageUseCase must not be null");
    }

    @Override
    @Transactional
    public ChatMessage persistResponse(final UUID channelId, final UUID agentAuthorId,
                                       final String content, final UUID invocationId,
                                       final UUID parentMessageId) {
        Objects.requireNonNull(channelId, "channelId must not be null");
        Objects.requireNonNull(agentAuthorId, "agentAuthorId must not be null");
        Objects.requireNonNull(content, "content must not be null");
        Objects.requireNonNull(invocationId, "invocationId must not be null");
        return sendMessages.postAgentReply(channelId, parentMessageId, invocationId, content, List.of(), agentAuthorId);
    }
}
