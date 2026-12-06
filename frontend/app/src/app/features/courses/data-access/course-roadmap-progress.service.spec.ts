import { HttpContext } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { SKIP_ERROR_TOAST } from '../../../core/http/http-context-tokens';
import { HttpGenericService } from '../../../core/http/http-generic.service';
import { LoggerService } from '../../../core/logger/logger.service';
import { ApiResponse } from '../../../core/models/api-response.model';
import {
  BackendStudentLevel,
  CourseRoadmapProgressService,
  backendLevelToMetrics,
} from './course-roadmap-progress.service';

describe('CourseRoadmapProgressService', () => {
  let service: CourseRoadmapProgressService;
  let httpMock: { get: ReturnType<typeof vi.fn> };
  let loggerMock: { warn: ReturnType<typeof vi.fn> };

  beforeEach(() => {
    httpMock = {
      get: vi.fn(),
    };
    loggerMock = {
      warn: vi.fn(),
    };

    TestBed.configureTestingModule({
      providers: [
        CourseRoadmapProgressService,
        { provide: HttpGenericService, useValue: httpMock },
        { provide: LoggerService, useValue: loggerMock },
      ],
    });

    service = TestBed.inject(CourseRoadmapProgressService);
  });

  describe('backendLevelToMetrics', () => {
    it('converts level data when not max level', () => {
      const data: BackendStudentLevel = {
        level: 2,
        totalXp: 651,
        currentLevelXp: 500,
        nextLevelXp: 1200,
        xpToNextLevel: 549,
        maxLevel: false,
      };

      const metrics = backendLevelToMetrics(data);

      expect(metrics.level).toBe(2);
      expect(metrics.totalXp).toBe(651);
      expect(metrics.currentXp).toBe(151);
      expect(metrics.levelXp).toBe(700);
    });

    it('converts level data when max level', () => {
      const data: BackendStudentLevel = {
        level: 10,
        totalXp: 18000,
        currentLevelXp: 17000,
        nextLevelXp: null,
        xpToNextLevel: null,
        maxLevel: true,
      };

      const metrics = backendLevelToMetrics(data);

      expect(metrics.level).toBe(10);
      expect(metrics.totalXp).toBe(18000);
      expect(metrics.currentXp).toBe(1000);
      expect(metrics.levelXp).toBe(1000);
    });
  });

  describe('getCourseXp', () => {
    it('calls the canonical student me level endpoint and returns mapped metrics', () => {
      const responseData: ApiResponse<BackendStudentLevel> = {
        data: {
          level: 3,
          totalXp: 1350,
          currentLevelXp: 1200,
          nextLevelXp: 2200,
          xpToNextLevel: 850,
          maxLevel: false,
        },
        message: 'ok',
        success: true,
        timestamp: new Date().toISOString(),
      };

      httpMock.get.mockReturnValue(of(responseData));

      let result: unknown;
      service.getCourseXp('cohort-1').subscribe(res => {
        result = res;
      });

      const [endpoint, options] = httpMock.get.mock.calls[0] as [string, { context: HttpContext }];
      expect(endpoint).toBe('/roadmap/courses/cohort-1/students/me/level');
      // Read once per cohort: a failure leaves the XP blank and must not toast once per course.
      expect(options.context.get(SKIP_ERROR_TOAST)).toBe(true);
      expect(result).toEqual({
        totalXp: 1350,
        level: 3,
        currentXp: 150,
        levelXp: 1000,
      });
    });

    it('logs a warning and returns null when http call fails', () => {
      const error = new Error('500 Internal error');
      httpMock.get.mockReturnValue(throwError(() => error));

      let result: unknown;
      service.getCourseXp('cohort-2').subscribe(res => {
        result = res;
      });

      expect(loggerMock.warn).toHaveBeenCalledWith(
        'Could not load level for cohort cohort-2',
        error,
      );
      expect(result).toBeNull();
    });
  });
});
