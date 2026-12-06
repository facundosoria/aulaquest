import { Component, input, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, provideRouter } from '@angular/router';

import { of, throwError } from 'rxjs';
import { expect, vi } from 'vitest';

import { GenericInput } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../core/services/toast.service';
import { FunctionModelsService } from '../../../admin/slices/10-llm-models/data-access/function-models.service';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CourseAiUnsavedChangesRegistry } from '../../data-access/course-ai-unsaved-changes.guard';
import { NotebookCourseSettingsService } from '../../data-access/notebook-course-settings.service';
import { CourseAiHeaderComponent } from '../../ui/course-ai-header/course-ai-header.component';
import { CourseAiSectionNavComponent } from '../../ui/course-ai-section-nav/course-ai-section-nav.component';
import { CohortAiNotebookPageComponent } from './cohort-ai-notebook-page.component';
import {
  ownKeyFixture,
  pdfSettingsFixture,
  settingsFixture,
  withOwnCap,
} from './notebook-course-settings.testing';

@Component({ selector: 'app-course-ai-header', template: '<div class="header-stub"></div>' })
class HeaderStub {
  readonly headingId = input('course-ai-title');
  readonly withSwitches = input(true);
}

@Component({ selector: 'app-course-ai-section-nav', template: '<nav class="nav-stub"></nav>' })
class NavStub {
  readonly cohortId = input.required<string>();
  readonly active = input.required<string>();
}

/** The protected members the spec drives. */
interface PageApi {
  update(key: string, value: string): void;
  save(): void;
  discard(): void;
  pickKey(value: string): void;
  pickPeriod(value: string): void;
  useInstitutionKey(): void;
  resetToInstitution(): void;
  load(id: string): void;
  decideLeave(allow: boolean): void;
  nextReset(): string;
  dayOptions(): { value: string; label: string }[];
  draft(): Record<string, string> | null;
  error(): string | null;
  saving(): boolean;
  dirty(): boolean;
  status(): string;
  confirmLeave(): boolean;
  confirmInstitutionKey(): boolean;
  updatePdf(key: string, value: string | boolean): void;
  savePdf(): void;
  pdfDirty(): boolean;
  pdfInvalid(): readonly string[];
}

describe('CohortAiNotebookPageComponent', () => {
  let fixture: ComponentFixture<CohortAiNotebookPageComponent>;
  let page: PageApi;
  let api: {
    get: ReturnType<typeof vi.fn>;
    save: ReturnType<typeof vi.fn>;
    reset: ReturnType<typeof vi.fn>;
    getPdf: ReturnType<typeof vi.fn>;
    savePdf: ReturnType<typeof vi.fn>;
  };
  let models: { deactivatePersonalKey: ReturnType<typeof vi.fn> };
  let toast: { success: ReturnType<typeof vi.fn> };
  let registry: CourseAiUnsavedChangesRegistry;

  async function render(settings = settingsFixture(), pdf = pdfSettingsFixture()): Promise<void> {
    api = {
      get: vi.fn(() => of(settings)),
      save: vi.fn(() => of(settings)),
      reset: vi.fn(() => of(undefined)),
      getPdf: vi.fn(() => of(pdf)),
      savePdf: vi.fn(() => of(pdf)),
    };
    models = { deactivatePersonalKey: vi.fn(() => of(undefined)) };
    toast = { success: vi.fn() };
    TestBed.configureTestingModule({
      imports: [CohortAiNotebookPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: ActivatedRoute, useValue: { snapshot: { data: { section: 'notebook' } } } },
        { provide: CohortContextFacade, useValue: { cohort: signal({ id: 'c-1' }) } },
        { provide: NotebookCourseSettingsService, useValue: api },
        { provide: FunctionModelsService, useValue: models },
        { provide: ToastService, useValue: toast },
      ],
    });
    TestBed.overrideComponent(CohortAiNotebookPageComponent, {
      remove: { imports: [CourseAiHeaderComponent, CourseAiSectionNavComponent] },
      add: { imports: [HeaderStub, NavStub] },
    });
    fixture = TestBed.createComponent(CohortAiNotebookPageComponent);
    page = fixture.componentInstance as unknown as PageApi;
    registry = TestBed.inject(CourseAiUnsavedChangesRegistry);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  it('with the institution key it only shows what the ADMIN sets, without saving', async () => {
    await render();
    expect(api.get).toHaveBeenCalledWith('c-1');
    expect(text()).toContain('Key con la que responde');
    expect(text()).toContain('rige lo que fija el administrador');
    expect(text()).toContain('200');
    expect(text()).not.toContain('Precio por pregunta');
    expect(text()).not.toContain('Cada pregunta');
    expect((fixture.nativeElement as HTMLElement).querySelector('.bar')).toBeNull();
  });

  it('saves only what changed, as nulls for the rest', async () => {
    await render(ownKeyFixture());
    page.update('limit', '150');
    page.save();
    expect(api.save).toHaveBeenCalledWith(
      'c-1',
      expect.objectContaining({ interactionLimit: 150, maxFiles: null }),
    );
    expect(toast.success).toHaveBeenCalled();
  });

  it('edits the daily cap of the own key up to the institution value with the teacher key', async () => {
    await render(withOwnCap(ownKeyFixture()));
    expect(text()).toContain('Tope diario con key propia');
    expect(text()).toContain('Referencia de la institución: 300 · máximo 300');
    page.update('ownCap', '350');
    fixture.detectChanges();
    page.save();
    expect(api.save).not.toHaveBeenCalled();
    expect(text()).toContain('Entre 1 y 300.');

    page.update('ownCap', '200');
    fixture.detectChanges();
    page.save();
    expect(api.save).toHaveBeenCalledWith(
      'c-1',
      expect.objectContaining({ studentKeyDailyLimit: 200 }),
    );
  });

  it('only shows the daily cap of the own key with the institution key', async () => {
    await render(withOwnCap(settingsFixture()));
    expect(text()).toContain('Tope diario con key propia');
    expect(text()).not.toContain('Referencia de la institución: 300');
    const cap = fixture.debugElement
      .queryAll(By.directive(GenericInput))
      .map(item => item.componentInstance as GenericInput)
      .find(item => item.label() === 'Tope diario con key propia');
    expect(cap?.disabled()).toBe(true);
  });

  it('hides the daily cap of the own key with a backend that does not have it', async () => {
    await render(ownKeyFixture());
    expect(text()).not.toContain('Tope diario con key propia');
  });

  it('does not save a file size over the upload limit', async () => {
    await render(ownKeyFixture());
    page.update('mb', '26');
    fixture.detectChanges();
    page.save();
    expect(api.save).not.toHaveBeenCalled();
    expect(text()).toContain('Entre 1 y 25.');
  });

  it('shows the server problem when saving fails', async () => {
    await render(ownKeyFixture());
    api.save.mockReturnValue(
      throwError(() => ({ status: 422, error: { detail: 'Fuera de rango' } })),
    );
    page.update('limit', '150');
    page.save();
    fixture.detectChanges();
    expect(page.error()).toBeTruthy();
    expect(page.saving()).toBe(false);
  });

  it('picking "Mi key" points to Models; going back to the institution turns the key off', async () => {
    await render();
    page.pickKey('TEACHER');
    fixture.detectChanges();
    expect(text()).toContain('Ir a Funciones');

    TestBed.resetTestingModule();
    await render(ownKeyFixture());
    expect(text()).toContain('Referencia de la institución');
    page.pickKey('INSTITUTION');
    expect(page.confirmInstitutionKey()).toBe(true);
    page.useInstitutionKey();
    expect(models.deactivatePersonalKey).toHaveBeenCalledWith('c-1', 'agent');
    expect(api.get).toHaveBeenCalledTimes(2);
  });

  it('a new period takes its own limit and first day', async () => {
    await render(ownKeyFixture());
    page.pickPeriod('MONTHLY');
    expect(page.draft()).toEqual(expect.objectContaining({ limit: '800', day: '1' }));
    expect(page.nextReset()).toBe('Cada día 1 · 00:00 hs');
    expect(page.dayOptions()).toHaveLength(32);
    page.update('day', '30');
    expect(page.nextReset()).toBe('Cada día 30 · 00:00 hs');
    page.update('day', '0');
    expect(page.nextReset()).toBe('Cada fin de mes · 00:00 hs');
  });

  it('says when the questions renew in the same shape for the three periods', async () => {
    await render(ownKeyFixture());
    expect(page.nextReset()).toBe('Cada lunes · 00:00 hs');
    page.pickPeriod('DAILY');
    page.update('hour', '8');
    page.update('minute', '30');
    expect(page.nextReset()).toBe('Todos los días · 08:30 hs');
  });

  it('resets to the institution and discards local changes', async () => {
    await render(ownKeyFixture());
    page.update('limit', '150');
    page.discard();
    expect(page.dirty()).toBe(false);
    page.resetToInstitution();
    expect(api.reset).toHaveBeenCalledWith('c-1');
  });

  it('asks before leaving with unsaved changes', async () => {
    await render(ownKeyFixture());
    expect(registry.canLeave()).toBe(true);
    page.update('limit', '150');
    const leaving = registry.canLeave() as Promise<boolean>;
    expect(page.confirmLeave()).toBe(true);
    page.decideLeave(true);
    await expect(leaving).resolves.toBe(true);
  });

  it('shows the error state when the settings cannot be read', async () => {
    TestBed.resetTestingModule();
    api = { get: vi.fn(), save: vi.fn(), reset: vi.fn(), getPdf: vi.fn(), savePdf: vi.fn() };
    await render();
    api.get.mockReturnValue(throwError(() => ({ status: 500 })));
    page.load('c-1');
    fixture.detectChanges();
    expect(page.status()).toBe('error');
  });

  it('with the institution key the teacher can lower the PDF limits, never raise them', async () => {
    await render();
    expect(text()).toContain('Resúmenes en PDF');
    expect(text()).toContain('podés apagar los PDF o bajar los límites');

    page.updatePdf('pages', '12');
    expect(page.pdfInvalid()).toEqual(['pages']);
    page.updatePdf('pages', '4');
    page.updatePdf('files', '6');
    page.updatePdf('enabled', false);
    expect(page.pdfInvalid()).toEqual([]);
    expect(page.pdfDirty()).toBe(true);

    page.savePdf();
    expect(api.savePdf).toHaveBeenCalledWith('c-1', {
      pdfEnabled: false,
      pdfMaxPages: 4,
      maxFiles: 6,
    });
  });

  it('saving the PDF limits keeps unsaved edits of the main form', async () => {
    await render(
      ownKeyFixture(),
      pdfSettingsFixture({
        answersWith: 'TEACHER',
        restrictOnly: false,
        stored: { pdfEnabled: null, pdfMaxPages: null, maxFiles: 20 },
      }),
    );
    page.update('limit', '150');
    expect(page.dirty()).toBe(true);
    page.updatePdf('pages', '30');

    page.savePdf();
    fixture.detectChanges();

    expect(api.get).toHaveBeenCalledTimes(2);
    expect(page.draft()?.['limit']).toBe('150');
    expect(page.dirty()).toBe(true);
    expect(page.status()).toBe('ready');
  });

  it('saving the PDF limits reads the settings again when the main form is clean', async () => {
    await render(
      ownKeyFixture(),
      pdfSettingsFixture({
        answersWith: 'TEACHER',
        restrictOnly: false,
        stored: { pdfEnabled: null, pdfMaxPages: null, maxFiles: 20 },
      }),
    );
    page.updatePdf('pages', '30');
    page.savePdf();
    fixture.detectChanges();

    expect(api.get).toHaveBeenCalledTimes(2);
    expect(page.dirty()).toBe(false);
  });

  it('with the teacher key the files stay in "Archivos" and the stored value is kept', async () => {
    await render(
      ownKeyFixture(),
      pdfSettingsFixture({
        answersWith: 'TEACHER',
        restrictOnly: false,
        stored: { pdfEnabled: null, pdfMaxPages: null, maxFiles: 20 },
      }),
    );
    page.updatePdf('pages', '30');
    expect(page.pdfInvalid()).toEqual([]);
    page.savePdf();
    expect(api.savePdf).toHaveBeenCalledWith('c-1', {
      pdfEnabled: null,
      pdfMaxPages: 30,
      maxFiles: 20,
    });
  });
});
