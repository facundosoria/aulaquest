package com.utn.tpi.roadmap.services;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.utn.tpi.roadmap.dtos.RankingDtos.DisclosedStudentRankingView;
import com.utn.tpi.roadmap.dtos.RankingDtos.RankingView;
import com.utn.tpi.roadmap.dtos.RankingDtos.StudentRankingView;
import com.utn.tpi.roadmap.dtos.RankingSettings.RankingField;
import com.utn.tpi.roadmap.models.RankingVisibility;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Keeps only the peer fields the professor left visible. It is an allow list:
 * a field Roadmap adds to the ranking later stays hidden from peers until it
 * is listed here with the option that controls it.
 */
@Component
@RequiredArgsConstructor
public final class StudentRankingDisclosure {

    /** Statistics property shared by ranking rows and cutoffs. */
    private static final String STATS = "stats";

    /** Tie-break property inside the row statistics. */
    private static final String TIEBREAK = "tiebreak";

    /** Peer row fields shown whatever the professor hides. */
    private static final Set<String> ROW_ALWAYS = Set.of("position", "display_position", "pseudonym",
            "celebration_avatar", STATS);

    /** Peer row fields and the option that hides each one. */
    private static final Map<String, RankingField> ROW_FIELDS = Map.of(
            "student_id", RankingField.NAME,
            "profile", RankingField.NAME,
            "celebration_dance", RankingField.NAME,
            "xp_total", RankingField.XP,
            "percentile", RankingField.PERCENTILE,
            "zone", RankingField.STATE);

    /** Peer statistics and the option that hides each one. */
    private static final Map<String, RankingField> STATS_FIELDS = Map.of(
            "level", RankingField.LEVEL,
            "badges", RankingField.BADGES,
            "lost_lives", RankingField.STATE,
            "completed_exercises", RankingField.STATE,
            "mandatory_passed_pct", RankingField.STATE,
            "mandatory_passed", RankingField.STATE,
            "mandatory_total", RankingField.STATE,
            "ranking_state", RankingField.STATE,
            "avg_score", RankingField.XP,
            "xp_reached_at", RankingField.XP);

    /** Tie-break criteria and the option whose data each one reveals. */
    private static final Map<String, RankingField> TIEBREAK_FIELDS = Map.of(
            "badges", RankingField.BADGES,
            "lost_lives", RankingField.STATE,
            "completed_exercises", RankingField.STATE,
            "reached_first", RankingField.XP);

    /** Tie-break criteria that reveal nothing about a peer. */
    private static final Set<String> TIEBREAK_ALWAYS = Set.of("shared");

    /** Cutoff fields shown whatever the professor hides. */
    private static final Set<String> CUTOFF_ALWAYS = Set.of("position", STATS);

    /** Cutoff fields and the option that hides each one. */
    private static final Map<String, RankingField> CUTOFF_FIELDS = Map.of(
            "xp_total", RankingField.XP,
            "zone", RankingField.STATE);

    /** Cutoff statistics and the option that hides each one. */
    private static final Map<String, RankingField> CUTOFF_STATS_FIELDS = Map.of(
            "avg_score", RankingField.XP);

    /** Serializes the ranking DTO before filtering peer fields. */
    private final ObjectMapper mapper;

    /**
     * Keeps the visible peer fields and the student's own row untouched.
     * @param view ranking assembled by Roadmap
     * @param hiddenFields fields hidden from peers
     * @return safe student response
     */
    public RankingView disclose(StudentRankingView view, Set<RankingField> hiddenFields) {
        Set<RankingField> effective = EnumSet.noneOf(RankingField.class);
        if (hiddenFields != null) {
            effective.addAll(hiddenFields);
        }
        if (view.visibility() == RankingVisibility.COMPACT) {
            effective.add(RankingField.NAME);
        } else if (view.visibility() == RankingVisibility.FULL) {
            effective.remove(RankingField.NAME);
        }
        if (effective.isEmpty()) {
            return view;
        }
        ObjectNode json = mapper.valueToTree(view);
        ArrayNode fields = json.putArray("hidden_fields");
        effective.stream().map(Enum::name).sorted().forEach(fields::add);
        String ownId = view.me() == null ? null : view.me().studentId().toString();
        filterRows(json.path("list"), ownId, effective);
        filterRows(json.path("top3"), ownId, effective);
        filterRows(json.path("bottom3"), ownId, effective);
        JsonNode cutoffs = json.path("cutoffs");
        if (cutoffs.isObject()) {
            filterCutoff(cutoffs.path("p90"), effective);
            filterCutoff(cutoffs.path("p10"), effective);
        }
        Map<String, Object> response = mapper.convertValue(json, new TypeReference<>() { });
        return new DisclosedStudentRankingView(response);
    }

    private void filterRows(JsonNode value, String ownId, Set<RankingField> hiddenFields) {
        if (value.isArray()) {
            value.forEach(row -> filterRow(row, ownId, hiddenFields));
        }
    }

    private void filterRow(JsonNode value, String ownId, Set<RankingField> hiddenFields) {
        if (!(value instanceof ObjectNode row)) {
            return;
        }
        if (ownId != null && ownId.equals(row.path("student_id").asText(null))) {
            return;
        }
        if (hiddenFields.contains(RankingField.NAME) && !row.hasNonNull("pseudonym")) {
            row.put("pseudonym", String.format("Estudiante #%02d", row.path("position").asInt()));
        }
        JsonNode tiebreakNode = row.path(STATS).path(TIEBREAK);
        String tiebreak = tiebreakNode.isTextual() ? tiebreakNode.asText() : null;
        keepVisible(row, ROW_ALWAYS, ROW_FIELDS, hiddenFields);
        if (row.path(STATS) instanceof ObjectNode stats) {
            Set<String> progress = hiddenFields.contains(RankingField.LEVEL) || hiddenFields.contains(RankingField.XP)
                    ? Set.of() : Set.of("level_progress_pct");
            keepVisible(stats, progress, STATS_FIELDS, hiddenFields);
            if (tiebreak != null && tiebreakVisible(tiebreak, hiddenFields)) {
                stats.put(TIEBREAK, tiebreak);
            }
        }
    }

    private static boolean tiebreakVisible(String criterion, Set<RankingField> hiddenFields) {
        if (TIEBREAK_ALWAYS.contains(criterion)) {
            return true;
        }
        RankingField revealed = TIEBREAK_FIELDS.get(criterion);
        return revealed != null && !hiddenFields.contains(revealed);
    }

    private void filterCutoff(JsonNode value, Set<RankingField> hiddenFields) {
        if (!(value instanceof ObjectNode cutoff)) {
            return;
        }
        keepVisible(cutoff, CUTOFF_ALWAYS, CUTOFF_FIELDS, hiddenFields);
        if (cutoff.path(STATS) instanceof ObjectNode stats) {
            keepVisible(stats, Set.of(), CUTOFF_STATS_FIELDS, hiddenFields);
        }
    }

    private static void keepVisible(ObjectNode node, Set<String> always, Map<String, RankingField> controlled,
                                    Set<RankingField> hiddenFields) {
        List<String> visible = new ArrayList<>();
        node.fieldNames().forEachRemaining(name -> {
            RankingField option = controlled.get(name);
            if (always.contains(name) || option != null && !hiddenFields.contains(option)) {
                visible.add(name);
            }
        });
        node.retain(visible);
    }
}
