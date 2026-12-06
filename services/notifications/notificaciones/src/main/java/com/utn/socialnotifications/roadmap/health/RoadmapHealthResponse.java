package com.utn.socialnotifications.roadmap.health;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * Student health snapshot returned by Roadmap, after unwrapping its {@code data} envelope.
 *
 * <p>{@code lives} is null when Accounting is technically unavailable and {@code streak} is null
 * when the streak feature is disabled; neither is ever read as zero.</p>
 *
 * @param studentId student identifier.
 * @param courseId course cohort identifier.
 * @param roadmapId primary roadmap identifier.
 * @param progress node progress of the visible roadmap.
 * @param xp experience and level.
 * @param lives current lives, or null when Accounting is unavailable.
 * @param streak current and maximum streak in days, or null when disabled.
 * @param generatedAt moment Roadmap generated the snapshot.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record RoadmapHealthResponse(
        @JsonProperty("student_id") UUID studentId,
        @JsonProperty("course_id") UUID courseId,
        @JsonProperty("roadmap_id") UUID roadmapId,
        Progress progress,
        Xp xp,
        Lives lives,
        Streak streak,
        @JsonProperty("generated_at") Instant generatedAt) {

    /**
     * Node progress of the roadmap.
     *
     * @param completedNodes completed nodes.
     * @param totalNodes visible nodes.
     * @param progressPct completed over total, zero to one hundred.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Progress(
            @JsonProperty("completed_nodes") int completedNodes,
            @JsonProperty("total_nodes") int totalNodes,
            @JsonProperty("progress_pct") double progressPct) {
    }

    /**
     * Experience and level owned by Roadmap.
     *
     * @param total accumulated experience.
     * @param level current level.
     * @param currentLevelXp experience inside the current level.
     * @param nextLevelXp experience needed for the next level; null at maximum level.
     * @param xpToNextLevel experience still missing; null at maximum level.
     * @param maxLevel whether the student reached the maximum level.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Xp(
            long total,
            int level,
            @JsonProperty("current_level_xp") long currentLevelXp,
            @JsonProperty("next_level_xp") Long nextLevelXp,
            @JsonProperty("xp_to_next_level") Long xpToNextLevel,
            @JsonProperty("max_level") boolean maxLevel) {
    }

    /**
     * Current lives reported by Accounting.
     *
     * @param current current balance.
     * @param recoveryPending whether a recovery is pending.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Lives(
            int current,
            @JsonProperty("recovery_pending") boolean recoveryPending) {
    }

    /**
     * Streak in days.
     *
     * @param current current consecutive days.
     * @param max longest run of consecutive days.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Streak(int current, int max) {
    }
}
