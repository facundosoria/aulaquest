import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../../../core/i18n/i18n-testing';
import { StudentQuestion } from '../../data-access/student-attempt.models';
import { AttemptStepperComponent } from './attempt-stepper.component';

describe('AttemptStepperComponent (HU74)', () => {
  const question: StudentQuestion = {
    itemVersionId: 7,
    statement: 'Java compila a bytecode',
    type: 'TRUE_FALSE',
    points: 0,
    payload: {},
  };
  let fixture: ComponentFixture<AttemptStepperComponent>;

  const render = (
    inputs: { position?: number; total?: number; canGoBack?: boolean; notice?: string } = {},
  ): HTMLElement => {
    fixture = TestBed.createComponent(AttemptStepperComponent);
    fixture.componentRef.setInput('question', question);
    fixture.componentRef.setInput('position', inputs.position ?? 1);
    fixture.componentRef.setInput('total', inputs.total ?? 3);
    fixture.componentRef.setInput('canGoBack', inputs.canGoBack ?? false);
    fixture.componentRef.setInput('notice', inputs.notice ?? null);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };

  /** The buttons of the bar, in order, with the place each one has and whether it is disabled. */
  const bar = (host: HTMLElement): { slot: string; label: string; disabled: boolean }[] =>
    Array.from(host.querySelectorAll<HTMLElement>('.bar generic-button'), button => ({
      slot: Array.from(button.classList).find(name => name.startsWith('slot-')) ?? '',
      label: button.textContent?.trim().replace(/^[←→]\s*|\s*[←→]$/g, '') ?? '',
      disabled: button.querySelector('button')?.disabled ?? false,
    }));

  beforeEach(() => TestBed.configureTestingModule({ providers: [provideFakeI18n()] }));

  it('shows one question with its position', () => {
    const host = render({ position: 2, total: 5 });

    expect(host.querySelectorAll('app-theory-question-answer').length).toBe(1);
    expect(host.querySelector('.position')?.textContent).toContain(
      'theoretical.attempt.stepper.progress',
    );
  });

  it('keeps back on the left and one button on the right on every question', () => {
    for (const position of [1, 2, 3]) {
      const slots = bar(render({ position, total: 3, canGoBack: position > 1 })).map(b => b.slot);
      expect(slots[0]).toBe('slot-back');
      expect(slots[1]).toContain('slot-next');
      expect(slots).toHaveLength(2);
    }
  });

  it('disables "Anterior" when it cannot go back, instead of removing it', () => {
    expect(bar(render({ position: 1, canGoBack: false }))[0]).toMatchObject({
      label: 'theoretical.attempt.stepper.back',
      disabled: true,
    });
    expect(bar(render({ position: 2, canGoBack: true }))[0].disabled).toBe(false);
  });

  it('shows "Siguiente" until the last question, where "Entregar" takes its place', () => {
    const middle = bar(render({ position: 2, total: 3 }));
    expect(middle).toHaveLength(2);
    expect(middle[1]).toMatchObject({ label: 'theoretical.attempt.stepper.next', disabled: false });

    const last = bar(render({ position: 3, total: 3 }));
    expect(last).toHaveLength(2);
    expect(last[1]).toMatchObject({ label: 'theoretical.attempt.stepper.submit', disabled: false });
  });

  it('emits what each button asks for', () => {
    const host = render({ position: 2, total: 3, canGoBack: true });
    const events: string[] = [];
    fixture.componentInstance.back.subscribe(() => events.push('back'));
    fixture.componentInstance.next.subscribe(() => events.push('next'));

    host.querySelectorAll<HTMLElement>('.bar generic-button').forEach(button => button.click());
    expect(events).toEqual(['back', 'next']);

    const last = render({ position: 3, total: 3 });
    fixture.componentInstance.deliver.subscribe(() => events.push('deliver'));
    last.querySelector<HTMLElement>('.slot-submit')?.click();
    expect(events).toEqual(['back', 'next', 'deliver']);
  });

  it('paints «Entregar» green, or in the primary colour when the page asks for it', () => {
    const green = render({ position: 3, total: 3 });
    expect(green.querySelector('.slot-submit button')?.classList).toContain('tpi-btn-success');

    fixture = TestBed.createComponent(AttemptStepperComponent);
    fixture.componentRef.setInput('question', question);
    fixture.componentRef.setInput('position', 3);
    fixture.componentRef.setInput('total', 3);
    fixture.componentRef.setInput('submitTone', 'primary');
    fixture.detectChanges();
    const primary = fixture.nativeElement as HTMLElement;

    expect(primary.querySelector('.slot-submit button')?.classList).toContain('tpi-btn-primary');
    expect(primary.querySelector('.slot-submit button')?.classList).not.toContain(
      'tpi-btn-success',
    );
  });

  it('disables "Entregar" on the last question when the page says it cannot deliver yet', () => {
    fixture = TestBed.createComponent(AttemptStepperComponent);
    fixture.componentRef.setInput('question', question);
    fixture.componentRef.setInput('position', 3);
    fixture.componentRef.setInput('total', 3);
    fixture.componentRef.setInput('canDeliver', false);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const events: string[] = [];
    fixture.componentInstance.deliver.subscribe(() => events.push('deliver'));

    host.querySelector<HTMLElement>('.slot-submit')?.click();

    expect(bar(host)[1]).toMatchObject({
      label: 'theoretical.attempt.stepper.submit',
      disabled: true,
    });
    expect(events).toEqual([]);
  });

  it('asks for nothing from a disabled button, even if the click reaches the host', () => {
    const host = render({ position: 3, total: 3, canGoBack: false });
    const events: string[] = [];
    fixture.componentInstance.back.subscribe(() => events.push('back'));
    fixture.componentInstance.next.subscribe(() => events.push('next'));

    host.querySelector<HTMLElement>('.slot-back')?.click();

    expect(events).toEqual([]);
  });

  it('shows a failed save or delivery in the middle of the bar, as an alert', () => {
    const host = render({ notice: 'No se pudo guardar el borrador.' });

    const notice = host.querySelector('.bar .notice-text');
    expect(notice?.getAttribute('role')).toBe('alert');
    expect(notice?.textContent).toContain('No se pudo guardar el borrador.');
    expect(host.querySelector('.bar .notice generic-button')).toBeNull();
    expect(render().querySelector('.bar .notice')).toBeNull();
  });

  it('offers "Reintentar" next to a save that can be sent again, and waits while it is', () => {
    const host = render({ notice: 'No pudimos guardar las respuestas.' });
    fixture.componentRef.setInput('noticeRetryable', true);
    fixture.detectChanges();
    let retries = 0;
    fixture.componentInstance.retry.subscribe(() => retries++);

    const retry = host.querySelector<HTMLElement>('.bar .notice generic-button');
    expect(retry?.textContent?.trim()).toBe('common.actions.retry');
    retry?.querySelector('button')?.click();
    expect(retries).toBe(1);

    fixture.componentRef.setInput('noticeRetrying', true);
    fixture.detectChanges();
    expect(retry?.querySelector('button')?.disabled).toBe(true);
  });

  it('starts the next question at the top of the answers and puts the focus on its position', () => {
    const host = render({ position: 1 });
    const area = host.querySelector<HTMLElement>('.answer-area')!;
    area.scrollTop = 80;

    fixture.componentRef.setInput('position', 2);
    fixture.detectChanges();
    fixture.detectChanges();

    expect(area.scrollTop).toBe(0);
    expect(document.activeElement).toBe(host.querySelector('.position'));
  });

  it('asks for the question card at the full height of the answer box', () => {
    const host = render();

    expect(host.querySelector('app-theory-question-answer')?.classList).toContain('fill-height');
  });

  it('makes the answers the only part that scrolls, with their gutter reserved', () => {
    render();
    const styles = Array.from(document.querySelectorAll('style'))
      .map(style => style.textContent ?? '')
      .join('');

    expect(styles).toMatch(/\.answer-area[^{]*\{[^}]*overflow-y:\s*auto/);
    expect(styles).toMatch(/\.answer-area[^{]*\{[^}]*scrollbar-gutter:\s*stable/);
  });
});
