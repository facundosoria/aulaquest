import { httpStatusOf } from '../../../../core/models/problem-details.model';
import {
  ChallengeProvisioningStatus,
  ChallengeProvisioningStatusResponse,
} from './challenge-authoring.models';
import {
  PROVISIONING_POLL_INITIAL_MS,
  PROVISIONING_POLL_MAX_MS,
} from './challenge-provisioning.poller';
import {
  AddVariantBlock,
  ChallengeVariant,
  ChallengeVariantRow,
  VariantErrorKind,
  VariantLabel,
  VariantProvisioningDetail,
} from './challenge-variants.models';

/** Growth factor between two provisioning reads, until the delay reaches the maximum. */
const POLL_BACKOFF_FACTOR = 1.5;

/**
 * Whether a pool row is the base: the base row is the one whose id is the Motor challenge id it
 * shares with its variants.
 * @param row the pool row
 * @returns true for the base row
 */
export const isBaseRow = (row: Pick<ChallengeVariant, 'id' | 'challengeId'>): boolean =>
  row.id === row.challengeId;

/**
 * Status of a pool row. The contract reads a missing status as READY.
 * @param status status reported for the row, if any
 * @returns the status to show
 */
export const effectiveStatus = (
  status: ChallengeProvisioningStatus | null | undefined,
): ChallengeProvisioningStatus => status ?? 'READY';

/**
 * Label of a pool row: the base, or the variant's number in creation order.
 * @param row the row to label
 * @param rows the pool rows, base first and the variants in creation order
 * @returns the label of the row
 */
export function variantLabel(
  row: Pick<ChallengeVariant, 'id' | 'challengeId'>,
  rows: readonly Pick<ChallengeVariant, 'id' | 'challengeId'>[],
): VariantLabel {
  if (isBaseRow(row)) return { kind: 'base' };
  const variants = rows.filter(candidate => !isBaseRow(candidate));
  return { kind: 'variant', number: variants.findIndex(candidate => candidate.id === row.id) + 1 };
}

/**
 * A variant name as it is stored and shown: trimmed, with an empty or missing one meaning "no name".
 * @param name the name typed by the teacher or read from the backend
 * @returns the trimmed name, or null when there is none
 */
export const normalizeVariantName = (name: string | null | undefined): string | null => {
  const trimmed = name?.trim() ?? '';
  return trimmed === '' ? null : trimmed;
};

/**
 * Why a variant cannot be added right now, checked in this order: the permission, then the kind of
 * challenge, then the base. A missing base status is READY.
 * @param input what the page knows about the base and the caller
 * @returns the reason, or null when a variant can be added
 */
export function addVariantBlock(input: {
  readonly baseStatus: ChallengeProvisioningStatus | null | undefined;
  readonly canManage: boolean;
  readonly supportsVariants: boolean;
}): AddVariantBlock | null {
  if (!input.canManage) return 'read-only';
  if (!input.supportsVariants) return 'unsupported';
  if (effectiveStatus(input.baseStatus) !== 'READY') return 'base-not-ready';
  return null;
}

/**
 * Whether a variant can be added right now.
 * @param input the same input as {@link addVariantBlock}
 * @returns true when there is no reason to block it
 */
export const canAddVariant = (input: Parameters<typeof addVariantBlock>[0]): boolean =>
  addVariantBlock(input) === null;

/**
 * Translation key of the badge that names a provisioning status in words (never only a colour).
 * @param status the status of the row, null meaning READY
 * @returns the key under `challengeVariants.status`
 */
export const provisioningBadgeKey = (
  status: ChallengeProvisioningStatus | null | undefined,
): `challengeVariants.status.${ChallengeProvisioningStatus}` =>
  `challengeVariants.status.${effectiveStatus(status)}`;

/**
 * Most provisioning reads one row gets before the panel stops asking: about five minutes at the 3 s
 * the delay saturates at. A row still PROVISIONING after that is read again when the pool is reloaded.
 */
export const PROVISIONING_MAX_POLLS = 100;

/**
 * Wait before the n-th provisioning read (0-based): 1 s at first, growing by a factor and saturating
 * at 3 s, the same schedule as the editor's poller.
 * @param attempt number of the read, starting at 0
 * @returns the delay in milliseconds
 */
export const provisioningPollDelayMs = (attempt: number): number =>
  Math.min(
    PROVISIONING_POLL_INITIAL_MS * POLL_BACKOFF_FACTOR ** Math.max(0, attempt),
    PROVISIONING_POLL_MAX_MS,
  );

/**
 * Reduces a provisioning status answer to the fields the pool shows.
 * @param response body of `GET .../provisioning-status` or of the retry
 * @returns the detail of the row
 */
export const toProvisioningDetail = (
  response: ChallengeProvisioningStatusResponse,
): VariantProvisioningDetail => ({
  status: response.status,
  retryable: response.retryable,
  errorCode: response.errorCode ?? null,
});

/**
 * Kind of a failed pool request, from its HTTP status. A 409 or a network failure is not a kind the
 * panel explains, so it is `unknown`.
 * @param error the failure, as the HTTP layer reports it
 * @returns the kind the panel maps to a message
 */
export function variantErrorKind(error: unknown): VariantErrorKind {
  const status = httpStatusOf(error);
  if (status === 403) return 'forbidden';
  if (status === 404) return 'not-found';
  if (status === 422) return 'not-allowed';
  if (status !== null && status >= 500) return 'server';
  return 'unknown';
}

/**
 * Builds the rows the panel shows: the wire rows with the polled details applied, labelled in
 * creation order.
 * @param rows the pool rows, base first
 * @param details what the front knows about each row from its own polling or retries
 * @returns the rows, in the order received
 */
export function buildVariantRows(
  rows: readonly ChallengeVariant[],
  details: ReadonlyMap<string, VariantProvisioningDetail>,
): ChallengeVariantRow[] {
  return rows.map(row => {
    const detail = details.get(row.id);
    return {
      id: row.id,
      isBase: isBaseRow(row),
      label: variantLabel(row, rows),
      name: normalizeVariantName(row.name),
      provisioningStatus: detail?.status ?? effectiveStatus(row.provisioningStatus),
      creationDatetime: row.creationDatetime,
      retryable: detail?.retryable ?? false,
      errorCode: detail?.errorCode ?? null,
    };
  });
}
