import {
  CohortRosterPageResponse,
  RosterStudent,
  toCohortRosterPaginatedResponse,
} from './roster.models';

describe('roster.models', () => {
  const students: RosterStudent[] = [
    {
      institutionalEmail: 'usuario74@example.com',
      studentNumber: '11999',
      originChannel: 'CSV_PROFESOR',
      status: 'APPROVED',
    },
    {
      institutionalEmail: 'usuario75@example.com',
      studentNumber: '11998',
      originChannel: 'MANUAL_PROFESOR',
      status: 'APPROVED',
    },
  ];

  describe('toCohortRosterPaginatedResponse', () => {
    it('adapts a complete paginated payload', () => {
      const raw: CohortRosterPageResponse = {
        content: students,
        page: 1,
        size: 10,
        totalElements: 22,
        totalPages: 3,
      };

      const result = toCohortRosterPaginatedResponse(raw);

      expect(result.data.length).toBe(2);
      expect(result.data[0].institutionalEmail).toBe('usuario74@example.com');
      expect(result.data[1]).toEqual({
        institutionalEmail: 'usuario75@example.com',
        studentNumber: '11998',
        originChannel: 'MANUAL_PROFESOR',
        status: 'APPROVED',
      });
      expect(result.pagination).toEqual({
        page: 1,
        pageSize: 10,
        totalItems: 22,
        totalPages: 3,
      });
      expect(result.success).toBe(true);
      expect(typeof result.timestamp).toBe('string');
    });

    it('provides safe defaults when the raw response is undefined', () => {
      const result = toCohortRosterPaginatedResponse(undefined);

      expect(result.data).toEqual([]);
      expect(result.pagination.page).toBe(0);
      expect(result.pagination.pageSize).toBe(10);
      expect(result.pagination.totalItems).toBe(0);
      expect(result.pagination.totalPages).toBe(0);
    });

    it('derives totalItems and totalPages from content when metadata is missing', () => {
      const raw = {
        content: students,
        page: 0,
        size: 10,
      } as unknown as CohortRosterPageResponse;

      const result = toCohortRosterPaginatedResponse(raw);

      expect(result.pagination.totalItems).toBe(2);
      expect(result.pagination.totalPages).toBe(1);
    });
  });
});
