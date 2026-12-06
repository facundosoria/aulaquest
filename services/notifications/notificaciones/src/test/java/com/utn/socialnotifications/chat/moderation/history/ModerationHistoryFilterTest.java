package com.utn.socialnotifications.chat.moderation.history;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link ModerationHistoryFilter} (HU 3/20 - T01).
 */
@DisplayName("Moderation history filter (HU 3/20 - T01)")
class ModerationHistoryFilterTest {

    @Test
    @DisplayName("Accepts a filter with no criteria at all")
    void acceptsEmptyFilter() {
        final ModerationHistoryFilter filter = new ModerationHistoryFilter(null, null, null, null);

        assertThat(filter.hasCourse()).isFalse();
        assertThat(filter.hasUser()).isFalse();
        assertThat(filter.hasFrom()).isFalse();
        assertThat(filter.hasTo()).isFalse();
    }

    @Test
    @DisplayName("Accepts an open-ended range with only one bound")
    void acceptsHalfOpenRange() {
        final Instant from = Instant.parse("2026-10-01T00:00:00Z");

        assertThatCode(() -> new ModerationHistoryFilter(null, null, from, null))
                .doesNotThrowAnyException();
        assertThatCode(() -> new ModerationHistoryFilter(null, null, null, from))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Rejects a range whose start is after its end")
    void rejectsInvertedRange() {
        final Instant from = Instant.parse("2026-10-20T00:00:00Z");
        final Instant to = Instant.parse("2026-10-01T00:00:00Z");

        assertThatThrownBy(() -> new ModerationHistoryFilter(null, null, from, to))
                .isInstanceOf(InvalidChatRequestException.class)
                .hasMessageContaining("from");
    }

    @Test
    @DisplayName("Reports every criterion it carries")
    void reportsItsCriteria() {
        final ModerationHistoryFilter filter = new ModerationHistoryFilter(
                UUID.randomUUID(), UUID.randomUUID(),
                Instant.parse("2026-10-01T00:00:00Z"), Instant.parse("2026-10-20T00:00:00Z"));

        assertThat(filter.hasCourse()).isTrue();
        assertThat(filter.hasUser()).isTrue();
        assertThat(filter.hasFrom()).isTrue();
        assertThat(filter.hasTo()).isTrue();
    }
}
