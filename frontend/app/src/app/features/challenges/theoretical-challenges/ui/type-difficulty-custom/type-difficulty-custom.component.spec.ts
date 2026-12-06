import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import {
  TypeCustomization,
  TypeDifficultyCustomComponent,
} from './type-difficulty-custom.component';

describe('TypeDifficultyCustomComponent', () => {
  let fixture: ComponentFixture<TypeDifficultyCustomComponent>;
  let applied: TypeCustomization[];

  const create = (type: 'MULTIPLE_CHOICE' | 'TRUE_FALSE', count: number, room = 30): void => {
    TestBed.configureTestingModule({
      imports: [TypeDifficultyCustomComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(TypeDifficultyCustomComponent);
    fixture.componentRef.setInput('type', type);
    fixture.componentRef.setInput('count', count);
    fixture.componentRef.setInput('room', room);
    applied = [];
    fixture.componentInstance.applied.subscribe(plan => applied.push(plan));
    fixture.detectChanges();
  };

  const element = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const buttons = (): HTMLButtonElement[] => [...element().querySelectorAll('button')];
  const done = (): HTMLButtonElement => buttons().at(-1)!;
  const step = (rowSelector: string, index: number, button: 0 | 1): void => {
    const field = element().querySelectorAll(rowSelector)[index];
    field.querySelectorAll('button')[button].click();
    fixture.detectChanges();
  };
  const increase = (rowSelector: string, index: number): void => step(rowSelector, index, 1);
  const decrease = (rowSelector: string, index: number): void => step(rowSelector, index, 0);
  const levelPlus = (index: number): HTMLButtonElement =>
    element().querySelectorAll('.levels app-count-field')[index].querySelectorAll('button')[1];

  it('asks only for the difficulties of a type that is not a multiple choice', () => {
    create('TRUE_FALSE', 2);
    expect(element().querySelectorAll('.question').length).toBe(0);
    expect(element().querySelectorAll('.levels app-count-field').length).toBe(3);
  });

  it('starts from what the type asks for and hands the plan over', () => {
    create('TRUE_FALSE', 2);
    done().click();
    expect(applied).toEqual([
      {
        count: 2,
        plan: { mode: 'CUSTOM', custom: { easy: 1, medium: 1, hard: 0 }, choices: [] },
      },
    ]);
  });

  it('takes the sum of the difficulties as the questions of the type, above what it asked for', () => {
    create('TRUE_FALSE', 2);
    increase('.levels app-count-field', 2);

    expect(element().textContent).toContain('3 preguntas');
    // The badge says it: no line under the levels repeats the count.
    expect(element().querySelector('.levels + .hint')).toBeNull();
    done().click();
    expect(applied).toEqual([
      {
        count: 3,
        plan: { mode: 'CUSTOM', custom: { easy: 1, medium: 1, hard: 1 }, choices: [] },
      },
    ]);
  });

  it('adds a row for each question the multiple choice gains, and its shape is handed over', () => {
    create('MULTIPLE_CHOICE', 2);
    increase('.levels app-count-field', 0);

    expect(element().querySelectorAll('.question').length).toBe(3);
    // The rows follow the order of difficulty: the new easy question comes first.
    expect(
      [...element().querySelectorAll('.question .level')].map(level => level.textContent?.trim()),
    ).toEqual(['Fácil', 'Fácil', 'Media']);
    increase('.question app-count-field', 4);
    done().click();
    expect(applied[0].count).toBe(3);
    expect(applied[0].plan.choices).toEqual([
      { options: 4, correct: 1 },
      { options: 4, correct: 1 },
      { options: 5, correct: 1 },
    ]);
  });

  it('drops the rows of the questions taken away, and keeps the shape of the ones left', () => {
    create('MULTIPLE_CHOICE', 3);
    increase('.question app-count-field', 0);
    decrease('.levels app-count-field', 1);

    expect(element().querySelectorAll('.question').length).toBe(2);
    done().click();
    expect(applied[0].count).toBe(2);
    expect(applied[0].plan.choices).toEqual([
      { options: 5, correct: 1 },
      { options: 4, correct: 1 },
    ]);
  });

  it('does not go past the room the request has left for the type', () => {
    create('TRUE_FALSE', 2, 3);
    increase('.levels app-count-field', 2);

    expect(levelPlus(0).disabled).toBe(true);
    expect(levelPlus(2).disabled).toBe(true);
  });

  it('does not finish without a question, which would take the type out of the request', () => {
    create('TRUE_FALSE', 2);
    decrease('.levels app-count-field', 0);
    decrease('.levels app-count-field', 1);
    done().click();
    fixture.detectChanges();

    expect(applied).toEqual([]);
    expect(element().querySelector('.hint.error')?.textContent).toContain(
      'Pedí al menos una pregunta',
    );
  });

  it('names the columns once, over the steppers of every question', () => {
    create('MULTIPLE_CHOICE', 2);

    const columns = [...element().querySelectorAll('.columns span')].map(c =>
      c.textContent?.trim(),
    );
    expect(columns).toEqual(['Pregunta', 'Dificultad', 'Opciones', 'Respuestas correctas']);
    expect(element().querySelectorAll('.question app-count-field .row.bare').length).toBe(4);
  });

  it('lists one row per question and keeps at least one wrong option', () => {
    create('MULTIPLE_CHOICE', 2);
    expect(element().querySelectorAll('.question').length).toBe(2);

    const correct = (): Element =>
      element().querySelectorAll('.question')[0].querySelectorAll('app-count-field')[1];
    for (let step = 0; step < 5; step++) {
      correct().querySelectorAll('button')[1].click();
      fixture.detectChanges();
    }
    done().click();
    expect(applied[0].plan.choices).toEqual([
      { options: 4, correct: 3 },
      { options: 4, correct: 1 },
    ]);
  });
  it('takes the right answers down with the options, so a question always keeps a wrong one', () => {
    create('MULTIPLE_CHOICE', 1);
    // 4 options: up to 3 right answers.
    increase('.question app-count-field', 1);
    increase('.question app-count-field', 1);
    decrease('.question app-count-field', 0);
    done().click();

    expect(applied[0].plan.choices).toEqual([{ options: 3, correct: 2 }]);
  });

  it('does not finish with a question shape the generator cannot write, and says why', () => {
    create('MULTIPLE_CHOICE', 1);
    fixture.componentRef.setInput('plan', {
      mode: 'CUSTOM',
      custom: { easy: 1, medium: 0, hard: 0 },
      choices: [{ options: 8, correct: 1 }],
    });
    fixture.detectChanges();
    done().click();
    fixture.detectChanges();

    expect(applied).toEqual([]);
    expect(element().querySelector('.hint.error')?.textContent).toContain(
      'Cada pregunta lleva de 2 a 6 opciones',
    );
  });
});
