import type { AssessmentBatch } from '@tpi/contracts';

export interface TelemetryBatch {
  readonly body: AssessmentBatch;
}

export type TelemetryAck =
  | {
      readonly accepted: true;
      readonly batchId: string;
      readonly acceptedFirstSeq: number;
      readonly acceptedLastSeq: number;
      readonly nextExpectedSeq: number;
      readonly serverTs: string;
      readonly serverHash: string;
      readonly sessionState: string;
      readonly heartbeatIntervalSec: number;
      readonly skewMs: number;
      readonly verdicts: readonly {
        readonly code: string;
        readonly fromSeq: number;
        readonly toSeq: number;
      }[];
    }
  | {
      readonly accepted: false;
      readonly problemType: string;
      /** HTTP status of the rejection when it came from a response; absent for a network failure. */
      readonly status?: number;
      readonly retryAfterSec?: number;
      readonly lastAcceptedSeq?: number;
      readonly lastAcceptedHash?: string;
      readonly lastReceiptHash?: string;
    };

/**
 * Ships signed telemetry batches to the ingestion service and reports environment health.
 * Session credential travels as `Authorization: Bearer <token>` (CON-200..CON-208, CON-600).
 *
 * Serves: DSK-008 (offline behavior), DSK-015 (health reporting), IDE-012, IDE-013, IDE-019.
 */
export interface TelemetryTransportPort {
  sendBatch(batch: TelemetryBatch): Promise<TelemetryAck>;
  /** Cheap reachability probe used to switch between online and offline buffering. */
  isReachable(): Promise<boolean>;
}
