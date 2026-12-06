import { AttemptLifeOutcomeState } from './attempt-life-outcome.models';

export type EconomicBreakdownSource =
  'ACCOUNTING' | 'PENDING_CLOSURE' | 'DISABLED' | 'UNAVAILABLE' | 'MISMATCH';

export type EconomicBlockStatus = 'CONFIRMED' | 'PENDING' | 'UNKNOWN';

const SOURCES: ReadonlySet<string> = new Set<EconomicBreakdownSource>([
  'ACCOUNTING',
  'PENDING_CLOSURE',
  'DISABLED',
  'UNAVAILABLE',
  'MISMATCH',
]);

const BLOCK_STATUSES: ReadonlySet<string> = new Set<EconomicBlockStatus>([
  'CONFIRMED',
  'PENDING',
  'UNKNOWN',
]);

export interface EconomicLivesBlock {
  readonly status: EconomicBlockStatus;
  readonly netLifeDelta: number | null;
  readonly lifeReason: string | null;
}

export interface EconomicCoinsBlock {
  readonly status: EconomicBlockStatus;
  readonly netAmount: number | null;
}

export interface EconomicItemSummary {
  readonly itemInstanceId: string;
  readonly itemName: string | null;
  readonly itemType: string | null;
  readonly itemEffect: string | null;
  readonly iconShape: number | null;
  readonly iconVariant: string | null;
  readonly netChargesSpent: number;
  readonly remainingUsesAfter: number | null;
  readonly maxCharges: number | null;
}

export interface EconomicItemEntry {
  readonly sequence: number;
  readonly occurredAt: string | null;
  readonly itemInstanceId: string;
  readonly transitionType: string | null;
  readonly chargeSpent: boolean;
  readonly remainingUsesAfter: number | null;
  readonly maxCharges: number | null;
}

export interface EconomicItemsBlock {
  readonly status: EconomicBlockStatus;
  readonly summary: readonly EconomicItemSummary[] | null;
  readonly entries: readonly EconomicItemEntry[] | null;
}

export interface EconomicAccountNow {
  readonly observedAt: string | null;
  readonly currentLives: number | null;
  readonly reservedLives: number | null;
  readonly maxLives: number | null;
  readonly totalBalance: number | null;
}

export interface AttemptEconomicBreakdown {
  readonly attemptId: string;
  readonly source: EconomicBreakdownSource;
  readonly resultRevision: number | null;
  readonly settlementStatus: string | null;
  readonly reversed: boolean | null;
  readonly lives: EconomicLivesBlock | null;
  readonly coins: EconomicCoinsBlock | null;
  readonly items: EconomicItemsBlock | null;
  readonly accountNow: EconomicAccountNow | null;
}

export interface ParsedAttemptEconomicBreakdown {
  readonly kind: 'parsed';
  readonly breakdown: AttemptEconomicBreakdown;
}

export interface StaleRevisionAttemptEconomicBreakdown {
  readonly kind: 'stale-revision';
  readonly attemptId: string;
  readonly expectedRevision: number;
  readonly actualRevision: number | null;
  readonly retryable: true;
}

export interface RejectedAttemptEconomicBreakdown {
  readonly kind: 'rejected';
  readonly reason: 'invalid-payload' | 'unknown-status' | 'attempt-mismatch';
  readonly retryable: false;
}

export interface UnavailableAttemptEconomicBreakdown {
  readonly kind: 'unavailable';
  readonly reason: 'not-found' | 'forbidden' | 'unimplemented';
  readonly retryable: boolean;
}

export interface ErrorAttemptEconomicBreakdown {
  readonly kind: 'error';
  readonly statusCode: number | null;
  readonly retryable: true;
}

export interface TimeoutAttemptEconomicBreakdown {
  readonly kind: 'timeout';
  readonly lastBreakdown: AttemptEconomicBreakdown | null;
  readonly retryable: true;
}

export type AttemptEconomicBreakdownState =
  | ParsedAttemptEconomicBreakdown
  | StaleRevisionAttemptEconomicBreakdown
  | RejectedAttemptEconomicBreakdown
  | UnavailableAttemptEconomicBreakdown
  | ErrorAttemptEconomicBreakdown
  | TimeoutAttemptEconomicBreakdown;

export interface ParseAttemptEconomicBreakdownOptions {
  readonly expectedAttemptId?: string | null;
  readonly expectedRevision?: number | null;
}

function readRecord(raw: unknown): Record<string, unknown> | null {
  if (typeof raw !== 'object' || raw === null || Array.isArray(raw)) {
    return null;
  }
  return raw as Record<string, unknown>;
}

function readOptionalString(value: unknown): string | null | undefined {
  if (value === undefined || value === null) {
    return null;
  }
  if (typeof value !== 'string') {
    return undefined;
  }
  const trimmed = value.trim();
  return trimmed.length > 0 ? trimmed : null;
}

function readOptionalFiniteNumber(value: unknown): number | null | undefined {
  if (value === undefined || value === null) {
    return null;
  }
  if (typeof value !== 'number' || !Number.isFinite(value)) {
    return undefined;
  }
  return Object.is(value, -0) ? 0 : value;
}

function readOptionalIntegerRevision(value: unknown): number | null | undefined {
  if (value === undefined || value === null) {
    return null;
  }
  if (typeof value !== 'number' || !Number.isInteger(value) || value < 0) {
    return undefined;
  }
  return value;
}

function readOptionalBoolean(value: unknown): boolean | null | undefined {
  if (value === undefined || value === null) {
    return null;
  }
  if (typeof value !== 'boolean') {
    return undefined;
  }
  return value;
}

function parseBlockStatus(raw: unknown): EconomicBlockStatus | null {
  if (typeof raw !== 'string' || !BLOCK_STATUSES.has(raw)) {
    return null;
  }
  return raw as EconomicBlockStatus;
}

function parseLivesBlock(
  raw: unknown,
): EconomicLivesBlock | null | 'invalid-payload' | 'unknown-status' {
  if (raw === undefined || raw === null) return null;
  const record = readRecord(raw);
  if (!record) return 'invalid-payload';
  const status = parseBlockStatus(record['status']);
  if (!status) return 'unknown-status';
  const netLifeDelta = readOptionalFiniteNumber(record['net_life_delta']);
  const lifeReason = readOptionalString(record['life_reason']);
  if (netLifeDelta === undefined || lifeReason === undefined) {
    return 'invalid-payload';
  }
  if (status === 'CONFIRMED') {
    if (netLifeDelta === null) return 'invalid-payload';
    return { status, netLifeDelta, lifeReason };
  }
  if (netLifeDelta !== null || lifeReason !== null) {
    return 'invalid-payload';
  }
  return { status, netLifeDelta: null, lifeReason: null };
}

function parseCoinsBlock(
  raw: unknown,
): EconomicCoinsBlock | null | 'invalid-payload' | 'unknown-status' {
  if (raw === undefined || raw === null) return null;
  const record = readRecord(raw);
  if (!record) return 'invalid-payload';
  const status = parseBlockStatus(record['status']);
  if (!status) return 'unknown-status';
  const netAmount = readOptionalFiniteNumber(record['net_amount']);
  if (netAmount === undefined) {
    return 'invalid-payload';
  }
  if (status === 'CONFIRMED') {
    if (netAmount === null) return 'invalid-payload';
    return { status, netAmount };
  }
  if (netAmount !== null) {
    return 'invalid-payload';
  }
  return { status, netAmount: null };
}

function parseItemSummary(raw: unknown): EconomicItemSummary | null {
  const record = readRecord(raw);
  if (!record) return null;
  const itemInstanceId = readOptionalString(record['item_instance_id']);
  const itemName = readOptionalString(record['item_name']);
  const itemType = readOptionalString(record['item_type']);
  const itemEffect = readOptionalString(record['item_effect']);
  const iconShape = readOptionalFiniteNumber(record['icon_shape']);
  const iconVariant = readOptionalString(record['icon_variant']);
  const netChargesSpent = readOptionalFiniteNumber(record['net_charges_spent']);
  const remainingUsesAfter = readOptionalFiniteNumber(record['remaining_uses_after']);
  const maxCharges = readOptionalFiniteNumber(record['max_charges']);
  if (
    !itemInstanceId ||
    itemName === undefined ||
    itemType === undefined ||
    itemEffect === undefined ||
    iconShape === undefined ||
    iconVariant === undefined ||
    netChargesSpent === undefined ||
    netChargesSpent === null ||
    remainingUsesAfter === undefined ||
    maxCharges === undefined
  ) {
    return null;
  }
  return {
    itemInstanceId,
    itemName,
    itemType,
    itemEffect,
    iconShape,
    iconVariant,
    netChargesSpent,
    remainingUsesAfter,
    maxCharges,
  };
}

function parseItemEntry(raw: unknown): EconomicItemEntry | null {
  const record = readRecord(raw);
  if (!record) return null;
  const sequence = readOptionalFiniteNumber(record['sequence']);
  const occurredAt = readOptionalString(record['occurred_at']);
  const itemInstanceId = readOptionalString(record['item_instance_id']);
  const transitionType = readOptionalString(record['transition_type']);
  const chargeSpent = readOptionalBoolean(record['charge_spent']);
  const remainingUsesAfter = readOptionalFiniteNumber(record['remaining_uses_after']);
  const maxCharges = readOptionalFiniteNumber(record['max_charges']);
  if (
    sequence === undefined ||
    sequence === null ||
    occurredAt === undefined ||
    !itemInstanceId ||
    transitionType === undefined ||
    chargeSpent === undefined ||
    chargeSpent === null ||
    remainingUsesAfter === undefined ||
    maxCharges === undefined
  ) {
    return null;
  }
  return {
    sequence,
    occurredAt,
    itemInstanceId,
    transitionType,
    chargeSpent,
    remainingUsesAfter,
    maxCharges,
  };
}

function parseItemsBlock(
  raw: unknown,
): EconomicItemsBlock | null | 'invalid-payload' | 'unknown-status' {
  if (raw === undefined || raw === null) return null;
  const record = readRecord(raw);
  if (!record) return 'invalid-payload';
  const status = parseBlockStatus(record['status']);
  if (!status) return 'unknown-status';
  const rawSummary = record['summary'];
  const rawEntries = record['entries'];
  if (status !== 'CONFIRMED') {
    if (
      (rawSummary !== undefined && rawSummary !== null) ||
      (rawEntries !== undefined && rawEntries !== null)
    ) {
      return 'invalid-payload';
    }
    return { status, summary: null, entries: null };
  }
  if (!Array.isArray(rawSummary) || !Array.isArray(rawEntries)) {
    return 'invalid-payload';
  }
  const summary: EconomicItemSummary[] = [];
  for (const item of rawSummary) {
    const parsed = parseItemSummary(item);
    if (!parsed) return 'invalid-payload';
    summary.push(parsed);
  }
  const entries: EconomicItemEntry[] = [];
  for (const item of rawEntries) {
    const parsed = parseItemEntry(item);
    if (!parsed) return 'invalid-payload';
    entries.push(parsed);
  }
  return { status, summary, entries };
}

function parseAccountNow(raw: unknown): EconomicAccountNow | null | 'invalid-payload' {
  if (raw === undefined || raw === null) return null;
  const record = readRecord(raw);
  if (!record) return 'invalid-payload';
  const observedAt = readOptionalString(record['observed_at']);
  const currentLives = readOptionalFiniteNumber(record['current_lives']);
  const reservedLives = readOptionalFiniteNumber(record['reserved_lives']);
  const maxLives = readOptionalFiniteNumber(record['max_lives']);
  const totalBalance = readOptionalFiniteNumber(record['total_balance']);
  if (
    observedAt === undefined ||
    currentLives === undefined ||
    reservedLives === undefined ||
    maxLives === undefined ||
    totalBalance === undefined
  ) {
    return 'invalid-payload';
  }
  return { observedAt, currentLives, reservedLives, maxLives, totalBalance };
}

/**
 * Validates and normalizes the Motor `/attempts/{attemptId}/economic-breakdown` payload.
 * Strict `snake_case` only; unknown `source` or block `status` is rejected.
 */
export function parseAttemptEconomicBreakdown(
  raw: unknown,
  options: ParseAttemptEconomicBreakdownOptions = {},
): AttemptEconomicBreakdownState {
  const record = readRecord(raw);
  if (!record) {
    return { kind: 'rejected', reason: 'invalid-payload', retryable: false };
  }

  const rawAttemptId = readOptionalString(record['attempt_id']);
  const expectedAttemptId = readOptionalString(options.expectedAttemptId);
  if (!rawAttemptId) {
    return { kind: 'rejected', reason: 'invalid-payload', retryable: false };
  }
  if (expectedAttemptId && rawAttemptId !== expectedAttemptId) {
    return { kind: 'rejected', reason: 'attempt-mismatch', retryable: false };
  }

  const attemptId = rawAttemptId;

  const rawSource = record['source'];
  if (typeof rawSource !== 'string' || !SOURCES.has(rawSource)) {
    return { kind: 'rejected', reason: 'unknown-status', retryable: false };
  }
  const source = rawSource as EconomicBreakdownSource;

  const resultRevision = readOptionalIntegerRevision(record['result_revision']);
  const settlementStatus = readOptionalString(record['settlement_status']);
  const reversed = readOptionalBoolean(record['reversed']);
  if (resultRevision === undefined || settlementStatus === undefined || reversed === undefined) {
    return { kind: 'rejected', reason: 'invalid-payload', retryable: false };
  }

  const lives = parseLivesBlock(record['lives']);
  if (lives === 'invalid-payload' || lives === 'unknown-status') {
    return { kind: 'rejected', reason: lives, retryable: false };
  }
  const coins = parseCoinsBlock(record['coins']);
  if (coins === 'invalid-payload' || coins === 'unknown-status') {
    return { kind: 'rejected', reason: coins, retryable: false };
  }
  const items = parseItemsBlock(record['items']);
  if (items === 'invalid-payload' || items === 'unknown-status') {
    return { kind: 'rejected', reason: items, retryable: false };
  }
  const accountNow = parseAccountNow(record['account_now']);
  if (accountNow === 'invalid-payload') {
    return { kind: 'rejected', reason: 'invalid-payload', retryable: false };
  }

  if (source === 'DISABLED' || source === 'UNAVAILABLE' || source === 'MISMATCH') {
    if (
      reversed !== null ||
      lives !== null ||
      coins !== null ||
      items !== null ||
      accountNow !== null
    ) {
      return { kind: 'rejected', reason: 'invalid-payload', retryable: false };
    }
  } else if (source === 'PENDING_CLOSURE') {
    if (
      reversed !== null ||
      lives?.status !== 'PENDING' ||
      coins?.status !== 'PENDING' ||
      items?.status !== 'PENDING' ||
      accountNow !== null
    ) {
      return { kind: 'rejected', reason: 'invalid-payload', retryable: false };
    }
  } else if (lives === null || coins === null || items === null) {
    return { kind: 'rejected', reason: 'invalid-payload', retryable: false };
  }

  const expectedRevision = options.expectedRevision ?? null;
  if (
    source === 'ACCOUNTING' &&
    expectedRevision !== null &&
    expectedRevision !== undefined &&
    resultRevision !== null &&
    resultRevision !== expectedRevision
  ) {
    return {
      kind: 'stale-revision',
      attemptId,
      expectedRevision,
      actualRevision: resultRevision,
      retryable: true,
    };
  }

  return {
    kind: 'parsed',
    breakdown: {
      attemptId,
      source,
      resultRevision,
      settlementStatus,
      reversed,
      lives,
      coins,
      items,
      accountNow,
    },
  };
}

/** Whether any block in the breakdown is still `PENDING` or the source is `PENDING_CLOSURE`. */
export function hasPendingEconomicBlocks(breakdown: AttemptEconomicBreakdown): boolean {
  if (breakdown.source === 'PENDING_CLOSURE') return true;
  if (breakdown.source !== 'ACCOUNTING') return false;
  return (
    breakdown.lives?.status === 'PENDING' ||
    breakdown.coins?.status === 'PENDING' ||
    breakdown.items?.status === 'PENDING'
  );
}

/** Filters economic breakdown item summaries to those that spent at least one charge. */
export function spentBreakdownItems(
  items: readonly EconomicItemSummary[] | null | undefined,
): readonly EconomicItemSummary[] {
  return (items ?? []).filter(item => item.netChargesSpent > 0);
}

/**
 * Derives the {@link AttemptLifeOutcomeState} gate from Motor's shared economic breakdown so
 * result pages do not make a redundant `/life-outcome` request when breakdown is enabled.
 */
export function lifeOutcomeStateFromBreakdown(
  breakdown: AttemptEconomicBreakdown,
): AttemptLifeOutcomeState {
  if (breakdown.source === 'UNAVAILABLE' || breakdown.source === 'MISMATCH') {
    return { kind: 'error', statusCode: null, retryable: true };
  }
  if (breakdown.source === 'PENDING_CLOSURE' || breakdown.lives?.status === 'PENDING') {
    return {
      kind: 'pending',
      attemptId: breakdown.attemptId,
      status: 'PENDING',
      pendingReason: null,
      lifeDelta: null,
      reason: null,
      resultRevision: breakdown.resultRevision,
      confirmedAt: null,
    };
  }
  if (breakdown.lives?.status === 'UNKNOWN') {
    return {
      kind: 'confirmed',
      attemptId: breakdown.attemptId,
      status: 'UNVERIFIED',
      outcome: 'unknown',
      lifeDelta: null,
      reason: null,
      resultRevision: breakdown.resultRevision,
      confirmedAt: null,
    };
  }
  const delta = breakdown.lives?.netLifeDelta ?? 0;
  return {
    kind: 'confirmed',
    attemptId: breakdown.attemptId,
    status: delta < 0 ? 'CONFIRMED_LOSS' : 'CONFIRMED_NO_LOSS',
    outcome: delta < 0 ? 'loss' : 'no-loss',
    lifeDelta: delta,
    reason: breakdown.lives?.lifeReason ?? null,
    resultRevision: breakdown.resultRevision,
    confirmedAt: null,
  };
}
