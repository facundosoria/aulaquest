import { UserAccounting } from '../../accounting/data-access/accounting.models';

/** The part of the shared accounting resource the balance reads. */
interface AccountingSource {
  value(): UserAccounting | undefined;
  error(): unknown;
}

/**
 * Coins of the student in one course, read from the shared accounting resource
 * (the one the wallet uses, so it costs no request): `undefined` while it loads,
 * `null` when it failed or leaves the course out.
 */
export function courseBalance(
  accounting: AccountingSource,
  courseId: string | undefined,
): number | null | undefined {
  if (accounting.error()) {
    return null;
  }
  const user = accounting.value();
  if (!user || courseId === undefined) {
    return undefined;
  }
  return user.courses.find(course => course.courseId === courseId)?.coins ?? null;
}
