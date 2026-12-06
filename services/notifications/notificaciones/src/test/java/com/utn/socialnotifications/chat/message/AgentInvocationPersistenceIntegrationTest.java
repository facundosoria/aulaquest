package com.utn.socialnotifications.chat.message;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.AuthorType;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.model.ReplyType;
import com.utn.socialnotifications.chat.model.RetentionClass;
import com.utn.socialnotifications.chat.support.ChatFixtures;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.service.AgentResponseService;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@Transactional
class AgentInvocationPersistenceIntegrationTest {

    @Autowired
    private ChatMessageRepository messageRepository;

    @Autowired
    private ChatChannelRepository channelRepository;

    @Autowired
    private ChatChannelMemberRepository memberRepository;

    @Autowired
    private AgentResponseService agentResponseService;

    @Autowired
    private TransactionTemplate tx;

    @Test
    @DisplayName("DB Integration: Persists student prompt and agent response sharing invocation_id with retention_class AI")
    void persistInvocationUnitInDatabase() {
        UUID courseId = UUID.randomUUID();
        UUID channelId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        UUID agentId = UUID.randomUUID();
        UUID invocationId = UUID.randomUUID();
        Instant now = Instant.now();

        tx.executeWithoutResult(status -> {
            ChatChannel channel = ChatFixtures.courseChannel(channelId, "Grupo 1 - TPI", courseId);
            channelRepository.save(channel);

            ChatChannelMember studentMember = ChatFixtures.member(channelId, studentId);
            memberRepository.save(studentMember);

            ChatMessage prompt = ChatMessage.builder()
                    .id(UUID.randomUUID())
                    .channelId(channelId)
                    .author(studentId, AuthorRole.STUDENT)
                    .content("@agente ¿cuál es la diferencia entre clase y objeto?")
                    .moderationStatus(ModerationStatus.ALLOWED)
                    .retentionClass(RetentionClass.AI)
                    .invocationId(invocationId)
                    .createdAt(now)
                    .build();
            messageRepository.save(prompt);
        });

        ChatMessage agentReply = agentResponseService.persistResponse(
                channelId, agentId, "Una clase es un molde o plantilla, y un objeto es una instancia...",
                invocationId, null);

        assertNotNull(agentReply.getId());
        assertEquals(RetentionClass.AI, agentReply.getRetentionClass());
        assertEquals(AuthorRole.AGENT, agentReply.getAuthorRole());
        assertEquals(AuthorType.AGENT, agentReply.getAuthorType());
        assertEquals(invocationId, agentReply.getInvocationId());

        tx.executeWithoutResult(status -> {
            List<ChatMessage> unit = messageRepository.findAll().stream()
                    .filter(m -> invocationId.equals(m.getInvocationId()))
                    .toList();

            assertEquals(2, unit.size());
            assertTrue(unit.stream().allMatch(m -> m.getRetentionClass() == RetentionClass.AI));
            assertTrue(unit.stream().anyMatch(m -> m.getAuthorRole() == AuthorRole.STUDENT));
            assertTrue(unit.stream().anyMatch(m -> m.getAuthorRole() == AuthorRole.AGENT));
        });
    }
}
