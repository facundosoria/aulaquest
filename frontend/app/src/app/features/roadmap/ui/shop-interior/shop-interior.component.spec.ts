import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ShopInteriorComponent } from './shop-interior.component';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { AudioService } from '../../engine/audio.service';
import { AvatarModularService } from '../../engine/avatar-modular.service';
import { DungeonShop3dService } from '../../engine/dungeon-shop-3d.service';

@Component({
  standalone: true,
  imports: [ShopInteriorComponent],
  template: `
    <app-shop-interior (openMarket)="countOpen()" (closed)="countClosed()" />
  `,
})
class ShopInteriorHost {
  opened = 0;
  closed = 0;

  protected countOpen(): void {
    this.opened++;
  }

  protected countClosed(): void {
    this.closed++;
  }
}

describe('ShopInteriorComponent', () => {
  const shop3d = {
    init: vi.fn().mockResolvedValue(undefined),
    resize: vi.fn(),
    destroy: vi.fn(),
    triggerVendorReaction: vi.fn(),
  };
  const audio = { playClick: vi.fn(), playUnlock: vi.fn() };
  const avatarModular = { read: vi.fn(() => null), buildAvatar: vi.fn() };

  let fixture: ComponentFixture<ShopInteriorHost>;

  beforeEach(async () => {
    vi.clearAllMocks();
    await TestBed.configureTestingModule({
      imports: [ShopInteriorHost],
      providers: [
        { provide: DungeonShop3dService, useValue: shop3d },
        { provide: AudioService, useValue: audio },
        { provide: AvatarModularService, useValue: avatarModular },
        provideSpanishI18n(),
      ],
    }).compileComponents();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('renders the full-screen interior as a dialog without commerce (T-40.7)', () => {
    fixture = TestBed.createComponent(ShopInteriorHost);
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    const shop = root.querySelector('.shop')!;

    expect(shop).toBeTruthy();
    expect(shop.getAttribute('role')).toBe('dialog');
    expect(shop.getAttribute('aria-modal')).toBe('true');
    expect(shop.getAttribute('aria-label')).toBe('Bazar del Calabozo');
    expect(shop.querySelector('canvas.shop-canvas')).toBeTruthy();
    expect(root.querySelector('.shop-sign-title')?.textContent).toContain('Bazar del Calabozo');
    expect(root.querySelector('.veil')).toBeTruthy();
  });

  it('asks for the real Market screen from the banner and emits openMarket (T-40.7)', () => {
    fixture = TestBed.createComponent(ShopInteriorHost);
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    const cta = root.querySelector<HTMLElement>('.market-access-cta');

    expect(cta).toBeTruthy();
    // The Market screen is called Tienda in the interface.
    expect(cta!.textContent).toContain('Ir a la tienda');

    cta!.click();

    expect(fixture.componentInstance.opened).toBe(1);
    expect(fixture.componentInstance.closed).toBe(0);
  });

  it('exits the interior through SALIR and emits closed after the fade-out (T-40.7)', async () => {
    vi.useFakeTimers();
    fixture = TestBed.createComponent(ShopInteriorHost);
    fixture.detectChanges();

    const exit = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      '.shop-side button',
    );
    expect(exit).toBeTruthy();
    expect(exit!.textContent).toContain('SALIR');

    exit!.click();
    await vi.advanceTimersByTimeAsync(700);

    expect(fixture.componentInstance.closed).toBe(1);
    expect(fixture.componentInstance.opened).toBe(0);
    expect(shop3d.destroy).toHaveBeenCalled();
  });

  it('takes the focus on open and gives it back to the previous element on close', () => {
    const trigger = document.createElement('button');
    document.body.appendChild(trigger);
    trigger.focus();

    fixture = TestBed.createComponent(ShopInteriorHost);
    fixture.detectChanges();
    const shop = (fixture.nativeElement as HTMLElement).querySelector('.shop');
    expect(document.activeElement).toBe(shop);

    fixture.destroy();
    expect(document.activeElement).toBe(trigger);
    trigger.remove();
  });
});
