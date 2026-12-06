package com.utn.socialnotifications.notifications.useraccount;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Bind codes and OAuth states: stored hashed, valid until used or expired. */
class OneTimeSecretsTest {

    private static final Instant EXPIRY = Instant.parse("2026-10-30T12:10:00Z");

    @Test
    void aBindCodeKeepsItsOwnerHashAndExpiry() {
        final UUID id = UUID.randomUUID();
        final UUID user = UUID.randomUUID();

        final UserExternalBindCode code = new UserExternalBindCode(id, user, "hash", EXPIRY);

        assertThat(code.getId()).isEqualTo(id);
        assertThat(code.getUserId()).isEqualTo(user);
        assertThat(code.getCodeHash()).isEqualTo("hash");
        assertThat(code.getExpiresAt()).isEqualTo(EXPIRY);
        assertThat(code.isUsable(EXPIRY.minusSeconds(1))).isTrue();
        code.markUsed(EXPIRY.minusSeconds(1));
        assertThat(code.getUsedAt()).isEqualTo(EXPIRY.minusSeconds(1));
        assertThat(code.isUsable(EXPIRY.minusSeconds(1))).isFalse();
    }

    @Test
    void anOauthStateKeepsItsOwnerHashAndExpiry() {
        final UUID user = UUID.randomUUID();

        final UserDiscordOauth state = new UserDiscordOauth(UUID.randomUUID(), user, "state-hash", EXPIRY);

        assertThat(state.getUserId()).isEqualTo(user);
        assertThat(state.getStateHash()).isEqualTo("state-hash");
        assertThat(state.getExpiresAt()).isEqualTo(EXPIRY);
        assertThat(state.isUsable(EXPIRY.plusSeconds(1))).isFalse();
    }
}
