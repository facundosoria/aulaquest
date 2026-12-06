/** The versioned consent text the student is shown before the exchange (DSK-004). */
export interface ConsentDocument {
  /** Version sent as `consent.version`, e.g. `2026-1`. */
  readonly version: string;
  /** Exactly what is displayed. */
  readonly text: string;
  /** Lowercase hex SHA-256 of the exact bytes of `text`, computed by the adapter that owns them. */
  readonly textHash: string;
}

export interface ConsentTextPort {
  current(): Promise<ConsentDocument>;
}
