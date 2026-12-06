import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  createAttemptCountdown,
  formatRemaining,
  levelOf,
  markOf,
  type CountdownElements,
} from './attempt-countdown';
import { setLocale } from './i18n';

const MIN = 60_000;

function node() {
  const attributes = new Map<string, string>();
  return Object.assign(new EventTarget(), {
    hidden: false,
    textContent: '',
    title: '',
    dataset: {},
    attributes,
    setAttribute: (name: string, value: string) => attributes.set(name, value),
  });
}

function harness() {
  const elements = {
    root: node(),
    label: node(),
    time: node(),
    warning: node(),
    warningText: node(),
    dismiss: node(),
    toggle: node(),
    showIcon: node(),
    hideIcon: node(),
  };
  let clock = 0;
  let tick: (() => void) | undefined;
  const cancel = vi.fn(() => {
    tick = undefined;
  });
  const onConceal = vi.fn();
  const countdown = createAttemptCountdown(elements as unknown as CountdownElements, {
    now: () => clock,
    every: (callback) => {
      tick = callback;
      return 1;
    },
    cancel,
    onConceal,
  });
  return {
    ...elements,
    countdown,
    cancel,
    onConceal,
    ticking: () => tick !== undefined,
    /** Moves the monotonic clock and fires the one-second tick. */
    advance(ms: number) {
      clock += ms;
      tick?.();
    },
  };
}

describe('attempt countdown helpers', () => {
  it('formats the time left with hours, rounding seconds up', () => {
    expect(formatRemaining(2 * 3_600_000)).toBe('2:00:00');
    expect(formatRemaining(59 * MIN + 59_001)).toBe('1:00:00');
    expect(formatRemaining(15 * MIN)).toBe('0:15:00');
    expect(formatRemaining(1)).toBe('0:00:01');
    expect(formatRemaining(0)).toBe('0:00:00');
    expect(formatRemaining(-5_000)).toBe('0:00:00');
  });

  it('turns amber from 15 minutes and red from 5', () => {
    expect(levelOf(15 * MIN + 1)).toBe('normal');
    expect(levelOf(15 * MIN)).toBe('warn');
    expect(levelOf(5 * MIN + 1)).toBe('warn');
    expect(levelOf(5 * MIN)).toBe('danger');
    expect(levelOf(0)).toBe('over');
  });

  it('names the smallest mark crossed, and none before 15 minutes or after the deadline', () => {
    expect(markOf(16 * MIN)).toBeUndefined();
    expect(markOf(15 * MIN)).toBe(15);
    expect(markOf(6 * MIN)).toBe(15);
    expect(markOf(5 * MIN)).toBe(5);
    expect(markOf(1)).toBe(5);
    expect(markOf(0)).toBeUndefined();
  });
});

describe('attempt countdown', () => {
  afterEach(() => {
    setLocale('es');
  });

  it('stays hidden and idle without a deadline', () => {
    const h = harness();
    h.countdown.update(undefined);
    expect(h.root.hidden).toBe(true);
    expect(h.warning.hidden).toBe(true);
    expect(h.ticking()).toBe(false);
  });

  it('runs every second with the monotonic clock from the time the snapshot carried', () => {
    const h = harness();
    h.countdown.update(30 * MIN);
    expect(h.root.hidden).toBe(false);
    expect(h.label.textContent).toBe('Tiempo restante');
    expect(h.time.textContent).toBe('0:30:00');
    expect(h.root.dataset).toMatchObject({ level: 'normal' });
    h.advance(1_000);
    expect(h.time.textContent).toBe('0:29:59');
    h.advance(59_000);
    expect(h.time.textContent).toBe('0:29:00');
  });

  it('follows a new snapshot instead of its own count', () => {
    const h = harness();
    h.countdown.update(30 * MIN);
    h.advance(10_000);
    h.countdown.update(20 * MIN);
    expect(h.time.textContent).toBe('0:20:00');
  });

  it('warns once at 15 minutes and again at 5, then says the time is up', () => {
    const h = harness();
    h.countdown.update(15 * MIN + 2_000);
    expect(h.warning.hidden).toBe(true);

    h.advance(2_000);
    expect(h.warning.hidden).toBe(false);
    expect(h.warningText.textContent).toBe('Quedan 15 minutos. Hacé commit de tus cambios.');
    expect(h.root.dataset).toMatchObject({ level: 'warn' });
    expect(h.warning.dataset).toMatchObject({ level: 'warn' });

    h.dismiss.dispatchEvent(new Event('click'));
    expect(h.warning.hidden).toBe(true);
    h.advance(60_000);
    expect(h.warning.hidden).toBe(true);

    h.advance(9 * MIN);
    expect(h.warning.hidden).toBe(false);
    expect(h.warningText.textContent).toBe('Quedan 5 minutos. Hacé commit de tus cambios.');
    expect(h.root.dataset).toMatchObject({ level: 'danger' });
    expect(h.warning.dataset).toMatchObject({ level: 'danger' });

    h.advance(5 * MIN);
    expect(h.time.textContent).toBe('Tiempo agotado');
    expect(h.root.dataset).toMatchObject({ level: 'over' });
    expect(h.warning.hidden).toBe(true);
  });

  it('opening with less than 5 minutes left warns about the 5 minute mark only', () => {
    const h = harness();
    h.countdown.update(3 * MIN);
    expect(h.warning.hidden).toBe(false);
    expect(h.warningText.textContent).toBe('Quedan 5 minutos. Hacé commit de tus cambios.');
  });

  it('warns again when a later deadline puts the time back above 15 minutes', () => {
    const h = harness();
    h.countdown.update(10 * MIN);
    h.dismiss.dispatchEvent(new Event('click'));
    h.countdown.update(40 * MIN);
    expect(h.warning.hidden).toBe(true);
    h.countdown.update(14 * MIN);
    expect(h.warning.hidden).toBe(false);
  });

  it('words the countdown and the open warning in the new language', () => {
    const h = harness();
    h.countdown.update(4 * MIN);
    setLocale('en');
    h.countdown.relabel();
    expect(h.label.textContent).toBe('Time left');
    expect(h.dismiss.textContent).toBe('Got it');
    expect(h.warningText.textContent).toBe('5 minutes left. Commit your changes.');
  });

  it('hides the time with the eye button and shows it again, keeping its place', () => {
    const h = harness();
    h.countdown.update(30 * MIN);
    expect(h.time.hidden).toBe(false);
    expect(h.hideIcon.hidden).toBe(false);
    expect(h.showIcon.hidden).toBe(true);
    expect(h.toggle.attributes.get('aria-label')).toBe('Ocultar el tiempo restante');
    expect(h.toggle.attributes.get('aria-pressed')).toBe('false');

    h.toggle.dispatchEvent(new Event('click'));
    expect(h.onConceal).toHaveBeenLastCalledWith(true);
    expect(h.root.hidden).toBe(false);
    expect(h.label.hidden).toBe(true);
    expect(h.time.hidden).toBe(true);
    expect(h.hideIcon.hidden).toBe(true);
    expect(h.showIcon.hidden).toBe(false);
    expect(h.toggle.attributes.get('aria-label')).toBe('Mostrar el tiempo restante');
    expect(h.toggle.attributes.get('aria-pressed')).toBe('true');
    expect(h.toggle.title).toBe('Mostrar el tiempo restante');

    h.toggle.dispatchEvent(new Event('click'));
    expect(h.onConceal).toHaveBeenLastCalledWith(false);
    expect(h.time.hidden).toBe(false);
  });

  it('follows the hidden state the owner sends, and still warns while hidden', () => {
    const h = harness();
    h.countdown.update(16 * MIN, true);
    expect(h.time.hidden).toBe(true);
    expect(h.root.dataset).toMatchObject({ concealed: 'true' });
    h.advance(2 * MIN);
    expect(h.warning.hidden).toBe(false);
    expect(h.warningText.textContent).toBe('Quedan 15 minutos. Hacé commit de tus cambios.');
    h.countdown.update(14 * MIN, false);
    expect(h.time.hidden).toBe(false);
    expect(h.onConceal).not.toHaveBeenCalled();
  });

  it('stops ticking when the deadline goes away and on dispose', () => {
    const h = harness();
    h.countdown.update(30 * MIN);
    expect(h.ticking()).toBe(true);
    h.countdown.update(undefined);
    expect(h.ticking()).toBe(false);
    expect(h.root.hidden).toBe(true);
    h.countdown.update(30 * MIN);
    h.countdown.dispose();
    expect(h.cancel).toHaveBeenCalledTimes(2);
  });

  it('past the deadline with late delivery shows the late label in warning level, without hours', () => {
    const h = harness();
    h.countdown.update(-1_000, false, true);
    expect(h.time.textContent).toBe('Entrega tardía');
    expect(h.time.textContent).not.toMatch(/\d/);
    expect(h.root.dataset).toMatchObject({ level: 'late' });
    expect(h.warning.hidden).toBe(true);
  });

  it('turns into the late label when the time runs out on an attempt that accepts late delivery', () => {
    const h = harness();
    h.countdown.update(2_000, false, true);
    expect(h.time.textContent).toBe('0:00:02');
    h.advance(2_000);
    expect(h.time.textContent).toBe('Entrega tardía');
    expect(h.root.dataset).toMatchObject({ level: 'late' });
  });

  it('past the deadline without late delivery still shows time over', () => {
    const h = harness();
    h.countdown.update(-1_000, false, false);
    expect(h.time.textContent).toBe('Tiempo agotado');
    expect(h.root.dataset).toMatchObject({ level: 'over' });
  });

  it('the 15 and 5 minute marks still warn before the deadline with late delivery', () => {
    const h = harness();
    h.countdown.update(4 * MIN, false, true);
    expect(h.warning.hidden).toBe(false);
    expect(h.warningText.textContent).toBe('Quedan 5 minutos. Hacé commit de tus cambios.');
  });

  it('words the late label in the new language', () => {
    const h = harness();
    h.countdown.update(-1_000, false, true);
    setLocale('en');
    h.countdown.relabel();
    expect(h.time.textContent).toBe('Late delivery');
  });
});
