import { HttpResourceOptions, HttpResourceRef, HttpResourceRequest } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';

import { describe, expect, it } from 'vitest';

import { HttpGenericService } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';

import { WELLBEING_CURRENT_DTO } from './wellbeing.fixtures';
import type { Wellbeing } from './wellbeing.models';
import { WellbeingService } from './wellbeing.service';

class HttpStub {
  request: (() => string | HttpResourceRequest | undefined) | null = null;
  parse: ((value: unknown) => Wellbeing) | null = null;

  resource<T>(
    requestFn: () => string | HttpResourceRequest | undefined,
    options?: HttpResourceOptions<T, unknown>,
  ): HttpResourceRef<T | undefined> {
    this.request = requestFn;
    this.parse = (options?.parse as ((value: unknown) => Wellbeing) | undefined) ?? null;
    return {} as HttpResourceRef<T | undefined>;
  }
}

describe('WellbeingService', () => {
  function setup(): { service: WellbeingService; http: HttpStub } {
    const http = new HttpStub();
    TestBed.configureTestingModule({
      providers: [WellbeingService, { provide: HttpGenericService, useValue: http }],
    });
    return { service: TestBed.inject(WellbeingService), http };
  }

  it('reads the own wellbeing of the course without a student id', () => {
    const { service, http } = setup();

    service.getMyWellbeing(() => 'course-1');

    const request = http.request?.();
    expect(request).toMatchObject({
      url: '/api/notifications/cursos/course-1/bienestar/me',
    });
    expect(typeof request === 'object' ? request.context?.get(SKIP_ERROR_TOAST) : undefined).toBe(
      true,
    );
  });

  it('does not request anything while the course id is missing', () => {
    const { service, http } = setup();

    service.getMyWellbeing(() => undefined);

    expect(http.request?.()).toBeUndefined();
  });

  it('maps the wire payload with the resource parse function', () => {
    const { service, http } = setup();

    service.getMyWellbeing(() => 'course-1');

    expect(http.parse?.(WELLBEING_CURRENT_DTO).score).toBe(64);
  });
});
