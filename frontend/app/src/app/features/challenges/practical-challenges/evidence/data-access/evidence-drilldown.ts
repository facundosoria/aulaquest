/** Exact provenance and half-open interval selected in a chart. No payload is embedded. */
export interface EvidenceDrilldown {
  readonly type: string | null;
  readonly fromTs?: string;
  readonly toTs?: string;
  readonly stream?: string;
  readonly origin?: string;
  readonly outcome?: string | null;
  readonly sessionId?: string;
  readonly eventId?: string;
}

/** Local tutor-store metadata; literal content is read only when its row is opened. */
export interface EvidenceTutorMetadata {
  readonly id: string;
  readonly createdAt: string;
  readonly outcome: string;
}

export interface EvidenceTutorPage {
  readonly items: readonly EvidenceTutorMetadata[];
  readonly nextCursor: string | null;
}
