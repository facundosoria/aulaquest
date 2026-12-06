/**
 * Wire fixtures shared by the mock server tests, the contracts tests and the client tests, so the
 * three sides agree on the same bodies (seed of the shared-fixtures proposal F3d).
 *
 * They are imported statically, so every package can use them without Node typings and the tests do
 * not depend on the working directory. Treat every value as `unknown`: the point is to run it through
 * the parsers under test.
 */
import authoringLaunchRequestValid from './authoring-launch-request.valid.json';
import authoringLaunchResponseValid from './authoring-launch-response.valid.json';
import challengeCreateRequestInvalid from './challenge-create-request.invalid.json';
import challengeCreateRequestValid from './challenge-create-request.valid.json';
import challengeCreateRequestHandoff from './challenge-create-request.handoff.json';
import challengeCreateResponseValid from './challenge-create-response.valid.json';
import templateSyncRequestIncomplete from './template-sync-request.incomplete.json';
import templateSyncRequestValid from './template-sync-request.valid.json';
import templateSyncResponseValid from './template-sync-response.valid.json';
import exchangeRequestBadDeviceKey from './exchange-request.bad-device-key.json';
import exchangeRequestBadInstallId from './exchange-request.bad-install-id.json';
import exchangeRequestCases from './exchange-request.cases.json';
import exchangeRequestFutureConsent from './exchange-request.future-consent.json';
import exchangeRequestMalformedCode from './exchange-request.malformed-code.json';
import exchangeRequestMissingCode from './exchange-request.missing-code.json';
import exchangeRequestMissingConsent from './exchange-request.missing-consent.json';
import exchangeRequestMissingInstallId from './exchange-request.missing-install-id.json';
import exchangeRequestValid from './exchange-request.valid.json';
import exchangeResponseBadKeyId from './exchange-response.bad-key-id.json';
import exchangeResponseMissingToken from './exchange-response.missing-token.json';
import exchangeResponseValid from './exchange-response.valid.json';
import exchangeResponseNoneAiPolicy from './exchange-response.none-ai-policy.json';
import exchangeResponseJavaNode from './exchange-response-java-node.json';
import launchUris from './launch-uris.json';
import pairingCodeResponseValid from './pairing-code-response.valid.json';
import problems from './problems.json';
import refreshRequestBadSignature from './refresh-request.bad-signature.json';
import refreshRequestBadSignedAt from './refresh-request.bad-signed-at.json';
import refreshRequestValid from './refresh-request.valid.json';
import refreshResponseValid from './refresh-response.valid.json';
import refreshSigningVector from './refresh-signing-vector.json';
import submitResponseValid from './submit-response.valid.json';

export interface ExchangeRequestCase {
  readonly file: string;
  readonly clientSchemaValid: boolean;
  readonly mock: { readonly status: number; readonly slug?: string };
}

/** Exchange request bodies by file name, the keys used by `exchangeRequestCases`. */
export const exchangeRequestBodies: Readonly<Record<string, unknown>> = {
  'exchange-request.valid.json': exchangeRequestValid,
  'exchange-request.missing-consent.json': exchangeRequestMissingConsent,
  'exchange-request.future-consent.json': exchangeRequestFutureConsent,
  'exchange-request.missing-install-id.json': exchangeRequestMissingInstallId,
  'exchange-request.bad-install-id.json': exchangeRequestBadInstallId,
  'exchange-request.bad-device-key.json': exchangeRequestBadDeviceKey,
  'exchange-request.missing-code.json': exchangeRequestMissingCode,
  'exchange-request.malformed-code.json': exchangeRequestMalformedCode,
};

export interface LaunchUriFixtures {
  readonly valid: readonly { readonly uri: string; readonly code: string }[];
  readonly invalid: readonly { readonly uri: string; readonly why: string }[];
}

export interface ProblemFixture {
  readonly slug: string;
  readonly status: number;
  readonly retryAfterSec?: number;
  readonly contractOnly?: boolean;
}

export interface RefreshSigningVector {
  readonly sessionId: string;
  readonly signedAt: string;
  readonly devicePublicKey: string;
  readonly keyId: string;
  readonly signingText: string;
  readonly signature: string;
}

export const fixtures = {
  exchangeRequest: {
    valid: exchangeRequestValid as unknown,
    cases: exchangeRequestCases as readonly ExchangeRequestCase[],
    bodies: exchangeRequestBodies,
  },
  exchangeResponse: {
    javaNode: exchangeResponseJavaNode as unknown,
    valid: exchangeResponseValid as unknown,
    noneAiPolicy: exchangeResponseNoneAiPolicy as unknown,
    missingToken: exchangeResponseMissingToken as unknown,
    badKeyId: exchangeResponseBadKeyId as unknown,
  },
  refreshRequest: {
    valid: refreshRequestValid as unknown,
    badSignature: refreshRequestBadSignature as unknown,
    badSignedAt: refreshRequestBadSignedAt as unknown,
  },
  refreshResponse: { valid: refreshResponseValid as unknown },
  refreshSigningVector: refreshSigningVector as RefreshSigningVector,
  pairingCodeResponse: { valid: pairingCodeResponseValid as unknown },
  /** CON-208: the freeze the submit route answers (wire, snake_case). */
  submitResponse: { valid: submitResponseValid as unknown },
  launchUris: launchUris as LaunchUriFixtures,
  problems: problems as readonly ProblemFixture[],
  /** Autoría del profesor (PROVISIONAL, etapa 1). */
  challengeCreateRequest: {
    valid: challengeCreateRequestValid as unknown,
    handoff: challengeCreateRequestHandoff as unknown,
    invalid: challengeCreateRequestInvalid as unknown,
  },
  templateSyncRequest: {
    valid: templateSyncRequestValid as unknown,
    incomplete: templateSyncRequestIncomplete as unknown,
  },
  templateSyncResponse: { valid: templateSyncResponseValid as unknown },
  challengeCreateResponse: { valid: challengeCreateResponseValid as unknown },
  authoringLaunchRequest: { valid: authoringLaunchRequestValid as unknown },
  authoringLaunchResponse: { valid: authoringLaunchResponseValid as unknown },
} as const;
