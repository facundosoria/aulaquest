package com.utn.socialnotifications.chat.teacher.broadcast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;

/** A teacher's broadcast batch answers the same for 24 hours, then may be sent again. */
class JpaBroadcastIdempotencyStoreTest {

    private static final Instant NOW = Instant.parse("2026-10-30T12:00:00Z");

    private final TeacherBroadcastBatchRepository repository = mock(TeacherBroadcastBatchRepository.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final JpaBroadcastIdempotencyStore store = new JpaBroadcastIdempotencyStore(repository, mapper,
            Clock.fixed(NOW, ZoneOffset.UTC));

    private final UUID teacher = UUID.randomUUID();
    private final BroadcastBatchResponse response = new BroadcastBatchResponse("b-1", 2, 2, 0, List.of());

    @Test
    void findsAStoredAnswerWhileItIsValid() throws JsonProcessingException {
        when(repository.findByTeacherIdAndBatchId(teacher, "b-1")).thenReturn(Optional.of(row(
                mapper.writeValueAsString(response), NOW.plusSeconds(60))));

        assertThat(store.find(teacher, "b-1")).contains(response);
    }

    @Test
    void anExpiredAnswerIsForgotten() throws JsonProcessingException {
        when(repository.findByTeacherIdAndBatchId(teacher, "b-1")).thenReturn(Optional.of(row(
                mapper.writeValueAsString(response), NOW.minusSeconds(1))));

        assertThat(store.find(teacher, "b-1")).isEmpty();
    }

    @Test
    void anUnreadableAnswerIsForgotten() {
        when(repository.findByTeacherIdAndBatchId(teacher, "b-1"))
                .thenReturn(Optional.of(row("{not json", NOW.plusSeconds(60))));

        assertThat(store.find(teacher, "b-1")).isEmpty();
    }

    @Test
    void savesANewAnswerForADay() {
        when(repository.findByTeacherIdAndBatchId(teacher, "b-1")).thenReturn(Optional.empty());

        store.save(teacher, "b-1", response);

        final ArgumentCaptor<TeacherBroadcastBatch> saved = ArgumentCaptor.forClass(TeacherBroadcastBatch.class);
        verify(repository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().isValidAt(NOW.plus(JpaBroadcastIdempotencyStore.TTL).minusSeconds(1))).isTrue();
        assertThat(saved.getValue().isValidAt(NOW.plus(JpaBroadcastIdempotencyStore.TTL))).isFalse();
        assertThat(saved.getValue().getResponseJson()).contains("\"batch_id\":\"b-1\"");
    }

    @Test
    void aValidAnswerIsNotReplaced() {
        when(repository.findByTeacherIdAndBatchId(teacher, "b-1"))
                .thenReturn(Optional.of(row("{}", NOW.plusSeconds(60))));

        store.save(teacher, "b-1", response);

        verify(repository, never()).saveAndFlush(any());
        verify(repository, never()).delete(any());
    }

    @Test
    void anExpiredAnswerIsReplaced() {
        final TeacherBroadcastBatch old = row("{}", NOW.minusSeconds(1));
        when(repository.findByTeacherIdAndBatchId(teacher, "b-1")).thenReturn(Optional.of(old));

        store.save(teacher, "b-1", response);

        verify(repository).delete(old);
        verify(repository).flush();
        verify(repository).saveAndFlush(any());
    }

    @Test
    void aConcurrentSaveIsTolerated() {
        when(repository.findByTeacherIdAndBatchId(teacher, "b-1")).thenReturn(Optional.empty());
        when(repository.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("dup"));

        store.save(teacher, "b-1", response);

        verify(repository).saveAndFlush(any());
    }

    @Test
    void anAnswerThatCannotBeWrittenIsNotStored() throws JsonProcessingException {
        final ObjectMapper broken = mock(ObjectMapper.class);
        when(broken.writeValueAsString(any())).thenThrow(new JsonProcessingException("no") { });

        new JpaBroadcastIdempotencyStore(repository, broken, Clock.fixed(NOW, ZoneOffset.UTC))
                .save(teacher, "b-1", response);

        verify(repository, never()).findByTeacherIdAndBatchId(any(), any());
        verify(repository, never()).saveAndFlush(any());
    }

    private TeacherBroadcastBatch row(final String json, final Instant expiry) {
        return new TeacherBroadcastBatch(UUID.randomUUID(), teacher, "b-1", json, NOW.minusSeconds(3600), expiry);
    }
}
