package com.utn.socialnotifications.chat.mute;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.mute.repository.ChatChannelMuteRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import com.utn.socialnotifications.chat.support.ChatFixtures;
import com.utn.socialnotifications.support.Organizations;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/**
 * HTTP behaviour of silencing a channel (HU3/17, HU-16 / T02).
 *
 * <p>The caller is always the gateway header, never the body, and the call is idempotent: asking
 * twice for the same state is the same as asking once.</p>
 */
@SpringBootTest
@Transactional
@DisplayName("HU3/17 & HU-16 / T02 — Mute endpoint")
class ChatChannelMuteHttpTest {

    /** Endpoint under test, with the channel id to interpolate. */
    private static final String MUTE_URL = "/api/notifications/chat/channels/%s/mute";

    private final UUID ana = UUID.randomUUID();
    private final UUID bruno = UUID.randomUUID();
    private final UUID outsider = UUID.randomUUID();

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ChatChannelRepository channelRepository;

    @Autowired
    private ChatChannelMemberRepository memberRepository;

    @Autowired
    private ChatChannelMuteRepository muteRepository;

    private MockMvc mockMvc;

    private UUID channelId;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
        channelId = UUID.randomUUID();
        final ChatChannel channel = ChatFixtures.channel(channelId, "mute-test");
        channelRepository.saveAndFlush(channel);
        memberRepository.saveAndFlush(ChatFixtures.member(channelId, ana));
        memberRepository.saveAndFlush(ChatFixtures.member(channelId, bruno));
    }

    @Test
    @DisplayName("A member silences a channel and the preference is stored")
    void aMemberSilencesAChannelAndThePreferenceIsStored() throws Exception {
        mockMvc.perform(put(MUTE_URL.formatted(channelId))
                        .header(IdentityHeaders.USER_ID, ana).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"muted\":true}"))
                .andExpect(status().isOk())
                // The service serializes in SNAKE_CASE, so the field travels as channel_id.
                .andExpect(jsonPath("$.channel_id").value(channelId.toString()))
                .andExpect(jsonPath("$.muted").value(true));

        assertThat(muteRepository.findMutedChannelIds(ana)).containsExactly(channelId);
    }

    @Test
    @DisplayName("Silencing an already silenced channel does not fail")
    void silencingAnAlreadySilencedChannelDoesNotFail() throws Exception {
        for (int attempt = 0; attempt < 2; attempt++) {
            mockMvc.perform(put(MUTE_URL.formatted(channelId))
                            .header(IdentityHeaders.USER_ID, ana).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"muted\":true}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.muted").value(true));
        }

        assertThat(muteRepository.findByUserId(ana)).hasSize(1);
    }

    @Test
    @DisplayName("Reactivating the channel brings the notifications back")
    void reactivatingTheChannelBringsTheNotificationsBack() throws Exception {
        mockMvc.perform(put(MUTE_URL.formatted(channelId))
                        .header(IdentityHeaders.USER_ID, ana).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"muted\":true}"))
                .andExpect(status().isOk());

        mockMvc.perform(put(MUTE_URL.formatted(channelId))
                        .header(IdentityHeaders.USER_ID, ana).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"muted\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.muted").value(false));

        assertThat(muteRepository.findMutedChannelIds(ana)).isEmpty();
        assertThat(muteRepository.findByUserId(ana)).hasSize(1);
    }

    @Test
    @DisplayName("Silencing does not reach the other members")
    void silencingDoesNotReachTheOtherMembers() throws Exception {
        mockMvc.perform(put(MUTE_URL.formatted(channelId))
                        .header(IdentityHeaders.USER_ID, ana).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"muted\":true}"))
                .andExpect(status().isOk());

        assertThat(muteRepository.findMutedChannelIds(bruno)).isEmpty();
    }

    @Test
    @DisplayName("Somebody who is not a member is refused and stores nothing")
    void somebodyWhoIsNotAMemberIsRefusedAndStoresNothing() throws Exception {
        mockMvc.perform(put(MUTE_URL.formatted(channelId))
                        .header(IdentityHeaders.USER_ID, outsider).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"muted\":true}"))
                .andExpect(status().isForbidden());

        assertThat(muteRepository.findByUserId(outsider)).isEmpty();
    }

    @Test
    @DisplayName("An unknown channel is not found")
    void anUnknownChannelIsNotFound() throws Exception {
        mockMvc.perform(put(MUTE_URL.formatted(UUID.randomUUID()))
                        .header(IdentityHeaders.USER_ID, ana).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"muted\":true}"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("A body without the flag is rejected")
    void aBodyWithoutTheFlagIsRejected() throws Exception {
        mockMvc.perform(put(MUTE_URL.formatted(channelId))
                        .header(IdentityHeaders.USER_ID, ana).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        assertThat(muteRepository.findByUserId(ana)).isEmpty();
    }

    @Test
    @DisplayName("The caller comes from the header, so a user id in the body changes nothing")
    void theCallerComesFromTheHeaderSoAUserIdInTheBodyChangesNothing() throws Exception {
        mockMvc.perform(put(MUTE_URL.formatted(channelId))
                        .header(IdentityHeaders.USER_ID, ana).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"muted\":true,\"userId\":\"" + bruno + "\"}"))
                .andExpect(status().isOk());

        assertThat(muteRepository.findMutedChannelIds(ana)).containsExactly(channelId);
        assertThat(muteRepository.findMutedChannelIds(bruno)).isEmpty();
    }

    @Test
    @DisplayName("DELETE /channels/{channelId}/mute unmutes the channel and responds 204")
    void deleteMuteUnmutesChannelAndResponds204() throws Exception {
        mockMvc.perform(put(MUTE_URL.formatted(channelId))
                        .header(IdentityHeaders.USER_ID, ana).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"muted\":true}"))
                .andExpect(status().isOk());

        mockMvc.perform(delete(MUTE_URL.formatted(channelId))
                        .header(IdentityHeaders.USER_ID, ana).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString()))
                .andExpect(status().isNoContent());

        assertThat(muteRepository.findMutedChannelIds(ana)).isEmpty();
    }

    @Test
    @DisplayName("DELETE /channels/{channelId}/mute by non-member responds 403 Forbidden")
    void deleteMuteByNonMemberResponds403Forbidden() throws Exception {
        mockMvc.perform(delete(MUTE_URL.formatted(channelId))
                        .header(IdentityHeaders.USER_ID, outsider).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString()))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("DELETE /channels/{channelId}/mute for unknown channel responds 404 Not Found")
    void deleteMuteForUnknownChannelResponds404() throws Exception {
        mockMvc.perform(delete(MUTE_URL.formatted(UUID.randomUUID()))
                        .header(IdentityHeaders.USER_ID, ana).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString()))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("GET /mutes returns list of muted channels for the caller")
    void getMutesReturnsListOfMutedChannels() throws Exception {
        mockMvc.perform(get("/api/notifications/chat/mutes")
                        .header(IdentityHeaders.USER_ID, ana).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$.length()").value(0));

        mockMvc.perform(put(MUTE_URL.formatted(channelId))
                        .header(IdentityHeaders.USER_ID, ana).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"muted\":true}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/notifications/chat/mutes")
                        .header(IdentityHeaders.USER_ID, ana).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0]").value(channelId.toString()));

        mockMvc.perform(get("/api/notifications/chat/channels/mutes")
                        .header(IdentityHeaders.USER_ID, ana).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0]").value(channelId.toString()));
    }

    @Test
    @DisplayName("PUT and DELETE on /mutes/{channelId} alias endpoints work idempotently")
    void aliasesMuteAndUnmuteWorkIdempotently() throws Exception {
        mockMvc.perform(put("/api/notifications/chat/mutes/" + channelId)
                        .header(IdentityHeaders.USER_ID, ana).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"muted\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.muted").value(true));

        assertThat(muteRepository.findMutedChannelIds(ana)).containsExactly(channelId);

        mockMvc.perform(delete("/api/notifications/chat/mutes/" + channelId)
                        .header(IdentityHeaders.USER_ID, ana).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString()))
                .andExpect(status().isNoContent());

        assertThat(muteRepository.findMutedChannelIds(ana)).isEmpty();
    }
}
