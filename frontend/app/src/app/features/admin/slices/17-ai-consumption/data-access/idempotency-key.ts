/**
 * Chooses the `Idempotency-Key` of each money submission of the AI consumption screens.
 *
 * The llm-service (Servicio de LLM / Inteligencia Artificial) answers the same result without applying it twice when the same key
 * arrives with the same body, and `409 idempotency_conflict` when it arrives with a different body.
 * So a retry of the same submission (for example after a `503`) must reuse its key, and a
 * submission with other data, or a new one after a success, must use a new key.
 *
 * Keep one tracker per form: it remembers the last payload it issued a key for.
 */
export class IdempotencyKeyTracker {
  private readonly generateKey: () => string;
  private lastPayload: string | null = null;
  private lastKey: string | null = null;

  /**
   * @param generateKey source of new keys; a random UUID by default.
   */
  constructor(generateKey: () => string = () => crypto.randomUUID()) {
    this.generateKey = generateKey;
  }

  /**
   * Key to send with a submission.
   *
   * @param payload body that will be sent.
   * @returns the key of the previous submission when the body is the same, a new key otherwise.
   */
  keyFor(payload: unknown): string {
    const serialized = JSON.stringify(payload);
    if (this.lastKey === null || serialized !== this.lastPayload) {
      this.lastPayload = serialized;
      this.lastKey = this.generateKey();
    }
    return this.lastKey;
  }

  /**
   * Forgets the last submission. Call it after a success, so the next submission is a new
   * operation even when its body is the same.
   */
  reset(): void {
    this.lastPayload = null;
    this.lastKey = null;
  }
}
