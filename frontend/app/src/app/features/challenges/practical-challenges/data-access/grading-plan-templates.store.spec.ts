import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { vi } from 'vitest';

import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../core/services/toast.service';

import { emptyPlanDocument } from './grading-plan.models';
import { GradingPlanTemplatesStore } from './grading-plan-templates.store';

const URL = '/api/practical-challenge/grading-plan-templates';

const wire = (id: string, name: string, language = 'JAVA'): object => ({
  template_id: id,
  name,
  language,
  document: {
    schema_version: 1,
    language,
    passing_threshold: 60,
    items: [],
    instruction_sections: [],
  },
  created_at: '2026-01-01T00:00:00Z',
  updated_at: '2026-01-01T00:00:00Z',
});

/** Against a real `httpResource` and a real HTTP stack: only the wire is faked. */
describe('GradingPlanTemplatesStore with a real list resource', () => {
  let http: HttpTestingController;
  let store: GradingPlanTemplatesStore;
  const toast = { success: vi.fn(), warning: vi.fn(), error: vi.fn() };
  const document = emptyPlanDocument('JAVA');

  /** Lets effects and resource updates run; it never waits on a request that is still open. */
  const settle = async (): Promise<void> => {
    for (let round = 0; round < 3; round++) {
      TestBed.tick();
      await new Promise(resolve => setTimeout(resolve));
    }
  };
  const reads = (): TestRequest[] =>
    http.match(request => request.url === URL && request.method === 'GET');
  const names = (): string[] => store.templates().map(template => template.name);

  beforeEach(async () => {
    Object.values(toast).forEach(spy => spy.mockReset());
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        GradingPlanTemplatesStore,
        { provide: ToastService, useValue: toast },
        provideSpanishI18n(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    store = TestBed.inject(GradingPlanTemplatesStore);
    store.language.set('JAVA');
    await settle();
  });

  afterEach(() => http.verify());

  it('reads every template once, unfiltered, and narrows the combo list to the language', async () => {
    const [read] = reads();
    expect(read.request.params.has('language')).toBe(false);
    read.flush([wire('t-2', 'Zeta'), wire('t-1', 'Alpha'), wire('t-3', 'Py', 'PYTHON')]);
    await settle();

    expect(names()).toEqual(['Alpha', 'Zeta']);
    expect(store.templates()[0].templateId).toBe('t-1');
    expect(store.templates()[0].document.passingThreshold).toBe(60);
    expect(store.allTemplates().length).toBe(3);
    expect(store.languageOfClash('py')).toBe('PYTHON');
    expect(store.languageOfClash('ZETA')).toBeNull();
    expect(store.loadFailed()).toBe(false);
  });

  it('counts the cap over every language and refuses to send past it or a clashing name', async () => {
    const many = Array.from({ length: 50 }, (_, index) =>
      wire('t-' + index, 'Name ' + index, index % 2 === 0 ? 'JAVA' : 'PYTHON'),
    );
    reads()[0].flush(many);
    await settle();
    expect(store.templates().length).toBe(25);
    expect(store.atCapacity()).toBe(true);

    store.save('A brand new one', document, vi.fn());
    store.save('name 1', document, vi.fn());
    expect(store.saving()).toBe(false);
    http.expectNone({ method: 'POST', url: URL });

    // Replacing a template of this language is still allowed at the cap.
    store.save('NAME 0', document, vi.fn());
    http.expectOne({ method: 'PUT', url: URL + '/t-0' }).flush(wire('t-0', 'NAME 0'));
    await settle();
    expect(store.saving()).toBe(false);
  });

  it('reports a failed read from a real 500 and recovers on retry', async () => {
    expect(store.loading()).toBe(true);
    reads()[0].flush(null, { status: 500, statusText: 'Server Error' });
    await settle();

    expect(store.loadFailed()).toBe(true);
    expect(store.loading()).toBe(false);

    store.reload();
    await settle();
    reads()[0].flush([wire('t-1', 'Alpha')]);
    await settle();
    expect(store.loadFailed()).toBe(false);
    expect(names()).toEqual(['Alpha']);
  });

  it('reads the list again after a save when the first read failed, keeping the others', async () => {
    reads()[0].flush(null, { status: 500, statusText: 'Server Error' });
    await settle();
    const saved = vi.fn();

    store.save('Mine', document, saved);
    http.expectOne({ method: 'POST', url: URL }).flush(wire('t-9', 'Mine'), {
      status: 201,
      statusText: 'Created',
    });
    await settle();

    expect(saved).toHaveBeenCalledTimes(1);
    expect(store.saving()).toBe(false);
    // Nothing was written into the failed list: it is read again, so the others come back too.
    reads()[0].flush([wire('t-1', 'Alpha'), wire('t-9', 'Mine')]);
    await settle();
    expect(names()).toEqual(['Alpha', 'Mine']);
    expect(store.loadFailed()).toBe(false);
  });

  it('reads the list again after a save while the first read is still in flight', async () => {
    store.save('Mine', document, vi.fn());
    http.expectOne({ method: 'POST', url: URL }).flush(wire('t-9', 'Mine'), {
      status: 201,
      statusText: 'Created',
    });
    await settle();

    const pending = reads().filter(request => !request.cancelled);
    expect(pending.length).toBe(1);
    pending[0].flush([wire('t-1', 'Alpha'), wire('t-9', 'Mine')]);
    await settle();
    expect(names()).toEqual(['Alpha', 'Mine']);
  });

  it('writes into a loaded list without another read, and a delete does the same', async () => {
    reads()[0].flush([wire('t-1', 'Alpha')]);
    await settle();

    store.save('Beta', document, vi.fn());
    http.expectOne({ method: 'POST', url: URL }).flush(wire('t-2', 'Beta'), {
      status: 201,
      statusText: 'Created',
    });
    await settle();
    expect(names()).toEqual(['Alpha', 'Beta']);

    const settled = vi.fn();
    const alpha = store.find('t-1');
    if (!alpha) throw new Error('no template');
    store.remove(alpha, settled);
    http.expectOne({ method: 'DELETE', url: `${URL}/t-1` }).flush(null, {
      status: 204,
      statusText: 'No Content',
    });
    await settle();

    expect(names()).toEqual(['Beta']);
    expect(settled).toHaveBeenCalledWith(true);
    expect(reads()).toEqual([]);
  });

  it('reads the list again on a 400 and keeps the dialog text for it', async () => {
    reads()[0].flush([wire('t-1', 'Alpha')]);
    await settle();

    store.save('Taken in Python', document, vi.fn());
    http.expectOne({ method: 'POST', url: URL }).flush(null, { status: 400, statusText: 'Bad' });
    await settle();

    expect(store.saveFailure()).toBe('rubricAuthoring.gradingPlan.templates.errors.rejected');
    expect(store.saving()).toBe(false);
    // A stale list is the usual cause, so it is read again; the other template shows up.
    reads()[0].flush([wire('t-1', 'Alpha'), wire('t-5', 'Made in another tab')]);
    await settle();
    expect(names()).toEqual(['Alpha', 'Made in another tab']);
  });

  it('explains a 422 on its own and does not read the list again', async () => {
    reads()[0].flush([]);
    await settle();

    store.save('Mine', document, vi.fn());
    http.expectOne({ method: 'POST', url: URL }).flush(null, { status: 422, statusText: 'x' });
    await settle();

    expect(store.saveFailure()).toBe(
      'rubricAuthoring.gradingPlan.templates.errors.unsupportedLanguage',
    );
    expect(reads()).toEqual([]);
  });
});
