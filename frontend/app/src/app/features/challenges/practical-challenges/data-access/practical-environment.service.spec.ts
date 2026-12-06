import { HttpContext } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { HttpGenericService, SKIP_ERROR_TOAST } from '../../../../core/http';
import { I18nPort } from '../../../../core/i18n';
import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import {
  PracticalEnvironmentService,
  practicalEnvironmentEndpoint,
} from './practical-environment.service';

describe('PracticalEnvironmentService', () => {
  type ResourceRequest =
    string | { url: string; params?: Record<string, string>; context?: HttpContext } | undefined;
  const resourceCallbacks: (() => ResourceRequest)[] = [];
  const reload = vi.fn();
  const httpStub = {
    resource: (callback: () => ResourceRequest): { reload: typeof reload } => {
      resourceCallbacks.push(callback);
      return { reload };
    },
  };

  beforeEach(() => {
    resourceCallbacks.length = 0;
    reload.mockClear();
    TestBed.configureTestingModule({
      providers: [provideFakeI18n(), { provide: HttpGenericService, useValue: httpStub }],
    });
  });

  it('reads the public environment quietly, in the active language', () => {
    TestBed.inject(PracticalEnvironmentService);

    expect(practicalEnvironmentEndpoint()).toBe(
      '/practical-challenge/public/assessment/environment',
    );
    const request = resourceCallbacks[0]?.();
    if (typeof request !== 'object' || request === undefined) {
      throw new Error('Expected a declarative environment request');
    }
    expect(request.url).toBe(practicalEnvironmentEndpoint());
    expect(request.params).toEqual({ lang: 'es' });
    expect(request.context).toBeInstanceOf(HttpContext);
    expect(request.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('retries the environment resource on request', () => {
    const service = TestBed.inject(PracticalEnvironmentService);

    service.reload();

    expect(reload).toHaveBeenCalledOnce();
  });

  it('re-fetches the environment when the language changes', async () => {
    TestBed.inject(PracticalEnvironmentService);
    const i18n = TestBed.inject(I18nPort);

    const initial = resourceCallbacks[0]?.();
    if (typeof initial !== 'object' || initial === undefined) {
      throw new Error('Expected a declarative environment request');
    }
    expect(initial.params).toEqual({ lang: 'es' });

    await i18n.setLang('en');

    const updated = resourceCallbacks[0]?.();
    if (typeof updated !== 'object' || updated === undefined) {
      throw new Error('Expected a declarative environment request');
    }
    expect(updated.params).toEqual({ lang: 'en' });
  });
});
