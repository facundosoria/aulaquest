package ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Payload-free, versioned teacher chart projection. Codes are localization inputs, not labels.
 * @param projectionVersion read model version
 * @param groupCatalogVersion grouping catalog version
 * @param generatedAt response construction time
 * @param snapshotAt local snapshot observation time
 * @param requestedRange requested half-open interval
 * @param appliedRange authorized intersection
 * @param evidencePeriod available evidence period including grace
 * @param bucketSeconds fixed UTC resolution
 * @param buckets clipped bucket boundaries
 * @param freshness source observations, not final watermarks
 * @param mayReceiveLateEvents whether new evidence may change this projection
 * @param series bounded numeric projections
 * @param lanes bounded session metadata
 * @param spans clipped observed state intervals
 * @param markers bounded contextual facts
 * @param clockEpisodes stable batch-level clock episodes
 */
@SuppressWarnings("PMD.CommentSize")
public record AttemptTelemetryResponse(
        @JsonProperty("projection_version") String projectionVersion,
        @JsonProperty("group_catalog_version") String groupCatalogVersion,
        @JsonProperty("generated_at") Instant generatedAt,
        @JsonProperty("snapshot_at") Instant snapshotAt,
        @JsonProperty("requested_range") Range requestedRange,
        @JsonProperty("applied_range") Range appliedRange,
        @JsonProperty("evidence_period") Range evidencePeriod,
        @JsonProperty("bucket_seconds") int bucketSeconds,
        @JsonProperty("buckets") List<Bucket> buckets,
        @JsonProperty("freshness") List<Freshness> freshness,
        @JsonProperty("may_receive_late_events") boolean mayReceiveLateEvents,
        @JsonProperty("series") List<Series> series,
        @JsonProperty("lanes") List<Lane> lanes,
        @JsonProperty("spans") List<Span> spans,
        @JsonProperty("markers") List<Marker> markers,
        @JsonProperty("clock_episodes") List<ClockEpisode> clockEpisodes) {

    /** Shared half-open interval endpoint wire name. */
    private static final String TO_TS = "to_ts";
    /** Shared session-scoping wire name. */
    private static final String SESSION_ID = "session_id";

    /** Half-open UTC interval; equal endpoints mean empty.
     * @param fromTs inclusive start
     * @param toTs exclusive end
     */
    public record Range(@JsonProperty("from_ts") Instant fromTs, @JsonProperty(TO_TS) Instant toTs) {
        /** Tests whether the interval has duration.
         * @return whether the interval has no duration
         */
        public boolean empty() {
            return !fromTs.isBefore(toTs);
        }
    }

    /** Clipped UTC-grid bucket.
     * @param fromTs inclusive clipped start
     * @param toTs exclusive clipped end
     * @param partial whether a grid edge was clipped
     */
    public record Bucket(@JsonProperty("from_ts") Instant fromTs, @JsonProperty(TO_TS) Instant toTs,
            @JsonProperty("partial") boolean partial) { }

    /** Last recorded fact is an observation, never a final event-time watermark.
     * @param source owned store
     * @param latestRecordedAt latest observed source timestamp, nullable
     * @param observedAt snapshot observation time
     * @param mutable whether existing facts may change
     */
    public record Freshness(@JsonProperty("source") String source,
            @JsonProperty("latest_recorded_at") Instant latestRecordedAt,
            @JsonProperty("observed_at") Instant observedAt, @JsonProperty("mutable") boolean mutable) { }

    /** Sparse numeric series. A count is an envelope count, not human activity.
     * @param seriesId deterministic series identity
     * @param group localization group
     * @param eventType fact type code
     * @param stream reported or observed stream
     * @param origin original source
     * @param outcome tutor outcome, otherwise null
     * @param unit explicit measurement unit
     * @param points sparse bucket values
     */
    public record Series(@JsonProperty("series_id") String seriesId, @JsonProperty("group") String group,
            @JsonProperty("event_type") String eventType, @JsonProperty("stream") String stream,
            @JsonProperty("origin") String origin, @JsonProperty("outcome") String outcome,
            @JsonProperty("unit") String unit, @JsonProperty("points") List<Point> points) { }

    /** Numeric value at the fixed UTC bucket start, which may precede applied from_ts.
     * @param bucketTs grid-aligned timestamp
     * @param value numeric projection
     */
    public record Point(@JsonProperty("bucket_ts") Instant bucketTs, @JsonProperty("value") double value) { }

    /** Current metadata is deliberately separate from observed history.
     * @param sessionId lane identity
     * @param currentLifecycle current persisted lifecycle
     * @param currentLiveness current persisted liveness
     * @param metadataClosedAt explicit closure metadata, nullable
     * @param historyComplete whether observed history is guaranteed complete
     */
    public record Lane(@JsonProperty(SESSION_ID) UUID sessionId,
            @JsonProperty("current_lifecycle") String currentLifecycle,
            @JsonProperty("current_liveness") String currentLiveness,
            @JsonProperty("metadata_closed_at") Instant metadataClosedAt,
            @JsonProperty("history_complete") boolean historyComplete) { }

    /** Bounded link to an existing authorized evidence detail, without copying its payload.
     * @param source owned store
     * @param sourceId stored fact identity
     * @param serverTs receipt timestamp
     * @param eventType localization type code
     * @param stream original stream
     * @param origin original source
     * @param storedConfidence original persisted confidence, never the Java projected confidence
     */
    public record Reference(@JsonProperty("source") String source, @JsonProperty("source_id") UUID sourceId,
            @JsonProperty("server_ts") Instant serverTs, @JsonProperty("event_type") String eventType,
            @JsonProperty("stream") String stream, @JsonProperty("origin") String origin,
            @JsonProperty("stored_confidence") String storedConfidence) { }

    /** Observed state, clipped to the visible range; UNKNOWN must not be interpolated.
     * @param sessionId affected session
     * @param axis independent lifecycle, liveness or capture axis
     * @param component sanitized capture component, nullable
     * @param state observed state code
     * @param fromTs inclusive clipped start
     * @param toTs exclusive clipped end
     * @param sourceEventId supporting state event, nullable
     * @param precision observation limitations
     * @param contextBefore last available surrounding fact, nullable
     * @param contextAfter first available surrounding fact, nullable
     */
    public record Span(@JsonProperty(SESSION_ID) UUID sessionId, @JsonProperty("axis") String axis,
            @JsonProperty("component") String component, @JsonProperty("state") String state,
            @JsonProperty("from_ts") Instant fromTs, @JsonProperty(TO_TS) Instant toTs,
            @JsonProperty("source_event_id") UUID sourceEventId, @JsonProperty("precision") String precision,
            @JsonProperty("context_before") Reference contextBefore,
            @JsonProperty("context_after") Reference contextAfter) { }

    /** Sanitized facts and context. Sequence-only gaps intentionally have no invented time range.
     * @param markerType localization type code
     * @param sessionId affected session
     * @param atTs known start or receipt time, nullable
     * @param toTs known end, nullable
     * @param precision temporal precision code
     * @param sourceId stored fact identity
     * @param recoveryState recorded reconciliation or explicitly unestablished
     * @param reasonCode controlled explanation, never arbitrary source text
     * @param before surrounding earlier fact, nullable
     * @param after surrounding later fact, nullable
     * @param fromSeq missing inclusive sequence start, nullable
     * @param toSeq missing inclusive sequence end, nullable
     * @param payloadErased whether original classification was erased
     * @param reportedPendingCount reported buffered count, not verified recovery, nullable
     */
    public record Marker(@JsonProperty("marker_type") String markerType, @JsonProperty(SESSION_ID) UUID sessionId,
            @JsonProperty("at_ts") Instant atTs, @JsonProperty(TO_TS) Instant toTs,
            @JsonProperty("precision") String precision, @JsonProperty("source_id") UUID sourceId,
            @JsonProperty("recovery_state") String recoveryState, @JsonProperty("reason_code") String reasonCode,
            @JsonProperty("before") Reference before, @JsonProperty("after") Reference after,
            @JsonProperty("from_seq") Long fromSeq, @JsonProperty("to_seq") Long toSeq,
            @JsonProperty("payload_erased") boolean payloadErased,
            @JsonProperty("reported_pending_count") Long reportedPendingCount) { }

    /** Full observed episode statistics with a clipped display range; not continuous proven clock offset.
     * @param sessionId affected session
     * @param firstSampleAt first abnormal sample in full episode
     * @param lastSampleAt last abnormal sample in full episode
     * @param visibleFromTs clipped first sample
     * @param visibleToTs clipped last sample
     * @param continuesBefore known continuation before visible range
     * @param continuesAfter known continuation after visible range
     * @param affectedBatchCount unique durable batches
     * @param minSkewMs signed minimum milliseconds
     * @param maxSkewMs signed maximum milliseconds
     * @param maxAbsoluteSkewSeconds absolute maximum seconds
     * @param thresholdMs existing flag threshold
     * @param joinWindowSeconds applied grouping window
     * @param firstBatchId first affected batch
     * @param lastBatchId last affected batch
     * @param boundaryStatus limits of episode observation
     * @param firstEvent authorized detail reference for the first affected batch, nullable
     * @param lastEvent authorized detail reference for the last affected batch, nullable
     */
    public record ClockEpisode(@JsonProperty(SESSION_ID) UUID sessionId,
            @JsonProperty("first_sample_at") Instant firstSampleAt,
            @JsonProperty("last_sample_at") Instant lastSampleAt,
            @JsonProperty("visible_from_ts") Instant visibleFromTs,
            @JsonProperty("visible_to_ts") Instant visibleToTs,
            @JsonProperty("continues_before") boolean continuesBefore,
            @JsonProperty("continues_after") boolean continuesAfter,
            @JsonProperty("affected_batch_count") int affectedBatchCount,
            @JsonProperty("min_skew_ms") long minSkewMs, @JsonProperty("max_skew_ms") long maxSkewMs,
            @JsonProperty("max_absolute_skew_seconds") double maxAbsoluteSkewSeconds,
            @JsonProperty("threshold_ms") long thresholdMs, @JsonProperty("join_window_seconds") long joinWindowSeconds,
            @JsonProperty("first_batch_id") UUID firstBatchId, @JsonProperty("last_batch_id") UUID lastBatchId,
            @JsonProperty("boundary_status") String boundaryStatus,
            @JsonProperty("first_event") Reference firstEvent, @JsonProperty("last_event") Reference lastEvent) { }
}
