package com.utn.socialnotifications.chat.directory;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.serializer.JdkSerializationRedisSerializer;

/**
 * The directory answers are cached in Redis with the default JDK serializer
 * ({@code spring.cache.type=redis}), so every cached type must be serializable:
 * otherwise the recipient check of a multi-organization notification fails and the
 * event is retried forever.
 */
class DirectoryCacheSerializationTest {

    private final JdkSerializationRedisSerializer serializer = new JdkSerializationRedisSerializer();

    @Test
    void cachesTheByIdsAnswer() {
        List<DirectoryBatchEntry> entries = List.of(
                new DirectoryBatchEntry(UUID.randomUUID(), true, "Ana", "Uba", "STUDENT", "ACTIVE"),
                new DirectoryBatchEntry(UUID.randomUUID(), false, null, null, null, null));

        assertThat(serializer.deserialize(serializer.serialize(entries))).isEqualTo(entries);
    }

    @Test
    void cachesTheLookupAnswer() {
        DirectoryLookup lookup = new DirectoryLookup(UUID.randomUUID(), "STUDENT", "ACTIVE", "Ana", "Uba", "Ana Uba");

        assertThat(serializer.deserialize(serializer.serialize(lookup))).isEqualTo(lookup);
    }

    @Test
    void cachesTheSearchAnswer() {
        DirectorySearchPage page = new DirectorySearchPage(List.of(new DirectoryEntry(UUID.randomUUID(), "Ana", "Uba",
                "Ana Uba", "1001", "usuario176@example.com", "STUDENT", "ACTIVE")), 0, 20, 1, 1);

        assertThat(serializer.deserialize(serializer.serialize(page))).isEqualTo(page);
    }
}
