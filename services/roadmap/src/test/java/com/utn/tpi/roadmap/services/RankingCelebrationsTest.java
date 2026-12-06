package com.utn.tpi.roadmap.services;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.entities.StudentGlobalAvatarEntity;
import com.utn.tpi.roadmap.models.RankingEntry;
import com.utn.tpi.roadmap.models.RankingZone;
import com.utn.tpi.roadmap.repositories.StudentGlobalAvatarRepository;
import com.utn.tpi.roadmap.services.RankingCelebrations.Celebration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Extracción acotada de la celebración pública desde la configuración privada del avatar. */
class RankingCelebrationsTest {
    /** Repositorio de configuraciones globales. */
    private final StudentGlobalAvatarRepository avatars = mock(StudentGlobalAvatarRepository.class);
    /** Servicio con parser JSON real. */
    private final RankingCelebrations celebrations = new RankingCelebrations(avatars, new ObjectMapper());

    @Test
    void queriesOnlyPodiumStudentsAndIncludesTies() {
        UUID first = UUID.randomUUID();
        UUID tied = UUID.randomUUID();
        UUID fourth = UUID.randomUUID();
        when(avatars.findAllByStudentIdIn(List.of(first, tied))).thenReturn(List.of(
                avatar(first, "{\"dance_id\":\"thriller\",\"privateField\":\"never-published\"}"),
                avatar(tied, "{\"danceId\":\"breakdance\"}")));

        Map<UUID, Celebration> result = celebrations.of(List.of(entry(first, 1), entry(tied, 1), entry(fourth, 4)));

        assertEquals("thriller", result.get(first).dance());
        assertEquals("breakdance", result.get(tied).dance());
        assertEquals(2, result.size());
        verify(avatars).findAllByStudentIdIn(List.of(first, tied));
    }

    @Test
    void publishesOnlyTheAllowedLookFromEitherWireKey() {
        UUID id = UUID.randomUUID();
        when(avatars.findAllByStudentIdIn(List.of(id))).thenReturn(List.of(avatar(id, "{"
                + "\"characterClass\":\"Mage\",\"hair_color\":\"#c0ffee\",\"showCape\":false,"
                + "\"topStyle\":\"Jersey_Belgrano\",\"pet\":\"dragon\",\"nickname\":\"Ana Torres\","
                + "\"headItem\":\"../../etc/passwd\",\"hairStyle\":\"long hair with spaces\","
                + "\"shoesStyle\":{\"nested\":true},\"danceId\":\"salsa\"}")));

        Celebration celebration = celebrations.of(List.of(entry(id, 2))).get(id);

        assertEquals("salsa", celebration.dance());
        assertEquals(Map.of("character_class", "Mage", "hair_color", "#c0ffee", "show_cape", false,
                "top_style", "Jersey_Belgrano"), celebration.look());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}", "null", "[]", "broken", "", "{\"danceId\":\"../../private\"}",
            "{\"danceId\":\"twerk\"}", "{\"dance_id\":\"twerk\"}"
    })
    void unknownOrCorruptAvatarUsesDefault(String json) {
        UUID id = UUID.randomUUID();
        when(avatars.findAllByStudentIdIn(List.of(id))).thenReturn(List.of(avatar(id, json)));

        Celebration celebration = celebrations.of(List.of(entry(id, 1))).get(id);
        assertEquals("samba", celebration.dance());
        assertEquals(Map.of(), celebration.look());
    }

    @Test
    void podiumWithoutSavedAvatarGetsTheDefault() {
        UUID id = UUID.randomUUID();
        when(avatars.findAllByStudentIdIn(List.of(id))).thenReturn(List.of());

        assertEquals(new Celebration("samba", Map.of()), celebrations.of(List.of(entry(id, 3))).get(id));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "samba", "thriller", "breakdance", "thriller-3", "thriller-4", "salsa", "swing",
            "headspin", "breakdance-ending", "chapa-giratoria", "taunt", "pain-gesture", "guitar", "strut",
            "fishing", "shooting", "goalkeeper-kick", "soccer-header", "hit-backwards", "flip-kick",
            "six-seven", "belgrano-pirata"})
    void publishesEveryKnownEmoteFromEitherWireKey(String emote) {
        UUID id = UUID.randomUUID();
        for (String key : List.of("danceId", "dance_id")) {
            String json = new ObjectMapper().createObjectNode().put(key, emote)
                    .put("privateField", "never-published").toString();
            when(avatars.findAllByStudentIdIn(List.of(id))).thenReturn(List.of(avatar(id, json)));
            assertEquals(new Celebration(emote, Map.of()), celebrations.of(List.of(entry(id, 1))).get(id));
        }
    }

    @Test
    void emptyRankingDoesNotReadAvatars() {
        assertEquals(Map.of(), celebrations.of(List.of()));
        verifyNoInteractions(avatars);
    }

    private static RankingEntry entry(UUID id, int position) {
        return new RankingEntry(id, 100, null, new RankingEntry.Tiebreak(0, 0, 0, null),
                new RankingEntry.Standing(position, 90, RankingZone.NONE));
    }

    private static StudentGlobalAvatarEntity avatar(UUID id, String json) {
        return StudentGlobalAvatarEntity.builder().studentId(id).avatar(json).updatedAt(Instant.now()).build();
    }
}
