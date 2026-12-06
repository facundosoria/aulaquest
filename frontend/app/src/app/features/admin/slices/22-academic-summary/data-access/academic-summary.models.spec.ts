import { describe, expect, it } from 'vitest';

import { ReportRow } from '../../../data-access/reports.models';
import { mapReportRowToAcademicCourse } from './academic-summary.models';

describe('academic-summary.models', () => {
  describe('mapReportRowToAcademicCourse', () => {
    it('maps valid report row and values accurately', () => {
      const row: ReportRow = {
        dimensions: { COURSE: 'course-123' },
        values: {
          ACTIVE_STUDENTS: 25,
          APPROVAL_RATE: 88,
          FAILURE_RATE: 12,
          PROMOTION_RATE: 70,
          DROPOUT_RATE: 5,
          LATE_SUBMISSIONS: 3,
        },
      };

      const result = mapReportRowToAcademicCourse(row, 'Laboratorio IV');

      expect(result).toEqual({
        courseId: 'course-123',
        courseName: 'Laboratorio IV',
        activeStudents: 25,
        approvalRate: 88,
        failureRate: 12,
        promotionRate: 70,
        dropoutRate: 5,
        lateSubmissions: 3,
      });
    });

    it('falls back to courseId when friendly name is not supplied', () => {
      const row: ReportRow = {
        dimensions: { COURSE: 'course-999' },
        values: {},
      };

      const result = mapReportRowToAcademicCourse(row);

      expect(result.courseName).toBe('course-999');
      expect(result.activeStudents).toBeNull();
      expect(result.approvalRate).toBeNull();
    });
  });
});
