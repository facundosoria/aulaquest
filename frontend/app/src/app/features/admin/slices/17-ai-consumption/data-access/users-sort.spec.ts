import { COURSE_UUID, MOCK_COURSE_POOL, MOCK_STUDENT } from './ai-consumption-users.fixture';
import { UserConsumption, UsersConsumption } from './ai-consumption.models';
import { compareUsd } from './decimal-usd';
import { mergeUsersPages, toUsersSort } from './users-sort';

/** A student row with the given id and figures. */
function row(userId: string, overrides: Partial<UserConsumption> = {}): UserConsumption {
  return { ...MOCK_STUDENT, userId, ...overrides };
}

describe('toUsersSort', () => {
  it('toUsersSort_professorsTableKeys_readAsTheSharedColumns', () => {
    // GIVEN
    const emitted = [
      ['cost', 'asc'],
      ['professor', 'desc'],
      ['tokens', 'asc'],
    ];

    // WHEN
    const sorts = emitted.map(([key, direction]) => toUsersSort(key, direction));

    // THEN
    expect(sorts).toEqual([
      { key: 'consumed', direction: 'asc' },
      { key: 'user', direction: 'desc' },
      { key: 'tokens', direction: 'asc' },
    ]);
  });

  it('toUsersSort_columnThatDoesNotSort_returnsNull', () => {
    // GIVEN
    const key = 'detail';

    // WHEN
    const sort = toUsersSort(key, 'asc');

    // THEN
    expect(sort).toBeNull();
  });
});

describe('compareUsd', () => {
  it('compareUsd_amounts_comparesExactlyAndPutsUnreadableLast', () => {
    // GIVEN
    const amounts = ['n/a', '10.0000', '9.5000', '0.0013'];

    // WHEN
    const sorted = [...amounts].sort(compareUsd);

    // THEN
    expect(sorted).toEqual(['0.0013', '9.5000', '10.0000', 'n/a']);
  });
});

describe('mergeUsersPages', () => {
  function page(items: UserConsumption[], number: number): UsersConsumption {
    return {
      role: 'STUDENT',
      includeNonAi: false,
      estimated: true,
      items,
      coursePools: [MOCK_COURSE_POOL],
      page: { number, size: 100, totalItems: 3, totalPages: 2 },
    };
  }

  it('mergeUsersPages_twoPages_keepsEveryRowInOrderAndEachPoolOnce', () => {
    // GIVEN
    const pages = [page([row('a'), row('b')], 0), page([row('c')], 1)];

    // WHEN
    const merged = mergeUsersPages(pages);

    // THEN
    expect(merged.items.map(item => item.userId)).toEqual(['a', 'b', 'c']);
    expect(merged.coursePools.map(pool => pool.courseCohortId)).toEqual([COURSE_UUID]);
    expect(merged.page).toEqual({ number: 0, size: 3, totalItems: 3, totalPages: 1 });
  });
});
