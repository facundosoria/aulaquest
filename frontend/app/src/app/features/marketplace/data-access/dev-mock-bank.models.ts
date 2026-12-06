/**
 * Balance of the caller in the mock Bank of tpi-market (dev only).
 * `balance` is `null` when the mock Bank is unlimited for that caller.
 */
export interface MockBankBalance {
  studentId: string;
  courseId: string;
  balance: number | null;
  unlimited: boolean;
}
