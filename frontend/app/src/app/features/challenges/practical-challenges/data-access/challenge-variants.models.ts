import type { ChallengeProvisioningStatus } from './challenge-authoring.models';

/**
 * One row of the variant pool of a practical challenge, as `GET /challenges/{id}/variants` returns
 * it (the wire keys arrive in camelCase after the case converter). The base row comes first and its
 * `id` equals `challengeId`; every other row is a variant, in creation order.
 */
export interface ChallengeVariant {
  readonly id: string;
  readonly challengeId: string;
  /** Null only on a legacy row: the contract reads a missing status as READY. */
  readonly provisioningStatus: ChallengeProvisioningStatus | null;
  /** Name the teacher gave the variant when adding it; absent on a variant added without one. */
  readonly name?: string | null;
  /** ISO-8601 instant of the creation of the row. */
  readonly creationDatetime: string;
}

/** Label of a pool row: the base, or a variant with its number in creation order (1-based). */
export type VariantLabel =
  { readonly kind: 'base' } | { readonly kind: 'variant'; readonly number: number };

/** A pool row as the panel shows it: the wire row plus what the front derives from it. */
export interface ChallengeVariantRow {
  readonly id: string;
  readonly isBase: boolean;
  readonly label: VariantLabel;
  /** Name the teacher gave the variant, or null: the panel then falls back to its number. */
  readonly name: string | null;
  /** Effective status: the polled one when there is one, otherwise the one the list reported. */
  readonly provisioningStatus: ChallengeProvisioningStatus;
  readonly creationDatetime: string;
  /** Whether a FAILED row may be retried, as the provisioning status endpoint says. */
  readonly retryable: boolean;
  /** Code the service gave for the failure of a FAILED row; null when it did not give one. */
  readonly errorCode: string | null;
}

/** Longest name the panel accepts for a variant. */
export const VARIANT_NAME_MAX_LENGTH = 60;

/** Answer of `GET /challenges/{variant}/provisioning-status`, reduced to what the pool needs. */
export interface VariantProvisioningDetail {
  readonly status: ChallengeProvisioningStatus;
  readonly retryable: boolean;
  readonly errorCode: string | null;
}

/**
 * Why the panel cannot add a variant right now. `null` means it can. The order of the checks in the
 * rules puts the permission first, so a read-only teacher is told that and not that the base is busy.
 */
export type AddVariantBlock = 'read-only' | 'base-not-ready' | 'unsupported';

/**
 * What a failed pool request was about, from its HTTP status. The panel maps each kind to one
 * Spanish text; the backend text (`detail`) is never shown.
 */
export type VariantErrorKind = 'forbidden' | 'not-found' | 'not-allowed' | 'server' | 'unknown';

/** Load state of the pool list. `idle` means no challenge is selected. */
export type VariantsLoadState = 'idle' | 'loading' | 'ready' | 'error' | 'not-found';
