/** Mirrors T1 AttemptTelemetryResponse v1 after the shared snake_case interceptor. */
export interface EvidenceTelemetryRange {
  readonly fromTs: string;
  readonly toTs: string;
}

export interface EvidenceTelemetryReference {
  readonly source: string;
  readonly sourceId: string;
  readonly serverTs: string;
  readonly eventType: string;
  readonly stream: string;
  readonly origin: string;
  /** Original persisted label, never the attempt-wide projected confidence. */
  readonly storedConfidence: string | null;
}

export interface EvidenceTelemetrySpan extends EvidenceTelemetryRange {
  readonly sessionId: string;
  readonly axis: string;
  readonly component: string | null;
  readonly state: string;
  readonly sourceEventId: string | null;
  readonly precision: string;
  readonly contextBefore: EvidenceTelemetryReference | null;
  readonly contextAfter: EvidenceTelemetryReference | null;
}

export interface EvidenceTelemetryMarker {
  readonly markerType: string;
  readonly sessionId: string;
  readonly atTs: string | null;
  readonly toTs: string | null;
  readonly precision: string;
  readonly sourceId: string | null;
  readonly recoveryState: string | null;
  readonly reasonCode: string | null;
  readonly before: EvidenceTelemetryReference | null;
  readonly after: EvidenceTelemetryReference | null;
  readonly fromSeq: number | null;
  readonly toSeq: number | null;
  readonly payloadErased: boolean;
  /** Bounded client report, not a recovered-event total. */
  readonly reportedPendingCount: number | null;
}

export interface EvidenceClockEpisode {
  readonly sessionId: string;
  readonly firstSampleAt: string;
  readonly lastSampleAt: string;
  readonly visibleFromTs: string;
  readonly visibleToTs: string;
  readonly continuesBefore: boolean;
  readonly continuesAfter: boolean;
  readonly affectedBatchCount: number;
  readonly minSkewMs: number;
  readonly maxSkewMs: number;
  readonly maxAbsoluteSkewSeconds: number;
  readonly thresholdMs: number;
  readonly joinWindowSeconds: number;
  readonly firstBatchId: string;
  readonly lastBatchId: string;
  readonly boundaryStatus: string;
  readonly firstEvent: EvidenceTelemetryReference | null;
  readonly lastEvent: EvidenceTelemetryReference | null;
}

export interface EvidenceTelemetry {
  readonly projectionVersion: string;
  readonly groupCatalogVersion: string;
  readonly generatedAt: string;
  readonly snapshotAt: string;
  readonly requestedRange: EvidenceTelemetryRange;
  readonly appliedRange: EvidenceTelemetryRange;
  readonly evidencePeriod: EvidenceTelemetryRange;
  readonly bucketSeconds: number;
  readonly buckets: readonly (EvidenceTelemetryRange & { readonly partial: boolean })[];
  readonly freshness: readonly {
    readonly source: string;
    readonly latestRecordedAt: string | null;
    readonly observedAt: string;
    readonly mutable: boolean;
  }[];
  readonly mayReceiveLateEvents: boolean;
  readonly series: readonly {
    readonly seriesId: string;
    readonly group: string;
    readonly eventType: string;
    readonly stream: string;
    readonly origin: string;
    readonly outcome: string | null;
    readonly unit: string;
    readonly points: readonly { readonly bucketTs: string; readonly value: number }[];
  }[];
  readonly lanes: readonly {
    readonly sessionId: string;
    readonly currentLifecycle: string;
    readonly currentLiveness: string;
    readonly metadataClosedAt: string | null;
    readonly historyComplete: boolean;
  }[];
  readonly spans: readonly EvidenceTelemetrySpan[];
  readonly markers: readonly EvidenceTelemetryMarker[];
  readonly clockEpisodes: readonly EvidenceClockEpisode[];
}
