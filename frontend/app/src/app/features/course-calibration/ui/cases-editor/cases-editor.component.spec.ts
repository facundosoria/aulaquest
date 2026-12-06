import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericButton, GenericSelect, GenericTextarea } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { Criterion } from '../../data-access/authoring-criteria';
import { CaseDraft } from '../../data-access/bundle-draft';
import { ScoreBarComponent } from '../score-bar/score-bar.component';
import { CasesEditorComponent } from './cases-editor.component';

const criteria: Criterion[] = [
  { name: 'Claridad', weight: 60, description: 'Explica con sus palabras.' },
  { name: 'Corrección', weight: 40, description: 'Funciona en los bordes.' },
];

const cases: CaseDraft[] = [
  {
    hint: 'LOW',
    messages: [
      { role: 'STUDENT', text: 'No me anda.' },
      { role: 'TUTOR', text: '¿Qué probaste?' },
    ],
    scores: [20, null],
    justifications: ['Bajo', ''],
  },
  {
    hint: 'HIGH',
    messages: [{ role: 'TUTOR', text: '' }],
    scores: [90, 85],
    justifications: ['', ''],
  },
];

describe('CasesEditorComponent', () => {
  let fixture: ComponentFixture<CasesEditorComponent>;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const changes = vi.fn<(event: { index: number; value: CaseDraft }) => void>();

  beforeEach(() => {
    changes.mockReset();
    TestBed.configureTestingModule({
      imports: [CasesEditorComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(CasesEditorComponent);
    fixture.componentRef.setInput('criteria', criteria);
    fixture.componentRef.setInput('cases', cases);
    fixture.componentInstance.caseChange.subscribe(changes);
    fixture.detectChanges();
  });

  it('shows every score in the grid, with the missing ones in words', () => {
    const cells = [...host().querySelectorAll<HTMLElement>('.cell')];
    expect(cells.map(cell => cell.textContent?.trim())).toEqual(['20', 'falta', '90', '85']);
    expect(cells[1].getAttribute('data-zone')).toBe('missing');
    expect(cells[1].getAttribute('aria-label')).toBe('Caso 1, Corrección: falta el puntaje');
    expect(cells[2].getAttribute('data-zone')).toBe('high');
  });

  it('lets the teacher choose the level of the case, and never leave it empty', () => {
    const select = fixture.debugElement.query(By.directive(GenericSelect))
      .componentInstance as GenericSelect;
    expect(select.value()).toBe('LOW');
    expect(select.options().map(option => option.label)).toEqual([
      'Nivel bajo',
      'Nivel medio',
      'Nivel alto',
    ]);
    select.value.set('HIGH');
    expect(changes).toHaveBeenCalledWith({ index: 0, value: { ...cases[0], hint: 'HIGH' } });
    // There is no empty option to go back to: a case keeps a level once it has one.
    expect(select.options().some(option => option.value === '')).toBe(false);
  });

  it('shows a case without level as such, asks to choose it and counts it as missing', () => {
    fixture.componentRef.setInput('cases', [{ ...cases[0], hint: null }, cases[1]]);
    fixture.detectChanges();
    const rows = [...host().querySelectorAll('.list .row')].map(row => row.textContent);
    expect(rows[0]).toContain('Sin nivel');
    expect(rows[0]).toContain('Faltan 2');
    expect(host().textContent).toContain('Elegí qué nivel es este caso');
    expect(host().querySelector('generic-select')?.textContent).toContain('Elegí el nivel');
  });

  it('shows the level placeholder only while the case has no level', () => {
    expect(host().querySelector('generic-select')?.textContent).not.toContain('Elegí el nivel');
    fixture.componentRef.setInput('cases', [{ ...cases[0], hint: null }, cases[1]]);
    fixture.detectChanges();
    expect(host().querySelector('generic-select')?.textContent).toContain('Elegí el nivel');
  });

  it('opens a case from the grid and from the list', () => {
    const picked = vi.fn();
    fixture.componentInstance.selectCase.subscribe(picked);
    host().querySelectorAll<HTMLElement>('.cell')[3].click();
    host().querySelectorAll<HTMLElement>('.list .row')[0].click();
    expect(picked.mock.calls).toEqual([[1], [0]]);
  });

  it('counts what is missing in each case of the list', () => {
    const rows = [...host().querySelectorAll('.list .row')].map(row => row.textContent);
    expect(rows[0]).toContain('Caso 1');
    expect(rows[0]).toContain('Faltan 1');
    expect(rows[1]).toContain('Faltan 2');
  });

  it('edits the conversation: add a message, flip its role, remove it', () => {
    const add = fixture.debugElement
      .queryAll(By.directive(GenericButton))
      .find(item =>
        (item.nativeElement as HTMLElement).textContent?.includes('+ Mensaje del tutor'),
      );
    (add!.nativeElement as HTMLElement).querySelector('button')!.click();
    expect(changes.mock.calls[0][0].value.messages.at(-1)).toEqual({ role: 'TUTOR', text: '' });

    fixture.componentInstance.flipRole(0);
    expect(changes.mock.calls[1][0].value.messages[0].role).toBe('TUTOR');

    fixture.componentInstance.removeMessage(1);
    expect(changes.mock.calls[2][0].value.messages).toEqual([
      { role: 'STUDENT', text: 'No me anda.' },
    ]);
  });

  it('sets the score of each criterion and explains the problems of the conversation', () => {
    const bars = fixture.debugElement.queryAll(By.directive(ScoreBarComponent));
    (bars[1].componentInstance as ScoreBarComponent).valueChange.emit(35);
    expect(changes).toHaveBeenCalledWith({ index: 0, value: { ...cases[0], scores: [20, 35] } });

    fixture.componentRef.setInput('index', 1);
    fixture.detectChanges();
    expect(host().textContent).toContain('la conversación necesita al menos 2 mensajes');
    expect(host().textContent).toContain('hay un mensaje vacío');
  });

  it('sizes every message to its text, so a message never scrolls on its own', () => {
    const long = 'Probé con lista vacía, un nodo y varios. '.repeat(4);
    fixture.componentRef.setInput('cases', [
      {
        ...cases[0],
        messages: [
          { role: 'STUDENT', text: long },
          { role: 'TUTOR', text: 'Sí\nNo\nTal vez' },
        ],
      },
    ]);
    fixture.detectChanges();
    const fields = fixture.debugElement
      .queryAll(By.directive(GenericTextarea))
      .map(item => item.componentInstance as GenericTextarea);
    expect(fields.map(field => field.rows())).toEqual([2, 2]);
    expect(host().querySelectorAll('.message-field')).toHaveLength(2);
    expect(fields.every(field => field.resize() === 'none')).toBe(true);
  });

  it('leaves only the scores editable when adjusting scores', () => {
    fixture.componentRef.setInput('scoresOnly', true);
    fixture.detectChanges();
    expect(fixture.debugElement.queryAll(By.directive(GenericTextarea))).toHaveLength(0);
    expect(fixture.debugElement.query(By.directive(GenericSelect))).toBeNull();
    expect(host().querySelector('[data-testid="case-level-locked"]')?.textContent).toContain(
      'Nivel bajo',
    );
    expect(host().textContent).toContain('No me anda.');
    expect(host().textContent).toContain('Bajo');
    const labels = fixture.debugElement
      .queryAll(By.directive(GenericButton))
      .map(item => ((item.nativeElement as HTMLElement).textContent ?? '').trim());
    expect(labels.some(label => label.includes('⇄'))).toBe(false);
    expect(host().querySelector('.message-head')).toBeNull();
    (
      fixture.debugElement.queryAll(By.directive(ScoreBarComponent))[1]
        .componentInstance as ScoreBarComponent
    ).valueChange.emit(35);
    expect(changes.mock.calls.at(-1)?.[0]).toEqual({
      index: 0,
      value: { ...cases[0], scores: [20, 35] },
    });
  });
});
