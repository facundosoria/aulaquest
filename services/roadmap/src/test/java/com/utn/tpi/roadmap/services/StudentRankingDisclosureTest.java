package com.utn.tpi.roadmap.services;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.utn.tpi.roadmap.common.web.ApiEnvelope;
import com.utn.tpi.roadmap.dtos.RankingDtos.DisclosedStudentRankingView;
import com.utn.tpi.roadmap.dtos.RankingDtos.StudentCutoff;
import com.utn.tpi.roadmap.dtos.RankingDtos.StudentCutoffs;
import com.utn.tpi.roadmap.dtos.RankingDtos.CutoffScore;
import com.utn.tpi.roadmap.dtos.RankingDtos.RankingRow;
import com.utn.tpi.roadmap.dtos.RankingDtos.RowProfile;
import com.utn.tpi.roadmap.dtos.RankingDtos.RowStats;
import com.utn.tpi.roadmap.dtos.RankingDtos.StudentRankingView;
import com.utn.tpi.roadmap.dtos.RankingSettings.RankingField;
import com.utn.tpi.roadmap.dtos.RankingSettings;
import com.utn.tpi.roadmap.models.RankingEntry.Standing;
import com.utn.tpi.roadmap.models.RankingOrder;
import com.utn.tpi.roadmap.models.RankingTiebreakCriterion;
import com.utn.tpi.roadmap.models.RankingVisibility;
import com.utn.tpi.roadmap.models.RankingZone;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StudentRankingDisclosureTest {
    @Test
    void readsAndWritesBothHiddenFieldListsInSnakeCase() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        String request = "{\"visibility\":\"FULL\",\"order\":\"XP\","
                + "\"compact_hidden_fields\":[\"NAME\"],\"full_hidden_fields\":[\"XP\"]}";

        RankingSettings settings = mapper.readValue(request, RankingSettings.class);
        assertEquals(Set.of(RankingField.NAME), settings.compactHiddenFields());
        assertEquals(Set.of(RankingField.XP), settings.fullHiddenFields());
        JsonNode response = mapper.readTree(mapper.writeValueAsString(settings));
        assertEquals("NAME", response.path("compact_hidden_fields").get(0).asText());
        assertEquals("XP", response.path("full_hidden_fields").get(0).asText());
    }

    @Test
    void removesPeerFieldsFromAllStudentListsButKeepsOwnRow() throws Exception {
        UUID ownId = UUID.randomUUID();
        UUID peerId = UUID.randomUUID();
        RowStats stats = new RowStats(4, 20, 3, 2, 9, 75, 3, 4, null, null, null, null);
        RankingRow own = new RankingRow(ownId, null, 400, new Standing(2, 50, RankingZone.NONE), stats,
                new RowProfile("Ana", "Propia", null, null));
        RankingRow peer = new RankingRow(peerId, null, 900, new Standing(1, 100, RankingZone.P90), stats,
                new RowProfile("Dato", "Privado", null, null));
        StudentRankingView view = new StudentRankingView(own, List.of(peer), List.of(peer),
                new StudentCutoffs(null, new StudentCutoff(2, RankingZone.P10, 900L, new CutoffScore(80.0))),
                List.of(peer, own), 2, null, null, List.of(), RankingOrder.XP, null, null, null,
                RankingVisibility.COMPACT, null);
        ObjectMapper mapper = new ObjectMapper();
        var result = new StudentRankingDisclosure(mapper).disclose(view,
                Set.of(RankingField.NAME, RankingField.LEVEL, RankingField.XP, RankingField.BADGES,
                        RankingField.PERCENTILE, RankingField.STATE));

        assertTrue(result instanceof DisclosedStudentRankingView);
        JsonNode json = mapper.valueToTree(((DisclosedStudentRankingView) result).json());
        JsonNode hiddenPeer = json.path("list").get(0);
        assertFalse(hiddenPeer.has("profile"));
        assertFalse(hiddenPeer.has("student_id"));
        assertFalse(hiddenPeer.has("xp_total"));
        assertFalse(hiddenPeer.has("zone"));
        assertFalse(hiddenPeer.has("percentile"));
        assertFalse(hiddenPeer.path("stats").has("level"));
        assertFalse(hiddenPeer.path("stats").has("level_progress_pct"));
        assertEquals(20, json.path("me").path("stats").path("level_progress_pct").intValue());
        assertFalse(hiddenPeer.path("stats").has("badges"));
        assertFalse(hiddenPeer.path("stats").has("mandatory_passed_pct"));
        assertFalse(json.path("top3").get(0).has("xp_total"));
        assertFalse(json.path("bottom3").get(0).has("xp_total"));
        assertFalse(json.path("cutoffs").path("p10").has("xp_total"));
        assertFalse(json.path("cutoffs").path("p10").path("stats").has("avg_score"));
        assertEquals(400, json.path("list").get(1).path("xp_total").asInt());
        assertEquals("Ana", json.path("me").path("profile").path("first_names").asText());
        String serialized = mapper.writeValueAsString(result);
        assertEquals("STUDENT", mapper.readTree(serialized).path("role").asText());
        assertFalse(serialized.contains("Dato"));
        assertFalse(serialized.contains(peerId.toString()));
        assertTrue(serialized.contains("hidden_fields"));
        String httpBody = new tools.jackson.databind.json.JsonMapper().writeValueAsString(ApiEnvelope.ok(result));
        assertTrue(httpBody.contains("\"role\":\"STUDENT\""));
        assertTrue(httpBody.contains("\"hidden_fields\""));
        assertFalse(httpBody.contains("\"containerNode\""));
        assertFalse(httpBody.contains("Dato"));
    }

    @Test
    void keepsSeparateVisibilitySettingsForCompactAndFull() {
        RankingSettings settings = new RankingSettings(RankingVisibility.COMPACT, RankingOrder.XP,
                Set.of(RankingField.NAME), Set.of(RankingField.XP));
        assertEquals(Set.of(RankingField.NAME), settings.hiddenFieldsFor(RankingVisibility.COMPACT));
        assertEquals(Set.of(RankingField.XP), settings.hiddenFieldsFor(RankingVisibility.FULL));
    }

    /**
     * Lista blanca: a los compañeros solo les llega lo que el profesor dejó
     * visible; lo que no está en la lista no sale aunque el DTO lo traiga.
     */
    @Nested
    @DisplayName("lista blanca de campos de los compañeros")
    class AllowList {

        private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

        private final UUID ownId = UUID.randomUUID();

        private final UUID peerId = UUID.randomUUID();

        private final Instant reachedAt = Instant.parse("2026-10-20T14:03:27Z");

        private RowStats stats(RankingTiebreakCriterion tiebreak) {
            return new RowStats(4, 20, 3, 2, 9, 75, 3, 4, tiebreak, 81.5, reachedAt, null);
        }

        private RankingRow own() {
            return new RankingRow(ownId, null, 400, new Standing(2, 50, RankingZone.NONE),
                    stats(RankingTiebreakCriterion.COMPLETED_EXERCISES), new RowProfile("Ana", "Propia", null, null));
        }

        private RankingRow peer(RankingTiebreakCriterion tiebreak) {
            return new RankingRow(peerId, null, 900, new Standing(1, 100, RankingZone.P90), stats(tiebreak),
                    new RowProfile("Beto", "Ajeno", "404909", "https://avatars/beto.png"))
                    .withCelebration("samba", Map.of("character_class", "Mage"));
        }

        private JsonNode disclose(RankingRow peer, Set<RankingField> hidden) {
            return disclose(peer, hidden, RankingVisibility.COMPACT);
        }

        private JsonNode disclose(RankingRow peer, Set<RankingField> hidden, RankingVisibility visibility) {
            StudentRankingView view = new StudentRankingView(own(), List.of(peer, own()), List.of(),
                    new StudentCutoffs(new StudentCutoff(1, RankingZone.P90, 900L, new CutoffScore(81.5)), null),
                    List.of(peer, own()), 12, null, null, List.of(), RankingOrder.XP, null, null, null,
                    visibility, null);
            return mapper.valueToTree(
                    ((DisclosedStudentRankingView) new StudentRankingDisclosure(mapper).disclose(view, hidden)).json());
        }

        private JsonNode peerRow(JsonNode json) {
            return json.path("list").get(0);
        }

        @Test
        @DisplayName("sin campos ocultos devuelve la vista tal cual, sin copiarla")
        void nothingHiddenKeepsTheView() {
            StudentRankingView view = new StudentRankingView(own(), List.of(), List.of(), null, List.of(own()), 1,
                    null, null, List.of(), RankingOrder.XP, null, null, null, RankingVisibility.FULL, null);

            assertSame(view, new StudentRankingDisclosure(mapper).disclose(view, Set.of()));
            assertSame(view, new StudentRankingDisclosure(mapper).disclose(view, null));
        }

        @Test
        @DisplayName("ocultar el estado también oculta los ejercicios completados")
        void stateHidesCompletedExercises() {
            JsonNode row = peerRow(disclose(peer(null), Set.of(RankingField.STATE)));

            assertFalse(row.path("stats").has("completed_exercises"));
            assertFalse(row.path("stats").has("lost_lives"));
            assertFalse(row.path("stats").has("mandatory_passed"));
            assertFalse(row.path("stats").has("mandatory_total"));
            assertFalse(row.has("zone"));
            assertEquals(900, row.path("xp_total").asInt());
            assertEquals(4, row.path("stats").path("level").asInt());
        }

        @Test
        @DisplayName("un campo que no está en la lista no llega a los compañeros")
        void fieldsOutsideTheListAreDropped() {
            RankingRow peer = peer(null).withDisplayPosition(2).withMarks(RankingZone.P90, true);
            JsonNode row = peerRow(disclose(peer, Set.of(RankingField.LEVEL)));

            assertFalse(row.has("cut"));
            assertFalse(row.has("gap_before"));
            assertEquals(1, row.path("position").asInt());
            assertEquals(2, row.path("display_position").asInt());
            assertFalse(row.has("student_id"));
        }

        @Test
        @DisplayName("ocultar el nombre retira la identidad y conserva la apariencia 3D del podio")
        void nameHidesIdentity() {
            JsonNode row = peerRow(disclose(peer(null), Set.of()));

            assertFalse(row.has("student_id"));
            assertFalse(row.has("profile"));
            assertFalse(row.has("celebration_dance"));
            assertEquals("Mage", row.path("celebration_avatar").path("character_class").asText());
            assertEquals("Estudiante #01", row.path("pseudonym").asText());
            assertEquals(900, row.path("xp_total").asInt());
            assertEquals(100, row.path("percentile").asInt());
        }

        @Test
        void fullViewKeepsPeerIdentityWithOlderSettings() {
            JsonNode row = peerRow(disclose(peer(null), Set.of(RankingField.NAME, RankingField.XP),
                    RankingVisibility.FULL));

            assertEquals(peerId.toString(), row.path("student_id").asText());
            assertEquals("Beto", row.path("profile").path("first_names").asText());
            assertEquals("https://avatars/beto.png", row.path("profile").path("avatar_url").asText());
            assertFalse(row.has("xp_total"));
        }

        @Test
        @DisplayName("ocultar el puntaje saca el XP, la nota y cuándo lo alcanzó, también del corte")
        void scoreHidesXpAndGrade() {
            JsonNode json = disclose(peer(null), Set.of(RankingField.XP));
            JsonNode row = peerRow(json);

            assertFalse(row.has("xp_total"));
            assertFalse(row.path("stats").has("avg_score"));
            assertFalse(row.path("stats").has("xp_reached_at"));
            assertEquals(3, row.path("stats").path("badges").asInt());
            assertFalse(json.path("cutoffs").path("p90").has("xp_total"));
            assertFalse(json.path("cutoffs").path("p90").path("stats").has("avg_score"));
            assertEquals(1, json.path("cutoffs").path("p90").path("position").asInt());
        }

        @Test
        @DisplayName("el estado saca la zona del corte pero deja su puesto")
        void stateHidesTheCutoffZone() {
            JsonNode cutoff = disclose(peer(null), Set.of(RankingField.STATE)).path("cutoffs").path("p90");

            assertFalse(cutoff.has("zone"));
            assertEquals(1, cutoff.path("position").asInt());
            assertEquals(900, cutoff.path("xp_total").asInt());
        }

        @Test
        @DisplayName("el criterio de desempate se oculta junto con el dato que revela")
        void tiebreakFollowsTheDataItReveals() {
            assertFalse(peerRow(disclose(peer(RankingTiebreakCriterion.BADGES), Set.of(RankingField.BADGES)))
                    .path("stats").has("tiebreak"));
            assertFalse(peerRow(disclose(peer(RankingTiebreakCriterion.REACHED_FIRST), Set.of(RankingField.XP)))
                    .path("stats").has("tiebreak"));
            assertFalse(peerRow(disclose(peer(RankingTiebreakCriterion.LOST_LIVES), Set.of(RankingField.STATE)))
                    .path("stats").has("tiebreak"));
            assertEquals("reached_first", peerRow(disclose(peer(RankingTiebreakCriterion.REACHED_FIRST),
                    Set.of(RankingField.BADGES))).path("stats").path("tiebreak").asText());
        }

        @Test
        @DisplayName("un empate compartido no revela nada y se muestra igual")
        void sharedTiebreakIsAlwaysShown() {
            JsonNode row = peerRow(disclose(peer(RankingTiebreakCriterion.SHARED),
                    Set.of(RankingField.NAME, RankingField.LEVEL, RankingField.XP, RankingField.BADGES,
                            RankingField.PERCENTILE, RankingField.STATE)));

            assertEquals("shared", row.path("stats").path("tiebreak").asText());
            assertEquals(1, row.path("stats").size());
        }

        @Test
        @DisplayName("la fila propia conserva todos sus datos aunque se oculte todo")
        void ownRowKeepsEverything() {
            JsonNode json = disclose(peer(null), Set.of(RankingField.NAME, RankingField.LEVEL, RankingField.XP,
                    RankingField.BADGES, RankingField.PERCENTILE, RankingField.STATE));
            JsonNode ownInList = json.path("list").get(1);

            assertEquals(ownId.toString(), ownInList.path("student_id").asText());
            assertEquals(9, ownInList.path("stats").path("completed_exercises").asInt());
            assertEquals("completed_exercises", ownInList.path("stats").path("tiebreak").asText());
            assertEquals(81.5, ownInList.path("stats").path("avg_score").asDouble());
            assertEquals(9, json.path("me").path("stats").path("completed_exercises").asInt());
        }
    }
}
