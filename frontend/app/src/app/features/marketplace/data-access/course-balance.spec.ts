import { UserAccounting } from '../../accounting/data-access/accounting.models';
import { courseBalance } from './course-balance';

function source(value: UserAccounting | undefined, error?: unknown) {
  return { value: () => value, error: () => error };
}

const ACCOUNTING = {
  userId: 'u-1',
  courses: [
    { courseId: 'c-1', coins: 120 },
    { courseId: 'c-2', coins: 0 },
  ],
} as unknown as UserAccounting;

describe('courseBalance', () => {
  it('is undefined while the accounting loads', () => {
    expect(courseBalance(source(undefined), 'c-1')).toBeUndefined();
  });

  it('reads the coins of the course', () => {
    expect(courseBalance(source(ACCOUNTING), 'c-1')).toBe(120);
    expect(courseBalance(source(ACCOUNTING), 'c-2')).toBe(0);
  });

  it('is null when the accounting failed, whatever it still holds', () => {
    expect(courseBalance(source(ACCOUNTING, new Error('down')), 'c-1')).toBeNull();
  });

  it('is null when the course is not in the accounting', () => {
    expect(courseBalance(source(ACCOUNTING), 'c-9')).toBeNull();
  });

  it('is undefined while there is no course yet', () => {
    expect(courseBalance(source(ACCOUNTING), undefined)).toBeUndefined();
  });
});
