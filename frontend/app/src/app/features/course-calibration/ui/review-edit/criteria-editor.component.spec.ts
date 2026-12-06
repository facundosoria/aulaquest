import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, Subject, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CourseCalibrationBundleService } from '../../data-access/calibration-bundle-api';
import { ReviewSaved } from '../../data-access/calibration-bundle.models';
import { CriterionDraft } from '../../data-access/review-edit';
import { ReviewCriteriaEditorComponent } from './criteria-editor.component';

function criterion(key: string, name: string, weight: number): CriterionDraft {
  return {
    key,
    name,
    description: 'Qué se evalúa',
    weight,
    levels: {
      low: { behavior: 'Pide todo', example: 'Dame el código', score: 25 },
      medium: { behavior: 'Intenta', example: 'Probé esto', score: 60 },
      high: { behavior: 'Resuelve', example: 'Lo resolví', score: 90 },
    },
  };
}

const CRITERIA = [criterion('autonomia', 'Autonomía', 60), criterion('claridad', 'Claridad', 40)];

describe('ReviewCriteriaEditorComponent', () => {
  let fixture: ComponentFixture<ReviewCriteriaEditorComponent>;
  let api: { saveRubric: ReturnType<typeof vi.fn> };
  let saved: number[];
  let pending: boolean[];
  let conflicts: string[];

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => host().textContent ?? '';
  const button = (label: string, root: ParentNode = host()): HTMLButtonElement | undefined =>
    [...root.querySelectorAll<HTMLButtonElement>('button')].find(item =>
      item.textContent?.includes(label),
    );
  const type = (field: HTMLInputElement | HTMLTextAreaElement, value: string): void => {
    field.value = value;
    field.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
  };
  const nameInput = (index: number): HTMLInputElement =>
    host().querySelectorAll<HTMLInputElement>('generic-input.name input')[index];
  const weightInput = (index: number): HTMLInputElement =>
    host().querySelectorAll<HTMLInputElement>('generic-input.weight input')[index];

  function mount(canWrite = true, revision: number | null = 4): void {
    fixture = TestBed.createComponent(ReviewCriteriaEditorComponent);
    fixture.componentRef.setInput('courseId', 'c1');
    fixture.componentRef.setInput('draftId', 'd1');
    fixture.componentRef.setInput('revision', revision);
    fixture.componentRef.setInput('criteria', CRITERIA);
    fixture.componentRef.setInput('canWrite', canWrite);
    fixture.componentInstance.saved.subscribe(value => saved.push(value));
    fixture.componentInstance.pendingChange.subscribe(value => pending.push(value));
    fixture.componentInstance.conflict.subscribe(value => conflicts.push(value));
    fixture.detectChanges();
  }

  beforeEach(() => {
    saved = [];
    pending = [];
    conflicts = [];
    api = {
      saveRubric: vi.fn(() => of({ revision: 5, warnings: [] } as ReviewSaved)),
    };
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n(), { provide: CourseCalibrationBundleService, useValue: api }],
    });
  });

  afterEach(() => TestBed.resetTestingModule());

  it('shows each criterion with its weight, the sum of the weights and the three levels', () => {
    mount();
    expect(nameInput(0).value).toBe('Autonomía');
    expect(weightInput(1).value).toBe('40');
    expect(text()).toContain('Los pesos suman 100.');
    expect(text()).toContain('Nivel bajo');
    expect(text()).toContain('Sin cambios');
    expect(button('Guardar')!.disabled).toBe(true);
  });

  it('marks the criteria as unsaved on the first change, with the way to save and discard', () => {
    mount();
    type(nameInput(0), 'Autonomía al resolver');
    expect(text()).toContain('Cambios sin guardar');
    expect(pending.at(-1)).toBe(true);
    expect(button('Guardar')!.disabled).toBe(false);
    expect(button('Descartar')!.disabled).toBe(false);
  });

  it('keeps saving active and prevents a second save while editing an in-flight request', () => {
    const request = new Subject<ReviewSaved>();
    api.saveRubric.mockReturnValue(request);
    mount();
    const saving: boolean[] = [];
    fixture.componentInstance.savingChange.subscribe(value => saving.push(value));
    type(nameInput(0), 'First edit');
    button('Guardar')!.click();
    fixture.detectChanges();
    type(nameInput(0), 'Second edit');
    expect(button('Guardar')!.disabled).toBe(true);
    expect(saving.at(-1)).toBe(true);
    expect(api.saveRubric).toHaveBeenCalledTimes(1);
    request.next({ revision: 5, warnings: [] });
    request.complete();
    fixture.detectChanges();
    expect(saving.at(-1)).toBe(false);
    expect(button('Guardar')!.disabled).toBe(false);
  });

  it('saves the whole section with the revision it knows and reports the new one', () => {
    mount();
    type(nameInput(0), ' Autonomía al resolver ');
    button('Guardar')!.click();
    fixture.detectChanges();

    expect(api.saveRubric).toHaveBeenCalledTimes(1);
    const [courseId, draftId, revision, body] = api.saveRubric.mock.calls[0] as [
      string,
      string,
      number,
      { key: string; name: string }[],
    ];
    expect([courseId, draftId, revision]).toEqual(['c1', 'd1', 4]);
    expect(body[0]).toMatchObject({ key: 'autonomia', name: 'Autonomía al resolver' });
    expect(saved).toEqual([5]);
    expect(text()).toContain('Guardado');
    expect(pending.at(-1)).toBe(false);
  });

  it('shows "Guardando…" while it saves and does not save twice', () => {
    const pendingSave = new Subject<ReviewSaved>();
    api.saveRubric.mockReturnValue(pendingSave);
    mount();
    type(nameInput(0), 'Otro');
    button('Guardar')!.click();
    fixture.detectChanges();

    expect(text()).toContain('Guardando…');
    expect(button('Guardando')!.disabled).toBe(true);
    pendingSave.next({ revision: 5, warnings: [] });
    pendingSave.complete();
    fixture.detectChanges();
    expect(api.saveRubric).toHaveBeenCalledTimes(1);
  });

  it('shows what each criterion counts in percent of the total', () => {
    mount();
    const shares = [...host().querySelectorAll('[data-testid="criterion-share"]')].map(node =>
      node.textContent?.trim(),
    );
    expect(shares).toEqual(['60 % del total', '40 % del total']);
  });

  it('saves weights that do not add up to 100: says they will be adjusted, and reports the server adjustment', () => {
    api.saveRubric.mockReturnValue(
      of({
        revision: 5,
        warnings: [
          {
            path: '/dimensions',
            code: 'WEIGHTS_NORMALIZED',
            message: 'Los pesos se ajustaron para sumar 100',
          },
        ],
      }),
    );
    mount();
    type(weightInput(0), '50');
    expect(text()).toContain('Los pesos suman 90. Al guardar se ajustan para sumar 100.');
    expect(button('Guardar')!.disabled).toBe(false);

    button('Guardar')!.click();
    fixture.detectChanges();

    expect(api.saveRubric.mock.calls[0][3]).toMatchObject([
      { key: 'autonomia', weight: 50 },
      { weight: 40 },
    ]);
    expect(saved).toEqual([5]);
    expect(text()).toContain('Los pesos se ajustaron para sumar 100.');
  });

  it('does not show the adjustment note when the save did not adjust anything', () => {
    mount();
    type(nameInput(0), 'Otro nombre');
    button('Guardar')!.click();
    fixture.detectChanges();
    expect(text()).not.toContain('Los pesos se ajustaron para sumar 100.');
  });

  it('keeps the text within its limit: the count shows and a longer one is marked', () => {
    mount();
    const description = host().querySelector<HTMLTextAreaElement>('textarea')!;
    type(description, 'x'.repeat(1001));
    expect(text()).toContain('Es muy largo: el máximo es 1000 caracteres.');
    expect(button('Guardar')!.disabled).toBe(true);
  });

  it('undoes the last change', () => {
    mount();
    type(nameInput(0), 'Cambio');
    button('Deshacer')!.click();
    fixture.detectChanges();
    expect(nameInput(0).value).toBe('Autonomía');
    expect(text()).toContain('Sin cambios');
  });

  it('discards the edits with Escape', () => {
    mount();
    type(nameInput(0), 'Cambio');
    nameInput(0).dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    expect(nameInput(0).value).toBe('Autonomía');
    expect(pending.at(-1)).toBe(false);
  });

  it('saves with Ctrl+S', () => {
    mount();
    type(nameInput(0), 'Cambio');
    const event = new KeyboardEvent('keydown', {
      key: 's',
      ctrlKey: true,
      bubbles: true,
      cancelable: true,
    });
    nameInput(0).dispatchEvent(event);
    expect(event.defaultPrevented).toBe(true);
    expect(api.saveRubric).toHaveBeenCalledTimes(1);
  });

  it('puts the fields the server pointed at (422) in the form and keeps what was typed', () => {
    api.saveRubric.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 422,
            error: { errors: [{ field: '/dimensions/0/description', code: 'TOO_LONG' }] },
          }),
      ),
    );
    mount();
    type(nameInput(0), 'Cambio');
    button('Guardar')!.click();
    fixture.detectChanges();

    expect(text()).toContain('No se pudo guardar');
    expect(text()).toContain('Es más largo de lo permitido.');
    expect(nameInput(0).value).toBe('Cambio');
    expect(button('Guardar')!.disabled).toBe(false);
  });

  it('tells the page when the draft changed elsewhere or was calibrated', () => {
    api.saveRubric.mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 409, error: { code: 'X' } })),
    );
    mount();
    type(nameInput(0), 'Cambio');
    button('Guardar')!.click();
    fixture.detectChanges();
    expect(conflicts).toEqual(['stale']);
    expect(text()).toContain('Este borrador cambió en otra pestaña');
  });

  it('opens the levels of a criterion in a wide drawer and edits them as multi-line text', () => {
    mount();
    button('Editar los niveles')!.click();
    fixture.detectChanges();

    const drawer =
      document.body.querySelector('generic-drawer') ?? host().querySelector('generic-drawer')!;
    const areas = drawer.querySelectorAll<HTMLTextAreaElement>('textarea');
    expect(areas).toHaveLength(6);
    expect(areas[0].value).toBe('Pide todo');
    type(areas[0], 'Pide todo\ny no intenta nada');
    expect(text()).toContain('Cambios sin guardar');
  });

  it('shows the order problem of the levels and does not save', () => {
    mount();
    button('Editar los niveles')!.click();
    fixture.detectChanges();
    const drawer = host().querySelector('generic-drawer')!;
    const scores = drawer.querySelectorAll<HTMLInputElement>('generic-input.score input');
    type(scores[0], '95');
    expect(text()).toContain('La nota del nivel bajo tiene que ser menor');
    expect(button('Guardar', drawer)!.disabled).toBe(true);
  });

  it('is read-only without permission: no save bar and the fields are disabled', () => {
    mount(false);
    expect(button('Guardar')).toBeUndefined();
    expect(nameInput(0).disabled).toBe(true);
  });

  it('waits for the revision and while another section is saving', () => {
    mount(true, null);
    type(nameInput(0), 'Cambio');
    expect(button('Guardar')!.disabled).toBe(true);

    fixture.componentRef.setInput('revision', 4);
    fixture.componentRef.setInput('otherBusy', true);
    fixture.detectChanges();
    expect(button('Guardar')!.disabled).toBe(true);
    expect(text()).toContain('hay otro guardado en curso');
  });

  it('keeps the edits when the server version arrives again', () => {
    mount();
    type(nameInput(0), 'Mi cambio');
    fixture.componentRef.setInput('criteria', [...CRITERIA]);
    fixture.detectChanges();
    expect(nameInput(0).value).toBe('Mi cambio');
  });
});
