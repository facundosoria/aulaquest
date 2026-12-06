import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, Subject, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ReviewCase } from '../../data-access/bundle-review';
import { CourseCalibrationBundleService } from '../../data-access/calibration-bundle-api';
import { ReviewSaved } from '../../data-access/calibration-bundle.models';
import { ReviewDimension } from '../review-case-card/review-case-card.component';
import { ReviewCaseEditorComponent } from './case-editor.component';

const DIMENSIONS: ReviewDimension[] = [
  {
    key: 'autonomia',
    name: 'Autonomía',
    levels: [
      { level: 'low', score: 25 },
      { level: 'medium', score: 60 },
      { level: 'high', score: 90 },
    ],
  },
  { key: 'claridad', name: 'Claridad', levels: [] },
];

const CASE = {
  id: 'case-1',
  order: 0,
  transcript: [
    { role: 'STUDENT', content: 'No entiendo', position: 0 },
    { role: 'TUTOR', content: 'Pensemos juntos', position: 1 },
  ],
  reference_scores: { autonomia: 20, claridad: 55 },
  score_justifications: { autonomia: 'No intentó' },
  rehearsal_scores: { autonomia: 45 },
} as unknown as ReviewCase;

describe('ReviewCaseEditorComponent', () => {
  let fixture: ComponentFixture<ReviewCaseEditorComponent>;
  let api: { saveCase: ReturnType<typeof vi.fn> };
  let saved: number[];
  let pending: boolean[];
  let conflicts: string[];

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => host().textContent ?? '';
  const button = (label: string, root: ParentNode = host()): HTMLButtonElement | undefined =>
    [...root.querySelectorAll<HTMLButtonElement>('button')].find(item =>
      item.textContent?.includes(label),
    );
  const labelled = (label: string): HTMLButtonElement | undefined =>
    drawer().querySelector<HTMLButtonElement>(`generic-button[aria-label="${label}"] button`) ??
    undefined;
  const type = (field: HTMLInputElement | HTMLTextAreaElement, value: string): void => {
    field.value = value;
    field.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
  };
  const scoreInput = (index: number): HTMLInputElement =>
    host().querySelectorAll<HTMLInputElement>('generic-input.score input')[index];
  const drawer = (): HTMLElement => host().querySelector('generic-drawer')!;
  const turnAreas = (): HTMLTextAreaElement[] => [
    ...drawer().querySelectorAll<HTMLTextAreaElement>('.turn textarea'),
  ];

  function mount(canWrite = true): void {
    fixture = TestBed.createComponent(ReviewCaseEditorComponent);
    fixture.componentRef.setInput('courseId', 'c1');
    fixture.componentRef.setInput('draftId', 'd1');
    fixture.componentRef.setInput('revision', 7);
    fixture.componentRef.setInput('item', CASE);
    fixture.componentRef.setInput('number', 2);
    fixture.componentRef.setInput('dimensions', DIMENSIONS);
    fixture.componentRef.setInput('canWrite', canWrite);
    fixture.componentInstance.saved.subscribe(value => saved.push(value));
    fixture.componentInstance.pendingChange.subscribe(value => pending.push(value));
    fixture.componentInstance.conflict.subscribe(value => conflicts.push(value));
    fixture.detectChanges();
    button('Corregir el caso 2')!.click();
    fixture.detectChanges();
  }

  beforeEach(() => {
    saved = [];
    pending = [];
    conflicts = [];
    api = { saveCase: vi.fn(() => of({ revision: 8, warnings: [] } as ReviewSaved)) };
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n(), { provide: CourseCalibrationBundleService, useValue: api }],
    });
  });

  afterEach(() => TestBed.resetTestingModule());

  it('starts closed, opens on demand and shows the score of each criterion', () => {
    mount();
    expect(scoreInput(0).value).toBe('20');
    expect(scoreInput(1).value).toBe('55');
    expect(text()).toContain('Sin cambios');
    expect(text()).toContain('Conversación: 2 turnos');
  });

  it('keeps saving active and prevents another save while the case is edited', () => {
    const request = new Subject<ReviewSaved>();
    api.saveCase.mockReturnValue(request);
    mount();
    const saving: boolean[] = [];
    fixture.componentInstance.savingChange.subscribe(value => saving.push(value));
    type(scoreInput(0), '30');
    button('Guardar')!.click();
    fixture.detectChanges();
    type(scoreInput(0), '40');
    expect(button('Guardar')!.disabled).toBe(true);
    expect(saving.at(-1)).toBe(true);
    expect(api.saveCase).toHaveBeenCalledTimes(1);
    request.next({ revision: 8, warnings: [] });
    request.complete();
    fixture.detectChanges();
    expect(saving.at(-1)).toBe(false);
    expect(button('Guardar')!.disabled).toBe(false);
  });

  it('declares the 0 to 100 range of each score so the whole number fits and the steppers stop at the ends', () => {
    mount();
    for (const index of [0, 1]) {
      const input = scoreInput(index);
      expect(input.type).toBe('number');
      expect(input.min).toBe('0');
      expect(input.max).toBe('100');
      expect(input.step).toBe('1');
      expect(input.closest('generic-input')?.classList.contains('score')).toBe(true);
    }
  });

  it('recalculates the level and the gap with the model as the score is typed', () => {
    mount();
    expect(text()).toContain('La IA puso 45 · diferencia de 25 puntos');
    type(scoreInput(0), '80');
    expect(text()).toContain('Nivel alto');
    expect(text()).toContain('Antes 20 (+60 puntos)');
    expect(text()).toContain('La IA puso 45 · diferencia de 35 puntos');
    expect(text()).toContain('Cambios sin guardar');
  });

  it('marks a score out of 0 to 100 and does not save it', () => {
    mount();
    type(scoreInput(0), '120');
    expect(text()).toContain('Poné un número entero de 0 a 100.');
    expect(button('Guardar')!.disabled).toBe(true);
    expect(text()).toContain('revisá los campos marcados');
  });

  it('saves the score and the justification of the case with the revision it knows', () => {
    mount();
    type(scoreInput(1), '70');
    const reasons = host().querySelectorAll<HTMLTextAreaElement>('li generic-textarea textarea');
    type(reasons[1], 'Se explicó mejor.\nCon ejemplos.');
    button('Guardar')!.click();
    fixture.detectChanges();

    const [courseId, draftId, caseId, revision, body] = api.saveCase.mock.calls[0] as [
      string,
      string,
      string,
      number,
      {
        reference_scores: Record<string, number>;
        score_justifications: Record<string, string>;
        transcript: unknown[];
      },
    ];
    expect([courseId, draftId, caseId, revision]).toEqual(['c1', 'd1', 'case-1', 7]);
    expect(body.reference_scores).toEqual({ autonomia: 20, claridad: 70 });
    expect(body.score_justifications['claridad']).toBe('Se explicó mejor.\nCon ejemplos.');
    expect(body.transcript).toHaveLength(2);
    expect(saved).toEqual([8]);
    expect(text()).toContain('Guardado');
  });

  it('edits the conversation turn by turn: text, role, add, move and remove', () => {
    mount();
    button('Editar la conversación')!.click();
    fixture.detectChanges();
    expect(turnAreas().map(area => area.value)).toEqual(['No entiendo', 'Pensemos juntos']);

    type(turnAreas()[0], 'No entiendo\nnada de bucles');
    button('Agregar un turno', drawer())!.click();
    fixture.detectChanges();
    expect(turnAreas()).toHaveLength(3);
    expect(text()).toContain('Conversación: 3 turnos');

    type(turnAreas()[2], 'Gracias');
    labelled('Subir el turno 3')!.click();
    fixture.detectChanges();
    expect(turnAreas().map(area => area.value)).toEqual([
      'No entiendo\nnada de bucles',
      'Gracias',
      'Pensemos juntos',
    ]);

    expect(drawer().querySelectorAll('.turn generic-radio-group')).toHaveLength(3);
    const roles = drawer().querySelectorAll<HTMLInputElement>('.turn input[type="radio"]');
    roles[3].click();
    fixture.detectChanges();
    expect(roles[3].checked).toBe(true);
    expect(roles[2].checked).toBe(false);

    labelled('Quitar el turno 2')!.click();
    fixture.detectChanges();
    expect(turnAreas()).toHaveLength(2);
  });

  it('does not let the conversation go under 2 turns or over 12', () => {
    mount();
    button('Editar la conversación')!.click();
    fixture.detectChanges();
    expect(labelled('Quitar el turno 1')!.disabled).toBe(true);
    for (let i = 0; i < 10; i++) {
      button('Agregar un turno', drawer())!.click();
      fixture.detectChanges();
    }
    expect(turnAreas()).toHaveLength(12);
    expect(button('Agregar un turno', drawer())!.disabled).toBe(true);
    expect(drawer().textContent).toContain('Ya está el máximo de 12 turnos.');
  });

  it('marks an empty turn at its field and does not save', () => {
    mount();
    button('Editar la conversación')!.click();
    fixture.detectChanges();
    type(turnAreas()[1], '');
    expect(drawer().textContent).toContain('Completá este campo.');
    expect(button('Guardar', drawer())!.disabled).toBe(true);
  });

  it('keeps what was typed and says it when the save fails', () => {
    api.saveCase.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 422,
            error: { errors: [{ field: '/reference_scores/claridad', code: 'OUT_OF_RANGE' }] },
          }),
      ),
    );
    mount();
    type(scoreInput(1), '70');
    button('Guardar')!.click();
    fixture.detectChanges();
    expect(text()).toContain('No se pudo guardar');
    expect(text()).toContain('El valor está fuera de lo permitido.');
    expect(scoreInput(1).value).toBe('70');
  });

  it('tells the page the draft was calibrated meanwhile', () => {
    api.saveCase.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 409,
            error: { code: 'LLM_CALIBRATION_DRAFT_NOT_EDITABLE' },
          }),
      ),
    );
    mount();
    type(scoreInput(1), '70');
    button('Guardar')!.click();
    fixture.detectChanges();
    expect(conflicts).toEqual(['calibrated']);
    expect(text()).toContain('Este borrador ya se calibró y ya no se puede editar.');
  });

  it('undoes, discards with Escape and saves with Ctrl+S', () => {
    mount();
    type(scoreInput(1), '70');
    button('Deshacer')!.click();
    fixture.detectChanges();
    expect(scoreInput(1).value).toBe('55');

    type(scoreInput(1), '66');
    scoreInput(1).dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    expect(scoreInput(1).value).toBe('55');
    expect(pending.at(-1)).toBe(false);

    type(scoreInput(1), '66');
    scoreInput(1).dispatchEvent(
      new KeyboardEvent('keydown', { key: 's', ctrlKey: true, bubbles: true, cancelable: true }),
    );
    expect(api.saveCase).toHaveBeenCalledTimes(1);
  });

  it('stays open and flagged while there are unsaved changes, even if it was closed', () => {
    mount();
    type(scoreInput(1), '70');
    button('Cerrar la corrección del caso 2')!.click();
    fixture.detectChanges();
    expect(scoreInput(1).value).toBe('70');
    expect(pending.at(-1)).toBe(true);
  });

  it('is read-only without permission', () => {
    mount(false);
    expect(button('Guardar')).toBeUndefined();
    expect(scoreInput(0).disabled).toBe(true);
    expect(button('Ver la conversación')).toBeDefined();
  });
});
