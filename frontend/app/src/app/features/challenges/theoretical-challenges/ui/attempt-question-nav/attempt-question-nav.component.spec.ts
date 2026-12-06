import { ComponentFixture, TestBed } from '@angular/core/testing';
import { expect, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { AttemptNavItem, AttemptQuestionNavComponent } from './attempt-question-nav.component';

describe('AttemptQuestionNavComponent', () => {
  let fixture: ComponentFixture<AttemptQuestionNavComponent>;
  let element: HTMLElement;

  const items: AttemptNavItem[] = [
    { answered: true, fixed: false },
    { answered: false, fixed: false },
    { answered: true, fixed: false },
  ];

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [AttemptQuestionNavComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(AttemptQuestionNavComponent);
    element = fixture.nativeElement as HTMLElement;
    fixture.componentRef.setInput('items', items);
    fixture.componentRef.setInput('current', 1);
    fixture.detectChanges();
  });

  it('titles the grid and says how many questions are answered, with no legend', () => {
    expect(element.querySelector('.nav-title')?.textContent).toContain('Preguntas');
    expect(element.querySelector('.nav-count')?.textContent).toContain('2 de 3 respondidas');
    expect(element.querySelector('.legend')).toBeNull();
  });

  it('marks the question on screen and the answered ones, and jumps to a question', () => {
    const go = vi.fn();
    fixture.componentInstance.go.subscribe(go);
    const cells = [...element.querySelectorAll<HTMLButtonElement>('button.cell')];

    expect(cells[1].getAttribute('aria-current')).toBe('step');
    expect(cells[0].classList).toContain('is-answered');

    cells[2].click();
    expect(go).toHaveBeenCalledWith(2);
  });

  it('gives every state the same border width, so choosing an answer moves nothing', () => {
    const styles = Array.from(document.querySelectorAll('style'))
      .map(style => style.textContent ?? '')
      .join('');
    const rules = (selector: RegExp): string[] =>
      [...styles.matchAll(selector)].map(match => match[1]);

    // One border width in the base rule, and no state rule changes it or the box.
    expect(rules(/\.cell\[[^\]]*\]\s*\{([^}]*)\}/g).join('')).toMatch(/border:\s*2px solid/);
    const states = rules(/\.cell\.is-(?:answered|fixed|current)[^{]*\{([^}]*)\}/g).join('');
    expect(states).not.toMatch(/border-width|border:\s*\d/);
    expect(states).not.toMatch(/padding|font-weight|width:|height:/);
  });

  it('shows the passed questions of a sequential navigation as fixed, with no button', () => {
    fixture.componentRef.setInput('free', false);
    fixture.componentRef.setInput('items', [
      { answered: true, fixed: true },
      { answered: false, fixed: false },
    ]);
    fixture.detectChanges();

    expect(element.querySelectorAll('button.cell').length).toBe(0);
    expect(element.querySelector('.cell.is-fixed')).not.toBeNull();
    expect(element.querySelector('.nav-hint')?.textContent).toContain('Se avanza en orden');
  });
});
