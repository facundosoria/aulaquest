import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { elementOf, textOf } from '../../../../../testing/dom.testing';
import { InlineReviewBlank } from '../../../practical-challenges/data-access/inline-attempt.models';

import {
  InlineCompletionReviewComponent,
  completionSegments,
} from './inline-completion-review.component';

const SOURCE = 'for (int i = 0; [[1]]; [[2]]) {\n  sum += [[3]];\n}';
const BLANKS: InlineReviewBlank[] = [
  {
    blankId: 'cond',
    number: 1,
    kind: 'OPTIONS',
    answer: 'i < n',
    correct: true,
    expected: 'i < n',
    accepted: [],
  },
  {
    blankId: 'step',
    number: 2,
    kind: 'FREE_TEXT',
    answer: 'i--',
    correct: false,
    expected: 'i++',
    accepted: ['++i'],
  },
  {
    blankId: 'item',
    number: 3,
    kind: 'FREE_TEXT',
    answer: null,
    correct: false,
    expected: 'values[i]',
    accepted: [],
  },
];

describe('completionSegments', () => {
  it('splits the code at each blank and keeps an unknown placeholder as text', () => {
    const segments = completionSegments('a [[1]] b [[9]] c', BLANKS.slice(0, 1));

    expect(segments.map(segment => segment.blank?.blankId ?? segment.text)).toEqual([
      'a ',
      'cond',
      ' b [[9]] c',
    ]);
  });
});

describe('InlineCompletionReviewComponent', () => {
  let fixture: ComponentFixture<InlineCompletionReviewComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [InlineCompletionReviewComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(InlineCompletionReviewComponent);
    fixture.componentRef.setInput('source', SOURCE);
    fixture.componentRef.setInput('blanks', BLANKS);
    fixture.detectChanges();
  });

  /** The kit badge of each blank: an interactive badge renders a native button. */
  const blanks = (): HTMLButtonElement[] =>
    Array.from(elementOf(fixture).querySelectorAll<HTMLButtonElement>('.blank button.tpi-badge'));

  it("shows each student's answer in its place as a kit badge in the tone of its verdict", () => {
    expect(blanks().map(blank => blank.querySelector('.blank-answer')?.textContent)).toEqual([
      'i < n',
      'i--',
      'Sin respuesta',
    ]);
    expect(blanks().map(blank => blank.className.includes('success'))).toEqual([
      true,
      false,
      false,
    ]);
    expect(blanks().map(blank => blank.className.includes('danger'))).toEqual([false, true, true]);
    expect(blanks()[2].querySelector('.blank-empty')).not.toBeNull();
    expect(blanks().every(blank => blank.querySelector('generic-icon') !== null)).toBe(true);
    expect(textOf(fixture)).toContain('Huecos correctos: 1 de 3.');
  });

  it('makes every blank a focusable button named with its answer and verdict', () => {
    expect(blanks().every(blank => blank.type === 'button')).toBe(true);
    expect(blanks()[0].getAttribute('aria-label')).toBe(
      'Hueco 1: i < n. La respuesta es correcta.',
    );
    expect(blanks()[1].getAttribute('aria-label')).toBe(
      'Hueco 2: i--. La respuesta correcta era i++.',
    );
    expect(blanks()[2].getAttribute('aria-label')).toBe(
      'Hueco 3: Sin respuesta. La respuesta correcta era values[i].',
    );
  });

  it('opens the verdict above a blank when the pointer is over it', async () => {
    const tooltips = elementOf(fixture).querySelectorAll<HTMLElement>('generic-tooltip');

    tooltips[1].dispatchEvent(new MouseEvent('mouseenter'));
    fixture.detectChanges();
    await fixture.whenStable();

    expect(document.body.textContent).toContain('La respuesta correcta era i++');
    expect(tooltips[1].getAttribute('position') ?? 'top').toBe('top');
  });

  it('keeps the code around the blanks as it was written', () => {
    const code = elementOf(fixture).querySelector('pre code')?.textContent ?? '';

    expect(code).toContain('for (int i = 0; ');
    expect(code).toContain('\n  sum += ');
  });
});
