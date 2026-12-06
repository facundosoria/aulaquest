import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { expect, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { QuizQuestionRow } from './quiz-composer.models';
import { QuizQuestionRowComponent } from './quiz-question-row.component';

const baseRow: QuizQuestionRow = {
  key: 'bank-10',
  position: 2,
  statement: '¿Cuál es la complejidad de la búsqueda binaria?',
  typeLabel: 'Opción múltiple',
  pointsInput: '50,00',
  pointsError: '',
  pendingBankWrite: false,
};

@Component({
  imports: [QuizQuestionRowComponent],
  template: `
    <ol>
      <li
        app-quiz-question-row
        [row]="row()"
        (edit)="edits = edits + 1"
        (remove)="removals = removals + 1"
      >
        <button type="button" class="drag-handle">⠿</button>
        <span aiActions class="ai-actions-probe">Aprobar</span>
      </li>
    </ol>
  `,
})
class HostComponent {
  readonly row = signal<QuizQuestionRow>(baseRow);
  edits = 0;
  removals = 0;
}

describe('QuizQuestionRowComponent', () => {
  let fixture: ComponentFixture<HostComponent>;
  let host: HostComponent;
  let element: HTMLElement;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [HostComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(HostComponent);
    host = fixture.componentInstance;
    element = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  });

  it('shows the position, the statement, the type and the points as text', () => {
    expect(element.querySelector('.question-number')?.textContent?.trim()).toBe('2');
    expect(element.textContent).toContain(baseRow.statement);
    expect(element.textContent).toContain('Opción múltiple');
    expect(element.querySelector('.points-value')?.textContent).toContain('50,00');
    expect(element.querySelector('generic-select')).toBeNull();
  });

  it('cancels the points pulse when its row is destroyed', () => {
    vi.useFakeTimers();
    try {
      host.row.set({ ...baseRow, pointsInput: '25,00' });
      fixture.detectChanges();
      expect(element.querySelector('.points-value')?.classList.contains('is-changed')).toBe(true);
      expect(vi.getTimerCount()).toBeGreaterThan(0);

      fixture.destroy();

      expect(vi.getTimerCount()).toBe(0);
    } finally {
      vi.useRealTimers();
    }
  });

  it('keeps the points the same height whatever the value, with no lock nor select', () => {
    expect(element.querySelector('.lock-toggle')).toBeNull();
    expect(element.querySelector('.points-custom')).toBeNull();
    expect(element.querySelector('.points-input')).toBeNull();
  });

  it('projects the drag handle the page gives it', () => {
    expect(element.querySelector('li > .drag-handle')).not.toBeNull();
  });

  it('names a question without statement yet', () => {
    host.row.set({ ...baseRow, statement: '' });
    fixture.detectChanges();

    expect(element.querySelector('.statement')?.textContent?.trim()).not.toBe('');
  });

  it('marks a bank question that was edited here and will be written to the bank', () => {
    expect(element.textContent).not.toContain('Se guarda en el banco');

    host.row.set({ ...baseRow, pendingBankWrite: true });
    fixture.detectChanges();

    expect(element.textContent).toContain('Se guarda en el banco');
  });

  it('shows the value the page wrote, as it is', () => {
    host.row.set({ ...baseRow, pointsInput: '33,34' });
    fixture.detectChanges();

    expect(element.querySelector('.points-value')?.textContent).toContain('33,34');
  });

  it('outlines the edit and remove actions', () => {
    const ghosts = [...element.querySelectorAll('.row-actions button')].filter(button =>
      button.className.includes('tpi-btn-ghost'),
    );

    expect(ghosts.length).toBe(2);
  });

  it('shows the error of invalid points, hovering the value', () => {
    host.row.set({ ...baseRow, pointsInput: 'abc', pointsError: 'No válido' });
    fixture.detectChanges();

    const value = element.querySelector<HTMLElement>('.points-value');
    expect(value?.classList).toContain('is-error');
    expect(value?.getAttribute('title')).toBe('No válido');
  });

  it('asks the page to edit or remove the question, naming it for screen readers', () => {
    const edit = element.querySelector<HTMLElement>('[aria-label="Editar la pregunta 2"]');
    const remove = element.querySelector<HTMLElement>('[aria-label="Quitar la pregunta 2"]');

    (edit?.querySelector('button') ?? edit)?.click();
    (remove?.querySelector('button') ?? remove)?.click();

    expect(host.edits).toBe(1);
    expect(host.removals).toBe(1);
  });

  it('keeps the actions of a question under AI review out of a quiz question', () => {
    expect(element.querySelector('.ai-actions-probe')).toBeNull();
  });

  describe('a generated question under review', () => {
    beforeEach(() => {
      host.row.set({ ...baseRow, aiReview: 'PENDING', pointsHidden: true });
      fixture.detectChanges();
    });

    it('looks like any question of the list, marked as waiting for review', () => {
      expect(element.querySelector('.question-number')?.textContent).toContain('2');
      expect(element.querySelector('.statement')?.textContent).toContain('búsqueda binaria');
      expect(element.textContent).toContain('IA · sin revisar');
    });

    it('has no points nor edit and remove: its actions are the review ones the page gives it', () => {
      expect(element.querySelector('.points')).toBeNull();
      expect(element.querySelector('[aria-label="Editar la pregunta 2"]')).toBeNull();
      expect(element.querySelector('.row-actions .ai-actions-probe')).not.toBeNull();
    });

    it('says when the professor approved it', () => {
      host.row.set({ ...baseRow, aiReview: 'APPROVED', pointsHidden: true });
      fixture.detectChanges();
      expect(element.textContent).toContain('IA · aprobada');
    });
  });

  describe('with the menu layout of the wizard (Figma 2.8b)', () => {
    let row: ComponentFixture<QuizQuestionRowComponent>;

    beforeEach(() => {
      row = TestBed.createComponent(QuizQuestionRowComponent);
      row.componentRef.setInput('row', { ...baseRow, categories: ['SQL', 'Joins'] });
      row.componentRef.setInput('menuLayout', true);
      row.detectChanges();
    });

    it('shows «Tipo · Categoría», «Puntos» and a ⋮ menu instead of the buttons', () => {
      const text = (row.nativeElement as HTMLElement).textContent ?? '';
      expect(text).toContain('Opción múltiple · SQL · Joins');
      expect(text).toContain('Puntos');
      expect((row.nativeElement as HTMLElement).querySelector('.lock-toggle')).toBeNull();
      expect((row.nativeElement as HTMLElement).querySelector('generic-dropdown')).not.toBeNull();
    });

    it('runs each entry of the menu through the outputs the buttons emit', () => {
      const component = row.componentInstance;
      const seen: string[] = [];
      component.edit.subscribe(() => seen.push('edit'));
      component.move.subscribe(offset => seen.push(`move${offset}`));
      component.remove.subscribe(() => seen.push('remove'));

      for (const item of component.menuItems()) component.onMenuSelect(item);

      expect(seen).toEqual(['edit', 'move-1', 'move1', 'remove']);
    });

    it('does not offer to move the first question up nor the last one down', () => {
      row.componentRef.setInput('row', { ...baseRow, position: 1 });
      row.componentRef.setInput('last', true);

      const disabled = row.componentInstance
        .menuItems()
        .filter(item => item.disabled)
        .map(item => item.id);
      expect(disabled).toEqual(['up', 'down']);
    });
  });
});
