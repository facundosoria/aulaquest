import { Component, WritableSignal, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { MarketItemCardComponent } from './market-item-card.component';

@Component({
  imports: [MarketItemCardComponent],
  template: `
    <app-market-item-card
      name="Escudo Arcano"
      typeLabel="Escudo"
      effect="Absorbe un fallo."
      kind="shield"
      [tone]="tone()"
      [density]="density()"
      [paused]="paused()"
      [statusLabel]="statusLabel()"
      [art3d]="art3d()"
      [interactive]="interactive()"
      statusTone="success"
    >
      <span badges class="extra">-20%</span>
      <p notes class="note">Quedan 4</p>
      <dl facts class="price"><dd>350</dd></dl>
      <button actions type="button">Comprar</button>
    </app-market-item-card>
  `,
})
class HostComponent {
  readonly tone = signal<'primary' | 'secondary' | 'gold' | 'danger'>('primary');
  readonly density = signal<'full' | 'compact'>('full');
  readonly paused = signal(false);
  readonly art3d = signal(false);
  readonly interactive = signal(true);
  readonly statusLabel = signal<string | null>('Activa');
}

describe('MarketItemCardComponent', () => {
  let fixture: ComponentFixture<HostComponent>;
  let root: HTMLElement;

  function render(patch: Partial<Record<keyof HostComponent, unknown>> = {}): void {
    fixture = TestBed.createComponent(HostComponent);
    for (const [name, value] of Object.entries(patch)) {
      (fixture.componentInstance[name as keyof HostComponent] as WritableSignal<unknown>).set(
        value,
      );
    }
    fixture.detectChanges();
    root = fixture.nativeElement as HTMLElement;
  }

  function host(): HTMLElement {
    return root.querySelector('app-market-item-card')!;
  }

  beforeEach(() =>
    TestBed.configureTestingModule({
      imports: [HostComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents(),
  );

  it('shows the category chip with its label', () => {
    render();

    expect(root.querySelector('.item-badges generic-badge')?.textContent?.trim()).toBe('Escudo');
  });

  it('says the status with its colour and text only, without an icon', () => {
    render();
    const status = root.querySelector('.item-status');

    expect(status?.textContent?.trim()).toBe('Activa');
    expect(status?.querySelector('generic-icon')).toBeNull();
  });

  it('draws no status when none is given', () => {
    render({ statusLabel: null });

    expect(root.querySelector('.item-status')).toBeNull();
  });

  it('keeps the icon in a small slot, never a full-height column', () => {
    render();
    const slot = root.querySelector('.item-icon');

    expect(slot?.querySelector('generic-item-icon')).not.toBeNull();
    expect(root.querySelector('.tpi-offer-art')).toBeNull();
    expect(root.querySelector('generic-offer-card')).toBeNull();
  });

  it('renders the name as a heading, titled with the whole name, and the effect', () => {
    render();
    const heading = root.querySelector('h3.item-name');

    expect(heading?.textContent?.trim()).toBe('Escudo Arcano');
    expect(heading?.getAttribute('title')).toBe('Escudo Arcano');
    expect(root.querySelector('.item-effect')?.textContent?.trim()).toBe('Absorbe un fallo.');
  });

  it('titles the effect with its whole text so a clamped line stays readable', () => {
    render();

    expect(root.querySelector('.item-effect')?.getAttribute('title')).toBe('Absorbe un fallo.');
  });

  it('projects badges, notes, facts and actions into their places', () => {
    render();

    expect(root.querySelector('.item-badges .extra')).not.toBeNull();
    expect(root.querySelector('.item-notes .note')).not.toBeNull();
    expect(root.querySelector('.item-foot .item-facts .price')).not.toBeNull();
    expect(root.querySelector('.item-foot .item-actions button')?.textContent).toContain('Comprar');
  });

  it('applies the density and tone classes', () => {
    render({ density: 'compact', tone: 'gold' });
    const item = root.querySelector('.item');

    expect(item?.classList).toContain('density-compact');
    expect(item?.classList).toContain('tone-gold');

    fixture.componentInstance.density.set('full');
    fixture.componentInstance.tone.set('danger');
    fixture.detectChanges();

    expect(item?.classList).toContain('density-full');
    expect(item?.classList).toContain('tone-danger');
  });

  it('draws the kit sprite by default and the 3D item when asked', () => {
    render();
    expect(root.querySelector('.item-icon app-item-icon-3d')).toBeNull();
    expect(root.querySelector('.item-icon generic-item-icon')).not.toBeNull();

    fixture.componentInstance.art3d.set(true);
    fixture.detectChanges();

    expect(root.querySelector('.item-icon app-item-icon-3d')).not.toBeNull();
  });

  it('sizes the icon up with its slot: 52 on the full card, 42 on the compact tile', () => {
    render();
    const size = (): string | null | undefined =>
      root.querySelector('.item-icon generic-item-icon svg')?.getAttribute('width');
    expect(size()).toBe('52');

    fixture.componentInstance.density.set('compact');
    fixture.detectChanges();

    expect(size()).toBe('42');
  });

  it('keeps the name in the header, beside the icon on the compact tile', () => {
    render({ density: 'compact' });

    expect(root.querySelector('.item-top > .item-name')).not.toBeNull();
  });

  it('marks a paused offer', () => {
    render({ paused: true });

    expect(root.querySelector('.item')?.classList).toContain('is-paused');
  });

  it('answers the pointer by default and stays still when it is not interactive', () => {
    render();
    expect(host().classList).not.toContain('is-static');

    render({ interactive: false });
    expect(host().classList).toContain('is-static');
  });
});
