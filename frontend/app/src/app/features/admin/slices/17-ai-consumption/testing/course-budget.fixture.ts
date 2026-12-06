/** OpenAPI 4.31.1 wire fixtures; no runtime conversion or derived student balances. */
export const BUDGET_COURSE = '11111111-1111-4111-8111-111111111111';
export const OTHER_BUDGET_COURSE = '22222222-2222-4222-8222-222222222222';

interface WireCreditAmount {
  credits: string;
  exact_credits: string;
}

interface WireCourseBudget {
  course_cohort_id: string;
  total_usd: string;
  allocated_usd: string;
  available_usd: string;
  consumed_usd: string;
  version: number;
  enforcement: string;
}

interface WireCourseCreditPool {
  course_cohort_id: string;
  unit: string;
  policy_version: string;
  version: number;
  configured: boolean;
  as_of: string;
  total: WireCreditAmount;
  allocated: WireCreditAmount;
  committed_outside_allocations: WireCreditAmount;
  available: WireCreditAmount;
  distributable_credits: string;
}

export function budgetFixture(
  course = BUDGET_COURSE,
  total = '10.0000',
  version = 1,
): WireCourseBudget {
  return {
    course_cohort_id: course,
    total_usd: total,
    allocated_usd: version === 0 ? '0.0000' : '3.0000',
    available_usd: version === 0 ? '0.0000' : '7.0000',
    consumed_usd: '1.0000',
    version,
    enforcement: 'INFORMATIVE',
  };
}

export function poolFixture(course = BUDGET_COURSE, version = 1): WireCourseCreditPool {
  return {
    course_cohort_id: course,
    unit: 'CREDITS',
    policy_version: 'CREDITS_V1',
    version,
    configured: version > 0,
    as_of: '2026-10-27T00:00:00Z',
    total:
      version === 0
        ? { credits: '0', exact_credits: '0.000' }
        : { credits: '1000000', exact_credits: '1000000.000' },
    allocated:
      version === 0
        ? { credits: '0', exact_credits: '0.000' }
        : { credits: '300000', exact_credits: '300000.000' },
    committed_outside_allocations:
      version === 0
        ? { credits: '0', exact_credits: '0.000' }
        : { credits: '100000', exact_credits: '100000.000' },
    available:
      version === 0
        ? { credits: '0', exact_credits: '0.000' }
        : { credits: '600000', exact_credits: '600000.000' },
    distributable_credits: version === 0 ? '0' : '600000',
  };
}
