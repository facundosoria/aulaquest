import { signal } from '@angular/core';
import { Observable, of } from 'rxjs';
import { vi } from 'vitest';

import { CalibrationScope, PlatformFlow } from './authoring-scope';

/** @returns a platform flow for the specs of the shared pages, each call a spy */
export function fakePlatformFlow(overrides: Partial<PlatformFlow> = {}): PlatformFlow {
  return {
    downloadPackage: vi.fn(() => of(new Blob(['zip']))),
    validateBundle: vi.fn(() => of({ valid: true, errors: [], warnings: [] })),
    createBundle: vi.fn(() => of({ rubric_template_id: 't1', golden_set_id: 'g1', warnings: [] })),
    rubric: vi.fn(() => ({ value: signal(undefined), error: signal(undefined), reload: vi.fn() })),
    goldenSet: vi.fn(() => ({
      value: signal(undefined),
      error: signal(undefined),
      reload: vi.fn(),
    })),
    run: vi.fn(() => ({ value: signal(undefined), error: signal(undefined), reload: vi.fn() })),
    reviewLink: (rubricId, goldenSetId) => ({
      commands: ['/admin/llm/golden-set', 'review', rubricId],
      queryParams: { goldenSet: goldenSetId },
    }),
    calibrateLink: rubricId => ({
      commands: ['/admin/llm/golden-set', 'launch'],
      queryParams: { rubric: rubricId },
    }),
    publishDrafts: vi.fn((): Observable<void> => of(undefined)),
    runLink: runId => ['/admin/llm/golden-set', 'runs', runId],
    historyLink: signal(['/admin/llm/golden-set', 'history']).asReadonly(),
    ...overrides,
  };
}

/** @returns the part of the platform scope that the shared pages read, around a flow */
export function fakePlatformScope(
  flow: PlatformFlow,
  overrides: Partial<CalibrationScope> = {},
): CalibrationScope {
  const resource = <T>(value: T) => ({
    value: signal(value),
    error: signal<unknown>(undefined),
    isLoading: signal(false),
    reload: vi.fn(),
  });
  return {
    id: signal('platform'),
    platform: true,
    rubrics: resource({ items: [] }),
    cases: resource({ items: [] }),
    runs: {
      groups: signal([]),
      isLoading: signal(false),
      error: signal(undefined),
      reload: vi.fn(),
      numbers: vi.fn(),
    },
    launchLink: signal(['/admin/llm/golden-set', 'launch']),
    canWriteCases: signal(true),
    flow,
    ...overrides,
  } as unknown as CalibrationScope;
}
