import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericAuctionCard } from './auction-card';

const HOUR = 3_600_000;

describe('GenericAuctionCard', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericAuctionCard);
    fixture.componentRef.setInput('name', 'Escudo reforzado');
    for (const [key, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(key, value);
    }
    fixture.detectChanges();
    return { fixture, root: fixture.nativeElement as HTMLElement };
  }
  const text = (root: HTMLElement) => root.textContent?.replace(/\s+/g, ' ') ?? '';

  it('shows the name as a heading, the stage, the mode and the leading bid', () => {
    const { root } = setup({ kind: 'shield', stage: 'closing', leadingBid: 380 });
    expect(root.querySelector('h3')?.textContent?.trim()).toBe('Escudo reforzado');
    expect(text(root)).toContain('POR CERRAR');
    expect(text(root)).toContain('Puja visible');
    expect(root.querySelector('.amount')?.textContent).toContain('380');
  });

  it('colours the header by item kind', () => {
    expect(setup({ kind: 'shield' }).root.querySelector('.art')?.classList).toContain(
      'tone-primary',
    );
    expect(setup({ kind: 'xp-boost' }).root.querySelector('.art')?.classList).toContain(
      'tone-secondary',
    );
    expect(setup({ kind: 'heart' }).root.querySelector('.art')?.classList).toContain('tone-danger');
  });

  it('hides the leading bid in a blind auction and reads it as hidden', () => {
    const { root } = setup({ blind: true, leadingBid: 500, myBid: 150 });
    expect(text(root)).toContain('Ciega');
    expect(text(root)).toContain('Oculta');
    expect(root.querySelector('.tpi-sr-only')?.textContent).toBe('Oferta líder oculta');
    expect(text(root)).not.toContain('500');
    expect(text(root)).toContain('Tu oferta: 150');
  });

  it('shows «VA GANANDO» instead of the own bid when winning', () => {
    const { root } = setup({ myBid: 360, winning: true });
    expect(text(root)).toContain('VA GANANDO');
    expect(text(root)).not.toContain('Tu oferta');
  });

  it('computes the elapsed share of the auction from its dates', () => {
    const now = Date.now();
    const { root } = setup({
      startsAt: new Date(now - 3 * HOUR).toISOString(),
      endsAt: new Date(now + HOUR).toISOString(),
    });
    const bar = root.querySelector('[role="progressbar"], [aria-valuenow]') as HTMLElement;
    expect(Number(bar.getAttribute('aria-valuenow'))).toBe(75);
  });

  it('hides the time bar without dates', () => {
    const { root } = setup();
    expect(root.querySelector('generic-progress')).toBeNull();
  });

  it('shows the closing date and the closed badge once closed', () => {
    const { root } = setup({
      status: 'closed',
      startsAt: '2026-11-01T12:00:00',
      endsAt: '2026-11-10T12:00:00',
    });
    expect(text(root)).toContain('Cerró 10/11');
    expect(text(root)).toContain('CERRADA');
    expect(root.querySelector('generic-countdown-timer')).toBeNull();
    expect(root.querySelector('.art')?.classList).toContain('tone-neutral');
    expect(root.querySelector('generic-progress')).toBeNull();
  });

  it('stops the countdown when paused', () => {
    const { root } = setup({ status: 'paused', endsAt: new Date(Date.now() + HOUR) });
    expect(root.querySelector('generic-countdown-timer')).toBeNull();
    expect(text(root)).toContain('PAUSADA');
  });

  it('keeps the defaults when an override is null or the labels are null', () => {
    expect(text(setup({ labels: null }).root)).toContain('Puja visible');
    expect(text(setup({ labels: { visibleMode: null } }).root)).toContain('Puja visible');
  });

  it('keeps the other stage texts when only one is overridden', () => {
    const { root } = setup({ stage: 'running', labels: { stages: { closing: 'CLOSING' } } });
    expect(text(root)).toContain('EN CURSO');
  });

  it('shows no closing pill when a closed auction has no end date', () => {
    const { root } = setup({ status: 'closed' });
    expect(root.querySelector('.closed-on')).toBeNull();
  });

  it('keeps a stage default when its override is undefined', () => {
    const { root } = setup({ stage: 'running', labels: { stages: { running: undefined } } });
    expect(text(root)).toContain('EN CURSO');
  });

  it('normalizes the bids and keeps null as no value', () => {
    const { root } = setup({ leadingBid: 380.9, myBid: 150.7 });
    expect(root.querySelector('.amount')?.textContent).toContain('380');
    expect(text(root)).toContain('Tu oferta: 150');
    const invalid = setup({ leadingBid: Number.POSITIVE_INFINITY, myBid: Number.NaN }).root;
    expect(text(invalid)).toContain('Oculta');
    expect(text(invalid)).not.toContain('Tu oferta');
  });

  it('passes the tier to the item sprite', () => {
    const { fixture } = setup({ kind: 'shield', tier: 2 });
    const icon = fixture.debugElement.query(el => el.name === 'generic-item-icon');
    expect(icon.componentInstance.tier()).toBe(2);
  });

  it('hides the own bid pill for a 0 bid', () => {
    expect(text(setup({ myBid: 0 }).root)).not.toContain('Tu oferta');
  });

  it('shows no live pill once the auction is closed', () => {
    const { root } = setup({ status: 'closed', winning: true, myBid: 150 });
    expect(text(root)).not.toContain('VA GANANDO');
    expect(text(root)).not.toContain('Tu oferta');
  });

  it('groups the digits of the bids with the locale', () => {
    const { root } = setup({ leadingBid: 1200000, myBid: 15000 });
    expect(root.querySelector('.amount')?.textContent).toContain('1.200.000');
    expect(text(root)).toContain('Tu oferta: 15.000');
  });

  it('falls back to es-AR instead of throwing on an invalid locale', () => {
    const { root } = setup({ locale: 'es_AR', status: 'closed', endsAt: '2026-11-10T12:00:00' });
    expect(text(root)).toContain('Cerró 10/11');
  });

  it('shows the hidden bid with its own quieter style', () => {
    const { root } = setup({ blind: true });
    expect(root.querySelector('.hidden-bid')?.textContent?.trim()).toBe('Oculta');
  });
});
