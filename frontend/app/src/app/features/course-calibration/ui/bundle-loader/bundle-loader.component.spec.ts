import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { of, Subject, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { ExportService } from '../../../../core/services/export.service';
import { ToastService } from '../../../../core/services/toast.service';
import { CourseCalibrationBundleService } from '../../data-access/calibration-bundle-api';
import { CalibrationGlossaryService, GlossaryTerm } from '../../data-access/calibration-glossary';
import { BundleCreated, BundleValidation } from '../../data-access/calibration-bundle.models';
import { llmProblem } from '../../data-access/calibration-error.testing';
import { CourseChallengesCalibrationService } from '../../data-access/course-challenges-api';
import { fakeCourseChallenges } from '../../data-access/course-challenges-api.testing';
import { BundleLoaderComponent } from './bundle-loader.component';

const CREATED: BundleCreated = {
  draft_id: 'd1',
  rubric_version_id: 'r1',
  golden_set_version_id: 'g1',
  skill_version_ids: [],
  warnings: [],
};
const VALID: BundleValidation = { valid: true, errors: [], warnings: [] };
const FILE_TEXT = JSON.stringify({ schema_version: 2, dimensions: [] });
const flush = (): Promise<void> => new Promise(resolve => setTimeout(resolve));

describe('BundleLoaderComponent', () => {
  let fixture: ComponentFixture<BundleLoaderComponent>;
  let page: BundleLoaderComponent;
  let element: HTMLElement;
  let api: {
    downloadPackage: ReturnType<typeof vi.fn>;
    validate: ReturnType<typeof vi.fn>;
    create: ReturnType<typeof vi.fn>;
  };
  let exporter: { saveBlob: ReturnType<typeof vi.fn> };
  let toast: { success: ReturnType<typeof vi.fn>; warning: ReturnType<typeof vi.fn> };
  let navigate: ReturnType<typeof vi.spyOn>;

  const file = (text = FILE_TEXT): File =>
    new File([text], 'bundle.json', { type: 'application/json' });
  const load = async (text = FILE_TEXT): Promise<void> => {
    page.pick([file(text)]);
    await flush();
    fixture.detectChanges();
  };
  const click = (label: string): void => {
    const button = [...element.querySelectorAll<HTMLElement>('generic-button')].find(item =>
      item.textContent?.includes(label),
    );
    button?.click();
    fixture.detectChanges();
  };

  beforeEach(() => {
    api = {
      downloadPackage: vi.fn(() => of(new Blob(['zip']))),
      validate: vi.fn(() => of(VALID)),
      create: vi.fn(() => of(CREATED)),
    };
    exporter = { saveBlob: vi.fn() };
    toast = { success: vi.fn(), warning: vi.fn() };
    TestBed.configureTestingModule({
      imports: [BundleLoaderComponent],
      providers: [
        provideFakeI18n({
          'calibrationFlow.bundle.target.currentChallenge': 'Calibrando: desafío «{{ name }}»',
          'calibrationFlow.bundle.target.mismatch.challengeForChallenge':
            'Este archivo es para el desafío «{{ file }}» y estás calibrando «{{ chosen }}»',
          'calibrationFlow.bundle.target.mismatch.courseForChallenge':
            'Este archivo es para el curso completo y estás calibrando el desafío «{{ chosen }}»',
          'calibrationFlow.bundle.target.mismatch.challengeForCourse':
            'Este archivo es para el desafío «{{ file }}» y estás calibrando el curso completo',
          'calibrationFlow.challenges.unnamed': 'Desafío sin nombre',
        }),
        provideRouter([]),
        { provide: CourseCalibrationBundleService, useValue: api },
        {
          provide: CourseChallengesCalibrationService,
          useValue: fakeCourseChallenges([
            { id: 'ch-1', title: 'Búsqueda binaria' },
            { id: 'ch-2', title: 'Recursión' },
            { id: 'ch-3' },
          ]),
        },
        { provide: ExportService, useValue: exporter },
        { provide: ToastService, useValue: toast },
        {
          provide: CalibrationGlossaryService,
          useValue: {
            term: (id: string) => (): GlossaryTerm => ({
              id,
              name: id,
              brief: `brief ${id}`,
              extended: id,
            }),
          },
        },
      ],
    });
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture = TestBed.createComponent(BundleLoaderComponent);
    page = fixture.componentInstance;
    fixture.componentRef.setInput('courseId', 'c1');
    fixture.detectChanges();
    element = fixture.nativeElement as HTMLElement;
  });

  it('explains loading the file and calibrating with the glossary, beside their steps', () => {
    const hints = [...element.querySelectorAll('.step app-glossary-hint')];

    expect(hints.map(hint => hint.closest('.step')?.querySelector('strong')?.textContent)).toEqual([
      'calibrationFlow.bundle.step3.title',
      'calibrationFlow.bundle.step4.title',
    ]);
    expect(hints.map(hint => hint.querySelector('button')?.getAttribute('aria-label'))).toEqual([
      'calibrationFlow.glossary.helpLabel',
      'calibrationFlow.glossary.helpLabel',
    ]);
  });

  it('downloads the package for the agent and says so when it fails', () => {
    page.download();
    expect(api.downloadPackage).toHaveBeenCalledWith('c1', undefined, {
      courseName: '',
      challengeTitle: undefined,
    });
    expect(exporter.saveBlob).toHaveBeenCalledWith(expect.any(Blob), 'calibration-package.zip');

    api.downloadPackage.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));
    page.download();
    fixture.detectChanges();
    expect(element.textContent).toContain('calibrationFlow.bundle.downloadError');
  });

  it('groups the errors by place with how to fix them, and copies them for the agent', async () => {
    api.validate.mockReturnValue(
      of({
        valid: false,
        errors: [
          { path: '/dimensions/0/levels/medium', message: 'falta el nivel' },
          { path: '/golden_cases/2/reference_scores', message: 'Falta el objeto' },
          { path: '/golden_cases/2/transcript', message: 'conversación corta' },
        ],
        warnings: [],
      }),
    );
    const writeText = vi.fn(() => Promise.resolve());
    Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true });

    await load(
      JSON.stringify({ dimensions: [{ key: 'autonomia', name: 'Autonomía' }], golden_cases: [] }),
    );

    expect(page.errorGroups().map(group => group.id)).toEqual(['criterion-0', 'case-3']);
    expect(page.errorGroups()[1].items).toHaveLength(2);
    expect(element.textContent).toContain('calibrationFlow.bundle.errorsTitle');
    expect(element.textContent).toContain('calibrationFlow.bundle.howToFix');
    // The technical lines stay folded, for the agent.
    expect(element.querySelector('.path')?.textContent).toContain('/dimensions/0/levels/medium');
    expect(element.textContent).not.toMatch(/bundle\.create(?!Blocked)/);

    click('calibrationFlow.bundle.copyErrors');
    await flush();
    const copied = writeText.mock.calls[0] as unknown as [string];
    expect(copied[0]).toContain('calibrationFlow.bundle.clipboardHeader');
    expect(copied[0]).toContain('/golden_cases/2/reference_scores');
    expect(copied[0]).toContain('Falta el objeto');
    expect(copied[0]).toContain('calibrationFlow.bundle.clipboardFooter');
    expect(toast.success).toHaveBeenCalled();
  });

  it('says it when the browser cannot copy', async () => {
    api.validate.mockReturnValue(
      of({ valid: false, errors: [{ path: '/x', message: 'y' }], warnings: [] }),
    );
    const writeText = vi.fn(() => Promise.reject(new Error('denied')));
    Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true });
    await load();
    click('calibrationFlow.bundle.copyErrors');
    await flush();
    expect(toast.warning).toHaveBeenCalled();
  });

  it('rejects the zip of the package without reading it', async () => {
    page.pick([new File(['zip'], 'calibration-package.zip', { type: 'application/zip' })]);
    await flush();
    fixture.detectChanges();
    expect(api.validate).not.toHaveBeenCalled();
    expect(page.problem()).toBe('zip');
    expect(element.textContent).toContain('calibrationFlow.bundle.zipTitle');
    expect(element.textContent).toContain('calibrationFlow.bundle.chooseAnother');
  });

  it('opens the picker again from the message that asks for another file', async () => {
    page.pick([new File(['zip'], 'paquete.zip')]);
    await flush();
    fixture.detectChanges();
    const open = vi.spyOn(HTMLInputElement.prototype, 'click').mockImplementation(() => undefined);
    click('calibrationFlow.bundle.chooseAnother');
    expect(open).toHaveBeenCalled();
    open.mockRestore();
  });

  it('follows the four steps as the teacher advances', async () => {
    expect(page.step()).toBe(1);
    page.download();
    expect(page.step()).toBe(2);
    expect(page.downloaded()).toBe(true);
    await load();
    expect(page.step()).toBe(4);
    fixture.detectChanges();
    expect(element.querySelector('.step-current')?.getAttribute('aria-current')).toBe('step');
    expect(element.querySelectorAll('.step-done')).toHaveLength(3);
  });

  it('stays on the third step while the file has errors', async () => {
    api.validate.mockReturnValue(
      of({ valid: false, errors: [{ path: '/x', message: 'y' }], warnings: [] }),
    );
    await load();
    expect(page.step()).toBe(3);
    expect(element.textContent).toContain('calibrationFlow.bundle.createBlocked');
  });

  it('summarizes what a valid file creates', async () => {
    await load(
      JSON.stringify({
        dimensions: [{ name: 'Autonomía' }, { name: 'Razonamiento' }],
        golden_cases: [{}, {}, {}],
        skills: [{}],
      }),
    );
    expect(page.summary()).toEqual({
      criteria: ['Autonomía', 'Razonamiento'],
      cases: 3,
      skills: 1,
    });
    expect(page.criteriaNames()).toBe('Autonomía, Razonamiento');
    expect(element.textContent).toContain('calibrationFlow.bundle.summaryTitle');
    expect(element.textContent).toContain('Autonomía, Razonamiento');
    expect(element.textContent).toContain('calibrationFlow.bundle.summarySkills');
  });

  it('removes the file and goes back to the empty zone', async () => {
    await load();
    expect(page.hasFile()).toBe(true);
    page.clear();
    fixture.detectChanges();
    expect(page.hasFile()).toBe(false);
    expect(element.querySelector('#bundle-file-title')).toBeNull();
  });

  it('reads a file dropped on the zone, and ignores it for someone who cannot write', async () => {
    const zone = element.querySelector<HTMLElement>('.zone')!;
    const over = new Event('dragover', { cancelable: true });
    zone.dispatchEvent(over);
    fixture.detectChanges();
    expect(over.defaultPrevented).toBe(true);
    expect(page.dragging()).toBe(true);

    const drop = new Event('drop', { cancelable: true }) as Event & { dataTransfer: unknown };
    drop.dataTransfer = { files: [file()] };
    zone.dispatchEvent(drop);
    await flush();
    expect(page.dragging()).toBe(false);
    expect(api.validate).toHaveBeenCalledTimes(1);

    fixture.componentRef.setInput('canWrite', false);
    fixture.detectChanges();
    page.clear();
    zone.dispatchEvent(
      Object.assign(new Event('drop', { cancelable: true }), { dataTransfer: { files: [file()] } }),
    );
    await flush();
    expect(api.validate).toHaveBeenCalledTimes(1);
  });

  it('offers to create the draft when the file is valid, showing the warnings without blocking', async () => {
    api.validate.mockReturnValue(
      of({ valid: true, errors: [], warnings: [{ path: '/golden_cases/0', message: 'sin nota' }] }),
    );
    await load();
    expect(element.textContent).toContain('sin nota');
    expect(page.warningGroups()[0].id).toBe('case-1');
    expect(element.textContent).toContain('calibrationFlow.bundle.explain.caseGeneric');
    expect(element.textContent).toContain('calibrationFlow.bundle.validTitle');
    expect(page.valid()).toBe(true);
  });

  it('says a level gap of a criterion in the teacher words, with how to fix it', async () => {
    api.validate.mockReturnValue(
      of({
        valid: true,
        errors: [],
        warnings: [
          {
            path: '/golden_cases',
            code: 'LEVELS_INCOMPLETE',
            message: 'falta un nivel',
            params: { criterion: 'claridad', missing: { LOW: 2 } },
          },
        ],
      }),
    );
    await load();
    expect(element.textContent).toContain('calibrationCopilot.coverage.LOW');
    expect(element.textContent).toContain('calibrationCopilot.coverage.fix');
  });

  it('tells a file that is not JSON without calling the server', async () => {
    await load('{no es json');
    expect(api.validate).not.toHaveBeenCalled();
    expect(element.textContent).toContain('calibrationFlow.bundle.notJson');
    expect(element.textContent).toContain('calibrationFlow.bundle.chooseAnother');
  });

  it('copies a request to generate the file again when it is not JSON', async () => {
    const writeText = vi.fn(() => Promise.resolve());
    Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true });
    await load('{no es json');
    click('calibrationFlow.bundle.copyRequest');
    await flush();
    expect(writeText).toHaveBeenCalledWith('calibrationFlow.bundle.clipboardRegenerate');
    expect(toast.success).toHaveBeenCalled();
  });

  it('says a failed check in a banner and checks again on request', async () => {
    api.validate.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500 })));
    await load();
    expect(element.textContent).toContain('calibrationFlow.bundle.platform');
    expect(page.valid()).toBe(false);

    click('calibrationFlow.bundle.retry');
    expect(api.validate).toHaveBeenCalledTimes(2);
    expect(page.valid()).toBe(true);
  });

  it('creates the draft with a key and opens its review (201)', async () => {
    await load();
    page.create();
    expect(api.create).toHaveBeenCalledWith(
      'c1',
      JSON.parse(FILE_TEXT),
      expect.any(String),
      'COURSE',
    );
    expect(navigate).toHaveBeenCalledWith([
      '/courses',
      'c1',
      'ai-consumption',
      'calibration',
      'review',
      'd1',
    ]);
  });

  it('does not create twice while the first request is in flight', async () => {
    const pending = new Subject<BundleCreated>();
    api.create.mockReturnValue(pending);
    await load();
    page.create();
    page.create();
    expect(api.create).toHaveBeenCalledTimes(1);
    expect(page.creating()).toBe(true);
    pending.next(CREATED);
    pending.complete();
    expect(page.creating()).toBe(false);
  });

  it('shows the errors of a 422 and does not open the review', async () => {
    api.create.mockReturnValue(
      throwError(() =>
        llmProblem(422, { errors: [{ path: '/skills/0', message: 'skill vacía' }] }),
      ),
    );
    await load();
    page.create();
    fixture.detectChanges();
    expect(navigate).not.toHaveBeenCalled();
    expect(page.valid()).toBe(false);
    expect(element.textContent).toContain('skill vacía');
  });

  it('keeps the same key when a 5xx is retried, and a new one after a new attempt', async () => {
    api.create
      .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 503 })))
      .mockReturnValue(of(CREATED));
    await load();
    page.create();
    fixture.detectChanges();
    expect(element.textContent).toContain('calibrationFlow.bundle.unavailable');
    expect(navigate).not.toHaveBeenCalled();

    page.create();
    const [first, second] = api.create.mock.calls;
    expect(second[2]).toBe(first[2]);

    // A different file is another attempt: it gets its own key.
    await load(JSON.stringify({ schema_version: 2, dimensions: [1] }));
    page.create();
    expect(api.create.mock.calls[2][2]).not.toBe(first[2]);
  });

  it('tells a 409 of a reused key apart from a server failure', async () => {
    api.create.mockReturnValue(
      throwError(() => llmProblem(409, { code: 'LLM_IDEMPOTENCY_KEY_REUSED' })),
    );
    await load();
    page.create();
    fixture.detectChanges();
    expect(element.textContent).toContain('calibrationFlow.bundle.createConflict');
  });

  it('does not create drafts for someone who cannot write', async () => {
    fixture.componentRef.setInput('canWrite', false);
    fixture.detectChanges();
    await load();
    page.create();
    expect(api.create).not.toHaveBeenCalled();
  });

  describe('what the teacher calibrates', () => {
    const optionLabels = (): string[] => page.targetOptions().map(option => option.label);

    it('offers the whole course and each challenge by its name, never by its id', () => {
      expect(optionLabels()).toEqual([
        'calibrationFlow.bundle.target.course',
        'Búsqueda binaria',
        'Recursión',
        'Desafío sin nombre',
      ]);
      expect(
        page
          .targetOptions()
          .map(option => option.label)
          .join(' '),
      ).not.toContain('ch-');
      expect(page.targetSummary()).toBe('calibrationFlow.bundle.target.currentCourse');
      expect(element.querySelector('generic-select')).not.toBeNull();
    });

    it('comes preselected when the teacher arrives from a challenge, and says it all along', () => {
      fixture.componentRef.setInput('challengeId', 'ch-2');
      fixture.detectChanges();

      expect(page.choice()).toBe('ch-2');
      expect(page.targetSummary()).toBe('Calibrando: desafío «Recursión»');
      expect(element.textContent).toContain('Calibrando: desafío «Recursión»');
      expect(element.textContent).not.toContain('ch-2');
    });

    it('offers a challenge of the route even when the list does not have it', () => {
      fixture.componentRef.setInput('challengeId', 'ch-9');
      fixture.detectChanges();

      expect(page.targetOptions().map(option => option.value)).toContain('ch-9');
    });

    it('downloads, checks and loads against the chosen challenge', async () => {
      fixture.componentRef.setInput('courseName', 'Programación I');
      page.pickTarget('ch-1');

      page.download();
      expect(api.downloadPackage).toHaveBeenCalledWith('c1', 'ch-1', {
        courseName: 'Programación I',
        challengeTitle: 'Búsqueda binaria',
      });
      await load();
      expect(api.validate).toHaveBeenCalledWith('c1', JSON.parse(FILE_TEXT), {
        challengeId: 'ch-1',
      });
      page.create();
      expect(api.create).toHaveBeenCalledWith('c1', JSON.parse(FILE_TEXT), expect.any(String), {
        challengeId: 'ch-1',
      });
    });

    it('tells the server the whole course was chosen when a challenge is dropped', async () => {
      page.pickTarget('ch-1');
      page.pickTarget('course');

      await load();
      expect(api.validate).toHaveBeenCalledWith('c1', JSON.parse(FILE_TEXT), 'COURSE');
    });

    it('forgets the file and the package when the choice changes: it was checked for another target', async () => {
      page.download();
      await load();
      expect(page.valid()).toBe(true);

      page.pickTarget('ch-2');

      expect(page.valid()).toBe(false);
      expect(page.hasFile()).toBe(false);
      expect(page.downloaded()).toBe(false);
      expect(page.step()).toBe(1);
    });

    it('does not change the choice while the file is being created', async () => {
      await load();
      page.creating.set(true);

      page.pickTarget('ch-2');

      expect(page.choice()).toBe('course');
      expect(page.valid()).toBe(true);
    });

    it('names both destinations when the file is for another challenge', async () => {
      page.pickTarget('ch-2');
      api.validate.mockReturnValue(
        of({
          valid: false,
          errors: [
            {
              path: '/challenge_id',
              code: 'BUNDLE_TARGET_MISMATCH',
              message: 'otro destino',
              params: {
                file_kind: 'CHALLENGE',
                file_challenge_id: 'ch-1',
                target_kind: 'CHALLENGE',
                target_challenge_id: 'ch-2',
              },
            },
          ],
          warnings: [],
        }),
      );

      await load();

      const [group] = page.errorGroups();
      expect(group.id).toBe('target');
      expect(group.label).toBe('calibrationFlow.bundle.target.group');
      expect(group.items[0].title).toBe(
        'Este archivo es para el desafío «Búsqueda binaria» y estás calibrando «Recursión»',
      );
      expect(group.items[0].fix).toContain('target.mismatch.fix');
      expect(page.valid()).toBe(false);
      expect(element.textContent).not.toContain('ch-1');
    });

    it('says it when the file is for the whole course and a challenge is chosen, and the other way', async () => {
      page.pickTarget('ch-1');
      api.validate.mockReturnValue(
        of({
          valid: false,
          errors: [
            {
              path: '/kind',
              code: 'BUNDLE_TARGET_MISMATCH',
              message: 'otro destino',
              params: { file_kind: 'COURSE', file_challenge_id: null },
            },
          ],
          warnings: [],
        }),
      );
      await load();
      expect(page.errorGroups()[0].items[0].title).toBe(
        'Este archivo es para el curso completo y estás calibrando el desafío «Búsqueda binaria»',
      );

      page.pickTarget('course');
      api.validate.mockReturnValue(
        of({
          valid: false,
          errors: [
            {
              path: '/kind',
              code: 'BUNDLE_TARGET_MISMATCH',
              message: 'otro destino',
              params: { file_kind: 'CHALLENGE', file_challenge_id: 'ch-3' },
            },
          ],
          warnings: [],
        }),
      );
      await load();
      expect(page.errorGroups()[0].items[0].title).toBe(
        'Este archivo es para el desafío «Desafío sin nombre» y estás calibrando el curso completo',
      );
    });

    it('shows the same message when the server finds the mismatch on create (422)', async () => {
      page.pickTarget('ch-2');
      await load();
      api.create.mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 422,
              error: {
                errors: [
                  {
                    path: '/challenge_id',
                    code: 'BUNDLE_TARGET_MISMATCH',
                    message: 'otro destino',
                    params: { file_kind: 'CHALLENGE', file_challenge_id: 'ch-1' },
                  },
                ],
              },
            }),
        ),
      );

      page.create();

      expect(page.valid()).toBe(false);
      expect(page.errorGroups()[0].id).toBe('target');
    });
  });

  describe('when loading or checking fails', () => {
    it('lists the errors of the file with their place when the server gives them (422)', async () => {
      api.create.mockReturnValueOnce(
        throwError(() =>
          llmProblem(422, {
            errors: [
              {
                field: '/golden_cases/2/transcript',
                code: 'REQUIRED',
                params: { message: 'falta' },
              },
            ],
          }),
        ),
      );
      await load();
      page.create();
      fixture.detectChanges();
      expect(page.valid()).toBe(false);
      expect(page.problem()).toBeNull();
      expect(element.textContent).toContain('calibrationFlow.bundle.errorsTitle');
    });

    it('blames the platform, with the request number, on a technical 422', async () => {
      api.create.mockReturnValueOnce(
        throwError(() =>
          llmProblem(422, {
            detail: 'Required header Idempotency-Key is missing',
            errors: [{ field: 'Idempotency-Key', code: 'REQUIRED', params: { message: 'falta' } }],
          }),
        ),
      );
      await load();
      page.create();
      fixture.detectChanges();
      expect(page.problem()).toBe('platform');
      expect(page.valid()).toBe(true);
      expect(element.textContent).toContain('calibrationFlow.bundle.platform');
      expect(element.textContent).toContain('calibrationFlow.bundle.requestNumber');
      expect(element.textContent).not.toContain('Idempotency');
    });

    it('never shows the server detail, even when it reads like plain language', async () => {
      api.create.mockReturnValueOnce(
        throwError(() => llmProblem(500, { detail: 'La base de datos rechazó el paquete' })),
      );
      await load();
      page.create();
      fixture.detectChanges();
      expect(page.problem()).toBe('platform');
      expect(element.textContent).not.toContain('La base de datos');
    });

    it('offers to retry when the service is unavailable (503)', async () => {
      api.create
        .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 503 })))
        .mockReturnValue(of(CREATED));
      await load();
      page.create();
      fixture.detectChanges();
      expect(page.problem()).toBe('unavailable');
      click('calibrationFlow.bundle.retry');
      expect(api.create).toHaveBeenCalledTimes(2);
      expect(navigate).toHaveBeenCalled();
    });

    it('says the service is unavailable when the network is down, on the check too', async () => {
      api.validate
        .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 0 })))
        .mockReturnValue(of(VALID));
      await load();
      expect(page.problem()).toBe('unavailable');
      expect(element.textContent).toContain('calibrationFlow.bundle.unavailable');
      click('calibrationFlow.bundle.retry');
      expect(page.problem()).toBeNull();
      expect(page.valid()).toBe(true);
    });

    it('checks the file by itself as soon as it is picked or pasted', async () => {
      await load();
      expect(api.validate).toHaveBeenCalledTimes(1);
      expect(page.valid()).toBe(true);

      page.clear();
      const data = { files: [], getData: () => FILE_TEXT };
      const event = new Event('paste', { cancelable: true }) as ClipboardEvent;
      Object.defineProperty(event, 'clipboardData', { value: data });
      page.paste(event);
      await flush();
      expect(api.validate).toHaveBeenCalledTimes(2);
      expect(page.valid()).toBe(true);
    });
  });
});
