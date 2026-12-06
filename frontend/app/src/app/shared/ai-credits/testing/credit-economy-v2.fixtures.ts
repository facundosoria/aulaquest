/**
 * Synthetic wire payloads (snake_case, as llm-service sends them) of the credit economy V2, for
 * specs only. The MANAGED story is the pilot fixture: 100,000 historical credits split into 20,000
 * institutional and healthy, 40,000 free teacher-funded frozen and 40,000 purchased teacher-funded
 * frozen. Every identifier is invented and none is a real lot, hold, credential or order.
 */

export const FIXTURE_COHORT = '11111111-1111-4111-8111-111111111111';
export const FIXTURE_STUDENT = '22222222-2222-4222-8222-222222222222';
export const FIXTURE_ORDER = 'market-order-0001';

type WireRow = Record<string, unknown>;

function row(
  funding: string,
  acquisition: string,
  backing: string,
  amounts: { assigned: string; reserved?: string; usable: string; frozen: string },
): WireRow {
  const restricted = backing !== 'ACTIVE';
  return {
    funding,
    acquisition,
    backing,
    reason: restricted ? 'BACKING_INVALID' : null,
    restricted_at: restricted ? '2026-11-10T12:00:00Z' : null,
    assigned: amounts.assigned,
    consumed: '0.000',
    reserved: amounts.reserved ?? '0.000',
    usable: amounts.usable,
    frozen_unreserved: amounts.frozen,
  };
}

function position(
  mode: string | undefined,
  balance: { assigned: string; available: string; usable: string; reserved?: string },
  restrictions: {
    frozen: string;
    purchasedFrozen: string;
    frozenUnreserved: string;
    reason: string | null;
  },
  breakdown: WireRow[],
  purchases: WireRow[],
): WireRow {
  return {
    course_cohort_id: FIXTURE_COHORT,
    student_id: FIXTURE_STUDENT,
    ...(mode === undefined ? {} : { mode }),
    policy_version: 'CREDITS_V1',
    balance: {
      assigned: balance.assigned,
      consumed: '0.000',
      reserved: balance.reserved ?? '0.000',
      available: balance.available,
      usable: balance.usable,
    },
    acquired: {
      gross: '40000.000',
      prior_consumption: '0.000',
      reserved: '0.000',
      free: '0.000',
      protected_total: '0.000',
    },
    restrictions: {
      frozen: restrictions.frozen,
      purchased_frozen: restrictions.purchasedFrozen,
      reason: restrictions.reason,
      frozen_unreserved: restrictions.frozenUnreserved,
    },
    reduction: { minimum_absolute: '0.000', maximum: '0.000' },
    breakdown,
    purchases,
  };
}

const deliveredPurchase = {
  order_id: FIXTURE_ORDER,
  delivered: '40000.000',
  withdrawn: '0.000',
  remaining: '40000.000',
  technically_eligible: true,
  disposition: null,
};

/** 100,000 historical: 20,000 spendable and 80,000 frozen (40,000 free + 40,000 purchased). */
export const MANAGED_FROZEN_POSITION = position(
  'MANAGED',
  { assigned: '100000.000', available: '100000.000', usable: '20000.000' },
  {
    frozen: '80000.000',
    purchasedFrozen: '40000.000',
    frozenUnreserved: '80000.000',
    reason: 'BACKING_INVALID',
  },
  [
    row('ADMIN', 'FREE', 'ACTIVE', { assigned: '20000.000', usable: '20000.000', frozen: '0.000' }),
    row('TEACHER', 'FREE', 'FROZEN', {
      assigned: '40000.000',
      usable: '0.000',
      frozen: '40000.000',
    }),
    row('TEACHER', 'DIRECT_PURCHASE', 'FROZEN', {
      assigned: '40000.000',
      usable: '0.000',
      frozen: '40000.000',
    }),
  ],
  [deliveredPurchase],
);

/** After the purchased 40,000 are withdrawn: 20,000 spendable and 40,000 free still frozen. */
export const MANAGED_WITHDRAWN_POSITION = position(
  'MANAGED',
  { assigned: '60000.000', available: '60000.000', usable: '20000.000' },
  {
    frozen: '40000.000',
    purchasedFrozen: '0.000',
    frozenUnreserved: '40000.000',
    reason: 'BACKING_INVALID',
  },
  [
    row('ADMIN', 'FREE', 'ACTIVE', { assigned: '20000.000', usable: '20000.000', frozen: '0.000' }),
    row('TEACHER', 'FREE', 'FROZEN', {
      assigned: '40000.000',
      usable: '0.000',
      frozen: '40000.000',
    }),
  ],
  [
    {
      ...deliveredPurchase,
      withdrawn: '40000.000',
      remaining: '0.000',
      technically_eligible: false,
      disposition: 'WITHDRAWN_AFTER_DELIVERY',
    },
  ],
);

/** After the backing is substituted: 60,000 spendable; the withdrawn 40,000 never come back. */
export const MANAGED_SUBSTITUTED_POSITION = position(
  'MANAGED',
  { assigned: '60000.000', available: '60000.000', usable: '60000.000' },
  { frozen: '0.000', purchasedFrozen: '0.000', frozenUnreserved: '0.000', reason: null },
  [
    row('ADMIN', 'FREE', 'ACTIVE', { assigned: '20000.000', usable: '20000.000', frozen: '0.000' }),
    row('TEACHER', 'FREE', 'ACTIVE', {
      assigned: '40000.000',
      usable: '40000.000',
      frozen: '0.000',
    }),
  ],
  [
    {
      ...deliveredPurchase,
      withdrawn: '40000.000',
      remaining: '0.000',
      technically_eligible: false,
      disposition: 'WITHDRAWN_AFTER_DELIVERY',
    },
  ],
);

/** A frozen lot that is also partly reserved: 5,000 reserved and 35,000 frozen outside them. */
export const MANAGED_FROZEN_AND_RESERVED_POSITION = position(
  'MANAGED',
  { assigned: '60000.000', available: '55000.000', usable: '20000.000', reserved: '5000.000' },
  {
    frozen: '40000.000',
    purchasedFrozen: '0.000',
    frozenUnreserved: '35000.000',
    reason: 'BACKING_INVALID',
  },
  [
    row('ADMIN', 'FREE', 'ACTIVE', { assigned: '20000.000', usable: '20000.000', frozen: '0.000' }),
    row('TEACHER', 'FREE', 'FROZEN', {
      assigned: '40000.000',
      reserved: '5000.000',
      usable: '0.000',
      frozen: '35000.000',
    }),
  ],
  [],
);

/** A TRACKING cohort: the screens keep the V1 balance. */
export const TRACKING_POSITION = position(
  'TRACKING',
  { assigned: '5000.000', available: '5000.000', usable: '5000.000' },
  { frozen: '0.000', purchasedFrozen: '0.000', frozenUnreserved: '0.000', reason: null },
  [
    row('LEGACY_UNKNOWN', 'LEGACY_UNKNOWN', 'ACTIVE', {
      assigned: '5000.000',
      usable: '5000.000',
      frozen: '0.000',
    }),
  ],
  [],
);

/** A server older than contract 0.5.0: no mode, so no V2 balance is enabled. */
export const MODELESS_POSITION = position(
  undefined,
  { assigned: '5000.000', available: '5000.000', usable: '5000.000' },
  { frozen: '0.000', purchasedFrozen: '0.000', frozenUnreserved: '0.000', reason: null },
  [],
  [],
);

/** `GET /economy` of the MANAGED cohort. */
export const MANAGED_ECONOMY = {
  course_cohort_id: FIXTURE_COHORT,
  mode: 'MANAGED',
  version: 7,
  policy_version: 'CREDITS_V1',
  finances: {
    total: '100000.000',
    institutional: '20000.000',
    teacher: '80000.000',
    assigned: '100000.000',
    market: '40000.000',
    frozen: '80000.000',
    distributable: '0.000',
  },
};

/** `GET /funding/requests/me`: one pending request of the signed-in teacher. */
export const MY_FUNDING_REQUESTS = [
  {
    id: '33333333-3333-4333-8333-333333333333',
    kind: 'TEACHER',
    responsible: '44444444-4444-4444-8444-444444444444',
    requested: '20000.000',
    funded: '0.000',
    approval: 'PENDING',
    backing: 'REVIEW_REQUIRED',
    reason: null,
    version: 1,
  },
];

/** `GET /economy/activation` of a TRACKING cohort that is ready to activate. */
export const READY_ACTIVATION = {
  mode: 'TRACKING',
  version: 3,
  reconciled: true,
  backed: true,
  drained: true,
  configured: true,
};
