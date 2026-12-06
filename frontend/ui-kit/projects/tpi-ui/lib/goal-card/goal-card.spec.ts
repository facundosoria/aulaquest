import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericGoalCard } from './goal-card';

describe('GenericGoalCard', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericGoalCard);
    fixture.componentRef.setInput('name', 'Sala de estudio del curso');
    fixture.componentRef.setInput('raised', 280);
    fixture.componentRef.setInput('target', 400);
    for (const [key, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(key, value);
    }
    fixture.detectChanges();
    return { fixture, root: fixture.nativeElement as HTMLElement };
  }
  const text = (root: HTMLElement) => root.textContent?.replace(/\s+/g, ' ') ?? '';

  it('shows the name, the reward, the amount and the progress text', () => {
    const { root } = setup({
      rewardLabel: 'Recompensa solo para quienes aportan · 12 participantes',
      progressLabel: '70% · Faltan 120 monedas',
    });
    expect(root.querySelector('h3')?.textContent?.trim()).toBe('Sala de estudio del curso');
    expect(text(root)).toContain('12 participantes');
    expect(text(root)).toContain('280 / 400');
    expect(text(root)).toContain('70% · Faltan 120 monedas');
    expect(text(root)).toContain('ABIERTA');
  });

  it('names the progress bar with the amounts', () => {
    const { root } = setup();
    const bar = root.querySelector('[aria-valuenow]') as HTMLElement;
    expect(bar.getAttribute('aria-label')).toBe('280 de 400 monedas');
    expect(bar.getAttribute('aria-valuenow')).toBe('280');
  });

  it('shows the contribution pill only when the student contributed', () => {
    expect(text(setup({ myContribution: 40 }).root)).toContain('Tu aporte: 40');
    expect(text(setup({ myContribution: 0 }).root)).not.toContain('Tu aporte');
    expect(text(setup().root)).not.toContain('Tu aporte');
  });

  it('uses the header colour of each status', () => {
    const tone = (status: string) => setup({ status }).root.querySelector('.art')?.className ?? '';
    expect(tone('open')).toContain('tone-success');
    expect(tone('reached')).toContain('tone-gold');
    expect(tone('missed')).toContain('tone-neutral');
  });

  it('shows the closing date instead of the countdown once closed', () => {
    const { root } = setup({ status: 'reached', endsAt: '2026-11-10T12:00:00' });
    expect(text(root)).toContain('Cerró 10/11');
    expect(text(root)).toContain('CUMPLIDA');
    expect(root.querySelector('generic-countdown-timer')).toBeNull();
  });

  it('shows the countdown while open', () => {
    const { root } = setup({ endsAt: new Date(Date.now() + 86_400_000) });
    expect(root.querySelector('generic-countdown-timer')).not.toBeNull();
  });

  it('keeps the other status texts when only one is overridden', () => {
    const { root } = setup({ labels: { statuses: { reached: 'REACHED' } } });
    expect(text(root)).toContain('ABIERTA');
  });

  it('hides the bar and clamps the amounts for an invalid target', () => {
    const { root } = setup({ raised: -5, target: 0 });
    expect(root.querySelector('generic-progress')).toBeNull();
    expect(text(root)).toContain('0 / 0');
  });

  it('shows no closing pill when a closed goal has no end date', () => {
    const { root } = setup({ status: 'missed' });
    expect(root.querySelector('.closed-on')).toBeNull();
  });

  it('treats an infinite target as invalid', () => {
    const { root } = setup({ target: Number.POSITIVE_INFINITY });
    expect(root.querySelector('generic-progress')).toBeNull();
    expect(text(root)).not.toContain('Infinity');
  });

  it('normalizes the contribution and hides an invalid one', () => {
    expect(text(setup({ myContribution: 40.5 }).root)).toContain('Tu aporte: 40');
    expect(text(setup({ myContribution: Number.POSITIVE_INFINITY }).root)).not.toContain(
      'Tu aporte',
    );
  });

  it('shows the line trophy emblem by default', () => {
    const { root } = setup();
    expect(root.querySelector('.goal-badge generic-icon')).not.toBeNull();
  });

  it('groups the digits of the amounts with the locale, also in the bar name', () => {
    const { root } = setup({ raised: 850000, target: 1200000, myContribution: 4000 });
    expect(text(root)).toContain('850.000 / 1.200.000');
    expect(text(root)).toContain('Tu aporte: 4.000');
    const bar = root.querySelector('[aria-valuenow]') as HTMLElement;
    expect(bar.getAttribute('aria-label')).toBe('850.000 de 1.200.000 monedas');
  });

  it('falls back to es-AR instead of throwing on an invalid locale', () => {
    const { root } = setup({ locale: 'es_AR', status: 'missed', endsAt: '2026-11-10T12:00:00' });
    expect(text(root)).toContain('Cerró 10/11');
  });
});
