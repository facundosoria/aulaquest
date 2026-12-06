import { ComponentFixture, TestBed } from '@angular/core/testing';
import { expect } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { QuizScoreFooterComponent, scoreTone } from './quiz-score-footer.component';

describe('QuizScoreFooterComponent', () => {
  let fixture: ComponentFixture<QuizScoreFooterComponent>;
  let element: HTMLElement;

  const set = (name: string, value: unknown): void => {
    fixture.componentRef.setInput(name, value);
    fixture.detectChanges();
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [QuizScoreFooterComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(QuizScoreFooterComponent);
    element = fixture.nativeElement as HTMLElement;
    fixture.componentRef.setInput('totalCents', 5000);
    fixture.componentRef.setInput('fullScore', 10000);
    fixture.componentRef.setInput('totalLabel', '50');
    fixture.componentRef.setInput('fullScoreLabel', '100');
    fixture.componentRef.setInput('navigationOptions', [
      { value: 'FREE', label: 'Libre' },
      { value: 'FORWARD_ONLY', label: 'Solo hacia adelante' },
    ]);
    fixture.componentRef.setInput('navigation', 'FREE');
    fixture.componentRef.setInput('randomOrderHint', 'Cada intento ve su propio orden');
    fixture.detectChanges();
  });

  const cases: [number, string][] = [
    [0, 'danger'],
    [49, 'danger'],
    [50, 'gold'],
    [99, 'gold'],
    [100, 'success'],
    [101, 'danger'],
  ];
  for (const [percent, tone] of cases) {
    it(`colours the bar at ${percent} % of the full score as ${tone}`, () => {
      set('totalCents', percent * 100);

      expect(fixture.componentInstance.tone()).toBe(tone);
      expect(scoreTone(percent * 100, 10000)).toBe(tone);
    });
  }

  it('names its leaving action and emits exit when pressed', () => {
    const button = element.querySelector<HTMLButtonElement>('.exit-button button')!;
    expect(button.textContent).toContain('Salir');

    let exited = 0;
    fixture.componentInstance.exit.subscribe(() => exited++);
    button.click();

    expect(exited).toBe(1);
  });

  it('hides the leaving action when the page that embeds the composer owns the way out', () => {
    fixture.componentRef.setInput('exitHidden', true);
    fixture.detectChanges();

    expect(element.querySelector('.exit-button')).toBeNull();
  });

  it('colours the bar green for a total within the tolerance, as for the exact one', () => {
    set('totalCents', 9999);
    set('fullScore', 10000);
    expect(fixture.componentInstance.tone()).toBe('gold');

    set('withinTolerance', true);

    expect(fixture.componentInstance.tone()).toBe('success');
    expect(scoreTone(9999, 10000, true)).toBe('success');
  });

  it('lays the controls out in one row: exit, navigation, draw, switches, score, save', () => {
    const row = element.querySelector('.footer-row')!;
    const order = [...row.children].map(child =>
      child.tagName === 'GENERIC-SEGMENTED' || child.classList.contains('footer-control-with-help')
        ? 'navigation'
        : child.className.split(' ').find(name => name !== 'ng-star-inserted'),
    );

    expect(order).toEqual([
      'exit-button',
      'navigation',
      'draw-field',
      'switch-group',
      'score-meter',
      'save-button',
    ]);
    // The challenge settings decide the correction: the bar only has the order switch.
    const switches = element.querySelector('.switch-group')!;
    expect(switches.querySelector('.random-order-field')).not.toBeNull();
    expect(switches.querySelector('.show-correction-field')).toBeNull();
    expect(element.querySelector('generic-badge')).toBeNull();
    // The hint is read by the switch and by the (i), so no native title repeats it on hover.
    expect(element.querySelector('.random-order-field')?.hasAttribute('title')).toBe(false);
  });

  it('shows the message line only while there is a message', () => {
    expect(element.querySelector('.footer-message')).toBeNull();

    set('blockedReason', 'Falta una pregunta');

    expect(element.querySelector('.footer-message .blocked-reason')?.textContent).toContain(
      'Falta una pregunta',
    );
  });

  it('names the random order switch by its hint, read aloud and not shown', () => {
    const toggle = element.querySelector<HTMLInputElement>(
      '.random-order-field input[role="switch"]',
    );
    const hintId = toggle?.getAttribute('aria-describedby');
    const hint = hintId ? element.querySelector(`[id="${hintId}"]`) : null;

    expect(hint?.textContent?.trim()).toBe('Cada intento ve su propio orden');
    expect(hint?.classList.contains('tpi-sr-only')).toBe(true);
  });

  describe('draw per student', () => {
    const drawSwitch = (): HTMLInputElement | null =>
      element.querySelector<HTMLInputElement>('.draw-field input[role="switch"]');

    it('sits with the other ways the student gets the quiz and emits its new state', () => {
      const changes: boolean[] = [];
      fixture.componentInstance.drawModeChange.subscribe(value => changes.push(value));

      drawSwitch()!.click();

      expect(changes).toEqual([true]);
      expect(element.querySelector('.draw-field button.help-dot')).not.toBeNull();
    });

    it('is shown but locked while the quiz cannot draw', () => {
      set('drawDisabled', true);

      expect(drawSwitch()?.disabled).toBe(true);
    });

    it('is not offered for a quiz that can never draw', () => {
      set('drawAvailable', false);

      expect(element.querySelector('.draw-field')).toBeNull();
    });
  });

  describe('in the new challenge wizard (Figma 2.8b–f)', () => {
    beforeEach(() => {
      set('wizard', true);
      set('hasQuestions', true);
    });

    it('lays «Cómo se responde» out as four selects with the hint of each value', () => {
      const labels = [...element.querySelectorAll('.answer-grid label')].map(label =>
        label.textContent?.trim(),
      );
      expect(labels).toEqual(['Navegación', 'Orden de las preguntas', 'Preguntas por alumno']);
      expect(element.textContent).toContain('Todos ven el orden en que las cargaste.');
      expect(element.querySelector('.exit-button')).toBeNull();
    });

    it('turns each select into the output its switch used to emit', () => {
      const footer = fixture.componentInstance;
      const emitted: unknown[] = [];
      footer.navigationChange.subscribe(value => emitted.push(value));
      footer.randomOrderChange.subscribe(value => emitted.push(value));
      footer.drawModeChange.subscribe(value => emitted.push(value));

      footer.onAnswerChange('navigation', 'forward');
      footer.onAnswerChange('order', 'random');
      footer.onAnswerChange('perStudent', 'draw');

      expect(emitted).toEqual(['FORWARD_ONLY', true, true]);
    });

    it('locks the order on «Aleatorio» while the draw is on', () => {
      set('drawMode', true);

      const order = fixture.componentInstance.answerFields()[1];
      expect(order.value).toBe('random');
      expect(order.disabled).toBe(true);
      expect(element.textContent).not.toContain('Repartir equitativamente');
    });

    it('paints a score that does not add up in red and says what is missing', () => {
      set('totalCents', 6667);
      set('blockedReason', 'Faltan 33,33');

      expect(fixture.componentInstance.tone()).toBe('danger');
      expect(element.querySelector('.score-total.is-danger')).not.toBeNull();
      expect(element.querySelector('.score-error')?.textContent).toContain('Faltan 33,33');
    });

    it('leaves the score out while there are no questions (Figma 2.8a)', () => {
      set('hasQuestions', false);

      expect(element.querySelector('.score-row')).toBeNull();
      expect(element.querySelector('.answer-grid')).not.toBeNull();
    });
  });
});
