import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericButton, GenericTextarea } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { DimensionDraft } from '../../data-access/bundle-draft';
import { ScoreBarComponent } from '../score-bar/score-bar.component';
import { LevelsEditorComponent } from './levels-editor.component';

const criteria = [
  { name: 'Claridad', weight: 60, description: 'Explica con sus palabras qué hace.' },
  { name: 'Corrección', weight: 40, description: 'Funciona en los bordes.' },
];

const dimension: DimensionDraft = {
  levels: [
    { behavior: 'Repite el enunciado.', example: '', score: 25 },
    { behavior: 'Explica en parte.', example: 'insertar agrega al final', score: 20 },
    { behavior: 'Explica todo.', example: 'borrar mueve la cola', score: 90 },
  ],
};

describe('LevelsEditorComponent', () => {
  let fixture: ComponentFixture<LevelsEditorComponent>;
  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [LevelsEditorComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(LevelsEditorComponent);
    fixture.componentRef.setInput('criteria', criteria);
    fixture.componentRef.setInput('dimension', dimension);
    fixture.componentRef.setInput('index', 0);
    fixture.detectChanges();
  });

  it('shows the criterion on display and its three levels in order', () => {
    expect(text()).toContain('Criterio 1 de 2');
    expect(text()).toContain('Claridad · 60 %');
    const tags = [...(fixture.nativeElement as HTMLElement).querySelectorAll('.tag')];
    expect(tags.map(tag => tag.textContent?.trim())).toEqual([
      'Nivel bajo',
      'Nivel medio',
      'Nivel alto',
    ]);
  });

  it('marks what is missing and a score that does not go up', () => {
    expect(text()).toContain('Falta el ejemplo de este nivel.');
    const bars = fixture.debugElement
      .queryAll(By.directive(ScoreBarComponent))
      .map(item => item.componentInstance as ScoreBarComponent);
    expect(bars.map(bar => bar.error())).toEqual([
      '',
      'Tiene que ser mayor que el nivel anterior.',
      '',
    ]);
  });

  it('reports each change with its level', () => {
    const changes = vi.fn();
    fixture.componentInstance.levelChange.subscribe(changes);
    const fields = fixture.debugElement
      .queryAll(By.directive(GenericTextarea))
      .map(item => item.componentInstance as GenericTextarea);
    fields[1].value.set('«Hace lo que pide el TP.»');
    (
      fixture.debugElement.queryAll(By.directive(ScoreBarComponent))[1]
        .componentInstance as ScoreBarComponent
    ).valueChange.emit(55);
    expect(changes.mock.calls).toEqual([
      [{ level: 0, patch: { example: '«Hace lo que pide el TP.»' } }],
      [{ level: 1, patch: { score: 55 } }],
    ]);
  });

  it('moves to the previous and next criterion', () => {
    const moves = vi.fn();
    fixture.componentInstance.move.subscribe(moves);
    const [previous, next] = fixture.debugElement.queryAll(By.directive(GenericButton));
    (previous.nativeElement as HTMLElement).querySelector('button')!.click();
    (next.nativeElement as HTMLElement).querySelector('button')!.click();
    expect(moves.mock.calls).toEqual([[-1], [1]]);
    expect((previous.componentInstance as GenericButton).ariaLabel()).toBe('Criterio anterior');
  });

  it('leaves only the scores editable when adjusting scores', () => {
    fixture.componentRef.setInput('scoresOnly', true);
    fixture.detectChanges();
    expect(fixture.debugElement.queryAll(By.directive(GenericTextarea))).toHaveLength(0);
    expect(text()).toContain('Repite el enunciado.');
    expect(text()).toContain('borrar mueve la cola');
    const changes = vi.fn();
    fixture.componentInstance.levelChange.subscribe(changes);
    (
      fixture.debugElement.queryAll(By.directive(ScoreBarComponent))[0]
        .componentInstance as ScoreBarComponent
    ).valueChange.emit(10);
    expect(changes).toHaveBeenCalledWith({ level: 0, patch: { score: 10 } });
  });
});
