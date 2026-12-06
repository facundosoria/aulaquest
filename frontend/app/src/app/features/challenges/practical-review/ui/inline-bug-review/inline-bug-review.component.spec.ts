import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { elementOf, textOf } from '../../../../../testing/dom.testing';

import { InlineBugReviewComponent, bugReviewLines } from './inline-bug-review.component';

const SOURCE = 'int a = 1;\nint b = 2;\nint c = a / 0;\nreturn c;\n';
const MARKED = [
  { from: 1, to: 1, correct: false },
  { from: 3, to: 3, correct: true },
];
const BUGS = [
  { id: 'b1', lines: { from: 3, to: 3 }, description: 'Divide por cero' },
  { id: 'b2', lines: { from: 4, to: 4 }, description: null },
];

describe('bugReviewLines', () => {
  it("marks the student's ranges as right or wrong and tags only their first line", () => {
    const lines = bugReviewLines(SOURCE, MARKED, BUGS, false);

    expect(lines.map(line => line.mark)).toEqual(['wrong', null, 'right', null]);
    expect(lines.map(line => line.opensRange)).toEqual([true, false, true, false]);
    expect(lines.every(line => line.bug === 0)).toBe(true);
  });

  it('shows the bugs of the key instead, numbered', () => {
    const lines = bugReviewLines(SOURCE, MARKED, BUGS, true);

    expect(lines.map(line => line.mark)).toEqual([null, null, 'bug', 'bug']);
    expect(lines.map(line => line.bug)).toEqual([0, 0, 1, 2]);
  });
});

describe('InlineBugReviewComponent', () => {
  let fixture: ComponentFixture<InlineBugReviewComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [InlineBugReviewComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(InlineBugReviewComponent);
    fixture.componentRef.setInput('source', SOURCE);
    fixture.componentRef.setInput('markedRanges', MARKED);
    fixture.componentRef.setInput('bugs', BUGS);
    fixture.detectChanges();
  });

  const reveal = (): HTMLButtonElement =>
    elementOf(fixture).querySelector<HTMLButtonElement>('.reveal button')!;
  const lineClasses = (): string[] =>
    Array.from(elementOf(fixture).querySelectorAll('li')).map(
      line =>
        ['right', 'wrong', 'bug'].find(mark => line.classList.contains(`code-line-${mark}`)) ?? '',
    );
  const pointer = (type: string, button = 0): void => {
    reveal().dispatchEvent(new PointerEvent(type, { button, bubbles: true }));
    fixture.detectChanges();
  };
  const key = (type: string, value: string): void => {
    reveal().dispatchEvent(new KeyboardEvent(type, { key: value, bubbles: true }));
    fixture.detectChanges();
  };

  it("shows the student's answer by default, tagged in text and not only by color", () => {
    expect(lineClasses()).toEqual(['wrong', '', 'right', '']);
    expect(textOf(fixture)).toContain('Correcto');
    expect(textOf(fixture)).toContain('Incorrecto');
    expect(textOf(fixture)).toContain('Correctos: 1. Incorrectos: 1. Bugs del desafío: 2.');
    expect(reveal().getAttribute('aria-pressed')).toBe('false');
  });

  it('shows the bugs of the key only while the button is held down with the pointer', () => {
    pointer('pointerdown');

    expect(lineClasses()).toEqual(['', '', 'bug', 'bug']);
    expect(textOf(fixture)).not.toContain('Divide por cero');
    expect(textOf(fixture)).not.toContain('Incorrecto');
    expect(reveal().getAttribute('aria-pressed')).toBe('true');

    pointer('pointerup');

    expect(lineClasses()).toEqual(['wrong', '', 'right', '']);
    expect(reveal().getAttribute('aria-pressed')).toBe('false');
  });

  it('is an eye button on the code frame, named for assistive technology', () => {
    expect(reveal().closest('.code-frame')).not.toBeNull();
    expect(reveal().querySelector('generic-icon')).not.toBeNull();
    expect(reveal().getAttribute('aria-label')).toBe(
      'Mantené presionado para ver las respuestas correctas',
    );
  });

  it('is not focused by a mouse press, so its tooltip does not stay open after the click', () => {
    const press = new MouseEvent('mousedown', { button: 0, bubbles: true, cancelable: true });
    reveal().dispatchEvent(press);

    expect(press.defaultPrevented).toBe(true);
  });

  it('lets the key go when the pointer leaves the button or presses another button', () => {
    pointer('pointerdown');
    pointer('pointerleave');
    expect(fixture.componentInstance.revealed()).toBe(false);

    pointer('pointerdown', 2);
    expect(fixture.componentInstance.revealed()).toBe(false);
  });

  it('is held from the keyboard with Space or Enter and released on key up or blur', () => {
    key('keydown', ' ');
    expect(fixture.componentInstance.revealed()).toBe(true);
    key('keyup', ' ');
    expect(fixture.componentInstance.revealed()).toBe(false);

    key('keydown', 'Enter');
    expect(fixture.componentInstance.revealed()).toBe(true);
    reveal().dispatchEvent(new FocusEvent('blur'));
    fixture.detectChanges();
    expect(fixture.componentInstance.revealed()).toBe(false);

    key('keydown', 'a');
    expect(fixture.componentInstance.revealed()).toBe(false);
  });

  it('says so when the student marked no line', () => {
    fixture.componentRef.setInput('markedRanges', []);
    fixture.detectChanges();

    expect(textOf(fixture)).toContain('El alumno no marcó ningún renglón.');
  });
});
