import { TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi, type Mock } from 'vitest';

import { DungeonShop3dService } from './dungeon-shop-3d.service';

interface ShopInternals {
  onKeyDown: (e: KeyboardEvent) => void;
  lastNearCounter: boolean;
  callbacks?: { onVendorClick?: () => void };
}

function keyDownOn(target: EventTarget | null): KeyboardEvent {
  return { key: 'e', target, preventDefault: vi.fn() } as unknown as KeyboardEvent;
}

// T-40.7 review: pressing E near the counter must not steal the activation of
// a focused control, even when the event target is nested content (an icon or
// a kbd hint) instead of the interactive element itself.
describe('DungeonShop3dService vendor key', () => {
  let shop: ShopInternals;
  let onVendorClick: Mock<() => void>;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [DungeonShop3dService] });
    onVendorClick = vi.fn<() => void>();
    shop = TestBed.inject(DungeonShop3dService) as unknown as ShopInternals;
    shop.callbacks = { onVendorClick };
    shop.lastNearCounter = true;
  });

  it('releases the WebGL context of the shop on destroy', () => {
    const renderer = {
      forceContextLoss: vi.fn(),
      dispose: vi.fn(),
    } as unknown as import('three').WebGLRenderer;
    (shop as unknown as { renderer: unknown }).renderer = renderer;

    TestBed.inject(DungeonShop3dService).destroy();

    expect(renderer.forceContextLoss).toHaveBeenCalledOnce();
    expect(renderer.dispose).toHaveBeenCalledOnce();
  });

  it('ignores E when the event target is nested inside a button', () => {
    const button = document.createElement('button');
    const icon = document.createElement('span');
    button.appendChild(icon);

    shop.onKeyDown(keyDownOn(icon));

    expect(onVendorClick).not.toHaveBeenCalled();
  });

  it('ignores E on links, form fields and role=button containers', () => {
    const link = document.createElement('a');
    const input = document.createElement('input');
    const panel = document.createElement('div');
    panel.setAttribute('role', 'button');
    const nested = document.createElement('kbd');
    panel.appendChild(nested);

    for (const target of [link, input, nested]) {
      shop.onKeyDown(keyDownOn(target));
    }

    expect(onVendorClick).not.toHaveBeenCalled();
  });

  it('still opens the vendor when E lands on plain scene content', () => {
    shop.onKeyDown(keyDownOn(document.createElement('div')));

    expect(onVendorClick).toHaveBeenCalledTimes(1);
  });

  it('does nothing when the avatar is away from the counter', () => {
    shop.lastNearCounter = false;

    shop.onKeyDown(keyDownOn(document.createElement('div')));

    expect(onVendorClick).not.toHaveBeenCalled();
  });
});
