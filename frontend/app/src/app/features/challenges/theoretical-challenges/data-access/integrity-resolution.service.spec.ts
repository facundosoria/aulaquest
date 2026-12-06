import { TestBed } from '@angular/core/testing';
import { HttpContext } from '@angular/common/http';
import { of } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';

import { HttpGenericService, SKIP_ERROR_TOAST } from '../../../../core/http';

import { IntegrityResolution } from './integrity-resolution.models';
import {
  INTEGRITY_PATH,
  IntegrityResolutionService,
  integrityFlagEndpoint,
} from './integrity-resolution.service';

describe('integrity resolution endpoints (HU116)', () => {
  it('lives under the professor corrections path', () => {
    expect(INTEGRITY_PATH).toBe('/theoretical-challenge/corrections/integrity');
  });

  it('resolves one alert of one evaluation by its ids alone (HU116)', () => {
    expect(integrityFlagEndpoint('eval-1', 'flag-9')).toBe(
      '/theoretical-challenge/corrections/integrity/eval-1/flags/flag-9',
    );
  });
});

describe('IntegrityResolutionService.resolve (HU116)', () => {
  const RESOLUTION: IntegrityResolution = {
    flagId: 'flag-9',
    status: 'CONFIRMED',
    gradeBefore: 80,
    gradeAfter: 60,
    resolvedFlags: ['flag-9'],
  };

  it('patches the decision and its reason, and nothing about who decides', () => {
    const patchSpy = vi.fn().mockReturnValue(of(RESOLUTION));
    TestBed.configureTestingModule({
      providers: [
        IntegrityResolutionService,
        { provide: HttpGenericService, useValue: { patch: patchSpy } },
      ],
    });

    const result = TestBed.inject(IntegrityResolutionService).resolve('eval-1', 'flag-9', {
      action: 'ANNUL_ITEM',
      reason: 'El alumno pegó el enunciado completo',
    });

    expect(patchSpy).toHaveBeenCalledWith(
      '/theoretical-challenge/corrections/integrity/eval-1/flags/flag-9',
      { action: 'ANNUL_ITEM', reason: 'El alumno pegó el enunciado completo' },
      expect.anything(),
    );
    const options = patchSpy.mock.calls[0][2] as { context: HttpContext };
    expect(options.context.get(SKIP_ERROR_TOAST)).toBe(true);
    result.subscribe(resolution => expect(resolution.gradeAfter).toBe(60));
  });
});
