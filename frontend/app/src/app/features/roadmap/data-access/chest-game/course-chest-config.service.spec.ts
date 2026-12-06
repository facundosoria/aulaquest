import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { SKIP_ERROR_TOAST } from '../../../../core/http';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import type { ApiResponse } from '../../../../core/models/api-response.model';
import type { CourseChestConfig } from '../../domain/chest-game';
import { CourseChestConfigService } from './course-chest-config.service';

describe('CourseChestConfigService', () => {
  let service: CourseChestConfigService;
  let httpTesting: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        CourseChestConfigService,
      ],
    });
    service = TestBed.inject(CourseChestConfigService);
    httpTesting = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpTesting.verify();
  });

  it('fetches course chest config via GET /api/roadmap/courses/{courseId}/chest-game/config and maps snake_case wire keys', () => {
    let result: CourseChestConfig | undefined;
    service.fetch('course-101').subscribe(c => (result = c));

    const req = httpTesting.expectOne('/api/roadmap/courses/course-101/chest-game/config');
    expect(req.request.method).toBe('GET');
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);

    const wireResponse: ApiResponse<{
      enabled: boolean;
      reward_coins: number;
      cooldown_hours: number;
      jitter_percent: number;
      expiration_hours: number | null;
    }> = {
      success: true,
      timestamp: '2026-11-01T12:00:00Z',
      data: {
        enabled: true,
        reward_coins: 5,
        cooldown_hours: 12,
        jitter_percent: 25,
        expiration_hours: 2,
      },
    };
    req.flush(wireResponse);

    expect(result).toEqual({
      enabled: true,
      rewardCoins: 5,
      cooldownHours: 12,
      jitterPercent: 25,
      expirationHours: 2,
    });
  });

  it('saves course chest config via PUT sending snake_case on the wire and reading camelCase back', () => {
    let result: CourseChestConfig | undefined;
    const update = {
      enabled: true,
      rewardCoins: 4,
      cooldownHours: 8,
      jitterPercent: 40,
      expirationHours: null,
    };
    service.save('course-101', update).subscribe(c => (result = c));

    const req = httpTesting.expectOne('/api/roadmap/courses/course-101/chest-game/config');
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({
      enabled: true,
      reward_coins: 4,
      cooldown_hours: 8,
      jitter_percent: 40,
      expiration_hours: null,
    });
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);

    const wireResponse: ApiResponse<{
      enabled: boolean;
      reward_coins: number;
      cooldown_hours: number;
      jitter_percent: number;
      expiration_hours: number | null;
    }> = {
      success: true,
      timestamp: '2026-11-01T12:00:00Z',
      data: {
        enabled: true,
        reward_coins: 4,
        cooldown_hours: 8,
        jitter_percent: 40,
        expiration_hours: null,
      },
    };
    req.flush(wireResponse);

    expect(result).toEqual({
      enabled: true,
      rewardCoins: 4,
      cooldownHours: 8,
      jitterPercent: 40,
      expirationHours: null,
    });
  });
});
