import type { DeviceProofBridge, SessionTokenAccessor } from '@tpi/core';
import type { VmEnvelope } from '@tpi/contracts';

export type PushTriggerType = 'STUDENT' | 'AUTO_PERIODIC' | 'SUBMIT';

export interface BrokerDeviceProofRelayOptions {
  /** Fixed backend origin URL (e.g. 'http://127.0.0.1:8089' or production gateway). Must not contain paths. */
  readonly origin: string;
  /** Session identifier (UUID). */
  readonly sessionId: string;
  /** Host-custodied credentials for bearer token retrieval. Never passed to the guest. */
  readonly credentials: SessionTokenAccessor;
  /** Host-custodied device proof bridge. Never exposed to the guest. */
  readonly proof: DeviceProofBridge;
  /** Optional push trigger provider for git-receive-pack. Defaults to 'STUDENT'. */
  readonly pushTriggerProvider?: () => PushTriggerType;
  /** HTTP request timeout in milliseconds. Default 30,000 ms. */
  readonly timeoutMs?: number;
}

export interface RelayOutcome {
  readonly ok: boolean;
  readonly envelope: VmEnvelope;
  readonly injectedHeaders?: {
    readonly authorization: string;
    readonly deviceProof: string;
    readonly installId: string;
    readonly challengeId: string;
    readonly pushTrigger?: string;
  };
}

export interface MockGatewayOptions {
  /** Port to listen on. Default 0 (picks free ephemeral port). */
  readonly port?: number;
  /** Host to bind. Default '127.0.0.1'. */
  readonly host?: string;
  /** Expected bearer token. */
  readonly expectedBearer: string;
  /** Expected device proof header value. */
  readonly expectedProof: string;
  /** Expected install id header value. */
  readonly expectedInstallId: string;
  /** Expected challenge id header value. */
  readonly expectedChallengeId: string;
  /** Expected session id in the route path. */
  readonly sessionId: string;
}

export interface RecordedGatewayRequest {
  readonly method: string;
  readonly url: string;
  readonly headers: Record<string, string | string[] | undefined>;
  readonly body: Buffer;
}
