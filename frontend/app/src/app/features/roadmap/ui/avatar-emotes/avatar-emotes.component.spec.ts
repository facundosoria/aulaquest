import { type ComponentFixture, TestBed } from '@angular/core/testing';
import { AnimationClip } from 'three';
import { describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { AVATAR_DANCES } from '../../../harbor/data-access/avatar-dances';
import { AVATAR_EMOTE_LOADER, AvatarEmotesComponent } from './avatar-emotes.component';

interface Harness {
  fixture: ComponentFixture<AvatarEmotesComponent>;
  root: HTMLElement;
  played: AnimationClip[];
  holds: boolean[];
  down: (key: string, code?: string) => KeyboardEvent;
  up: (key: string) => void;
  point: (clientX: number, clientY: number) => void;
}

function setup(loader: (id: string) => Promise<AnimationClip> = clip): Harness {
  TestBed.configureTestingModule({
    providers: [provideSpanishI18n(), { provide: AVATAR_EMOTE_LOADER, useValue: loader }],
  });
  const fixture = TestBed.createComponent(AvatarEmotesComponent);
  const played: AnimationClip[] = [];
  const holds: boolean[] = [];
  fixture.componentInstance.emote.subscribe(item => played.push(item));
  fixture.componentInstance.holding.subscribe(open => holds.push(open));
  fixture.detectChanges();
  const root = fixture.nativeElement as HTMLElement;
  const down = (
    key: string,
    code = key.length === 1 ? `Key${key.toUpperCase()}` : key,
  ): KeyboardEvent => {
    const event = new KeyboardEvent('keydown', { key, code, bubbles: true, cancelable: true });
    document.body.dispatchEvent(event);
    fixture.detectChanges();
    return event;
  };
  const up = (key: string): void => {
    document.body.dispatchEvent(new KeyboardEvent('keyup', { key, bubbles: true }));
    fixture.detectChanges();
  };
  const point = (clientX: number, clientY: number): void => {
    window.dispatchEvent(new PointerEvent('pointermove', { clientX, clientY, bubbles: true }));
    fixture.detectChanges();
  };
  return { fixture, root, played, holds, down, up, point };
}

function clip(): Promise<AnimationClip> {
  return Promise.resolve(new AnimationClip('x', 1, []));
}

const slices = (root: HTMLElement): string[] =>
  [...root.querySelectorAll<HTMLElement>('.slice')].map(slice => slice.dataset['emote']!);
const chosen = (root: HTMLElement): string | undefined =>
  root.querySelector<HTMLElement>('.slice.selected')?.dataset['emote'];

/** A wheel of 400 px with a hub of 100 px, both centred on (200, 200), as the layout would give. */
function placeHub(root: HTMLElement): void {
  root.querySelector('.wheel-hub')!.getBoundingClientRect = (): DOMRect =>
    ({ left: 150, top: 150, width: 100, height: 100 }) as DOMRect;
  root.querySelector('.wheel')!.getBoundingClientRect = (): DOMRect =>
    ({ left: 0, top: 0, width: 400, height: 400 }) as DOMRect;
}

describe('AvatarEmotesComponent', () => {
  it('opens a wheel of eight dances while B is held and holds the character still', () => {
    const { root, holds, down } = setup();
    expect(root.querySelector('.wheel')).toBeNull();
    expect(down('b').defaultPrevented).toBe(true);
    expect(slices(root)).toEqual(AVATAR_DANCES.slice(0, 8).map(dance => dance.id));
    expect(holds).toEqual([true]);
  });

  it('plays nothing when B is released over the centre', async () => {
    const { fixture, root, played, holds, down, up } = setup();
    down('b');
    up('b');
    await fixture.whenStable();
    expect(root.querySelector('.wheel')).toBeNull();
    expect(played).toEqual([]);
    expect(holds).toEqual([true, false]);
  });

  it('plays the dance under the mouse when B is released', async () => {
    const loader = vi.fn(clip);
    const { fixture, root, played, down, up, point } = setup(loader);
    down('b');
    placeHub(root);
    // Straight up is the first slice, to the right is the third, down the fifth.
    point(200, 20);
    expect(chosen(root)).toBe(AVATAR_DANCES[0].id);
    point(380, 200);
    expect(chosen(root)).toBe(AVATAR_DANCES[2].id);
    point(200, 380);
    expect(chosen(root)).toBe(AVATAR_DANCES[4].id);
    up('b');
    await fixture.whenStable();
    expect(loader).toHaveBeenLastCalledWith(AVATAR_DANCES[4].id);
    expect(played).toHaveLength(1);
  });

  it('treats the disc in the middle as none again after moving away', () => {
    const { root, down, point } = setup();
    down('b');
    placeHub(root);
    point(200, 20);
    point(205, 195);
    expect(chosen(root)).toBeUndefined();
    expect(root.querySelector('.hub-hint')).not.toBeNull();
  });

  it('cancels with Escape and does not play on the later release', async () => {
    const { fixture, root, played, holds, down, up, point } = setup();
    down('b');
    placeHub(root);
    point(200, 20);
    down('Escape');
    up('b');
    await fixture.whenStable();
    expect(root.querySelector('.wheel')).toBeNull();
    expect(played).toEqual([]);
    expect(holds).toEqual([true, false]);
  });

  it('picks with the number keys and the arrows, and the camera keys never see them', async () => {
    const { fixture, root, played, down, up } = setup();
    const seen = vi.fn();
    down('b');
    document.addEventListener('keydown', seen);
    down('3', 'Digit3');
    expect(chosen(root)).toBe(AVATAR_DANCES[2].id);
    down('ArrowRight');
    expect(chosen(root)).toBe(AVATAR_DANCES[3].id);
    expect(seen).not.toHaveBeenCalled();
    up('b');
    await fixture.whenStable();
    document.removeEventListener('keydown', seen);
    expect(played).toHaveLength(1);
  });

  it('turns the pages with Q and E and names the page', () => {
    const { root, down } = setup();
    down('b');
    down('e');
    expect(slices(root)).toEqual(AVATAR_DANCES.slice(8, 16).map(dance => dance.id));
    expect(root.querySelector('.hub-page')?.textContent).toContain('2');
    down('q');
    down('q');
    expect(slices(root)).toEqual(AVATAR_DANCES.slice(16).map(dance => dance.id));
  });

  it('says the chosen dance in a live region', () => {
    const { root, down } = setup();
    down('b');
    down('1', 'Digit1');
    expect(root.querySelector('[aria-live="polite"]')?.textContent).toContain('Belgrano');
    expect(root.querySelector('[role="listbox"]')?.getAttribute('aria-activedescendant')).toBe(
      `emote-option-${AVATAR_DANCES[0].id}`,
    );
  });

  it('follows the head of the character', () => {
    const { fixture, root, down } = setup();
    fixture.componentRef.setInput('anchor', () => ({ x: 240, y: 310 }));
    down('b');
    const wheel = root.querySelector<HTMLElement>('.wheel')!;
    expect(wheel.style.getPropertyValue('--wheel-x')).toBe('240px');
    expect(wheel.style.getPropertyValue('--wheel-y')).toBe('310px');
  });

  it('stays out of the way while typing, when the island is busy or a dialog is open', () => {
    const { fixture, root, down } = setup();
    const field = document.createElement('input');
    document.body.append(field);
    field.dispatchEvent(new KeyboardEvent('keydown', { key: 'b', bubbles: true }));
    field.remove();
    fixture.componentRef.setInput('suspended', true);
    down('b');
    fixture.componentRef.setInput('suspended', false);
    const dialog = document.createElement('div');
    dialog.setAttribute('role', 'dialog');
    document.body.append(dialog);
    down('b');
    dialog.remove();
    expect(root.querySelector('.wheel')).toBeNull();
  });

  it('opens a wheel that stays from the keyboard button and plays with Enter', async () => {
    const { fixture, root, played, holds, down } = setup();
    root.querySelector<HTMLElement>('button.emotes-toggle')!.click();
    fixture.detectChanges();
    expect(root.querySelector('.wheel')).not.toBeNull();
    down('ArrowLeft');
    expect(chosen(root)).toBe(AVATAR_DANCES[7].id);
    down('Enter');
    await fixture.whenStable();
    expect(root.querySelector('.wheel')).toBeNull();
    expect(played).toHaveLength(1);
    expect(holds).toEqual([true, false]);
  });

  it('opens by pressing the button and plays what is under the pointer on release', async () => {
    const { fixture, root, played, point } = setup();
    root
      .querySelector<HTMLElement>('button.emotes-toggle')!
      .dispatchEvent(new PointerEvent('pointerdown', { bubbles: true }));
    fixture.detectChanges();
    placeHub(root);
    point(200, 20);
    window.dispatchEvent(new PointerEvent('pointerup', { bubbles: true }));
    await fixture.whenStable();
    fixture.detectChanges();
    expect(root.querySelector('.wheel')).toBeNull();
    expect(played).toHaveLength(1);
  });

  describe('a plain click on the button', () => {
    const toggle = (root: HTMLElement): HTMLElement =>
      root.querySelector<HTMLElement>('button.emotes-toggle')!;
    const clickToggle = (harness: Harness): void => {
      const button = toggle(harness.root);
      button.dispatchEvent(
        new PointerEvent('pointerdown', { clientX: 20, clientY: 20, bubbles: true }),
      );
      harness.fixture.detectChanges();
      window.dispatchEvent(
        new PointerEvent('pointermove', { clientX: 22, clientY: 21, bubbles: true }),
      );
      button.dispatchEvent(
        new PointerEvent('pointerup', { clientX: 22, clientY: 21, bubbles: true }),
      );
      button.dispatchEvent(new MouseEvent('click', { detail: 1, bubbles: true }));
      harness.fixture.detectChanges();
    };

    it('leaves the wheel open, with nothing picked and the click help', () => {
      const harness = setup();
      clickToggle(harness);

      expect(harness.root.querySelector('.wheel')).not.toBeNull();
      expect(chosen(harness.root)).toBeUndefined();
      expect(harness.holds).toEqual([true]);
      expect(harness.root.querySelector('.emotes-help')?.textContent).toContain('hacé clic');
      expect(harness.root.querySelector('.hub-hint')?.textContent).toContain('Elegí un baile');
    });

    it('plays the slice clicked next, and the island never sees that click', async () => {
      const harness = setup();
      clickToggle(harness);
      placeHub(harness.root);
      const island = vi.fn();
      document.body.addEventListener('pointerdown', island);
      document.body.addEventListener('pointerup', island);

      document.body.dispatchEvent(
        new PointerEvent('pointerdown', { clientX: 200, clientY: 20, bubbles: true }),
      );
      document.body.dispatchEvent(
        new PointerEvent('pointerup', { clientX: 200, clientY: 20, bubbles: true }),
      );
      await harness.fixture.whenStable();
      harness.fixture.detectChanges();
      document.body.removeEventListener('pointerdown', island);
      document.body.removeEventListener('pointerup', island);

      expect(island).not.toHaveBeenCalled();
      expect(harness.played).toHaveLength(1);
      expect(harness.root.querySelector('.wheel')).toBeNull();
    });

    it('closes without playing on a second click on the button', async () => {
      const harness = setup();
      clickToggle(harness);
      placeHub(harness.root);
      // The button sits outside the wheel in the real layout.
      harness.root.querySelector('.wheel')!.getBoundingClientRect = (): DOMRect =>
        ({ left: 100, top: 100, width: 400, height: 400 }) as DOMRect;

      clickToggle(harness);
      await harness.fixture.whenStable();
      harness.fixture.detectChanges();

      expect(harness.root.querySelector('.wheel')).toBeNull();
      expect(harness.played).toEqual([]);
    });

    const pointer = (type: string, init: PointerEventInit): void => {
      document.body.dispatchEvent(new PointerEvent(type, { bubbles: true, ...init }));
    };

    it('closes on a click outside the wheel, without playing or moving the character', async () => {
      const harness = setup();
      clickToggle(harness);
      placeHub(harness.root);
      const island = vi.fn();
      document.body.addEventListener('pointerdown', island);
      document.body.addEventListener('pointerup', island);

      pointer('pointerdown', { clientX: 700, clientY: 20 });
      pointer('pointerup', { clientX: 700, clientY: 20 });
      await harness.fixture.whenStable();
      harness.fixture.detectChanges();
      document.body.removeEventListener('pointerdown', island);
      document.body.removeEventListener('pointerup', island);

      expect(island).not.toHaveBeenCalled();
      expect(harness.played).toEqual([]);
      expect(harness.root.querySelector('.wheel')).toBeNull();
    });

    it('cancels on a right click over a slice instead of playing it', async () => {
      const harness = setup();
      clickToggle(harness);
      placeHub(harness.root);
      const right = { clientX: 200, clientY: 20, button: 2, pointerType: 'mouse' };

      pointer('pointerdown', right);
      pointer('pointerup', right);
      await harness.fixture.whenStable();
      harness.fixture.detectChanges();

      expect(harness.played).toEqual([]);
      expect(harness.root.querySelector('.wheel')).toBeNull();
    });

    it('does not open with the right button', () => {
      const harness = setup();

      toggle(harness.root).dispatchEvent(
        new PointerEvent('pointerdown', { button: 2, pointerType: 'mouse', bubbles: true }),
      );
      harness.fixture.detectChanges();

      expect(harness.root.querySelector('.wheel')).toBeNull();
    });

    it('closes and lets the press through when a dialog opened over the wheel', () => {
      const harness = setup();
      clickToggle(harness);
      const dialog = document.createElement('div');
      dialog.setAttribute('role', 'dialog');
      document.body.append(dialog);
      const seen = vi.fn();
      dialog.addEventListener('pointerdown', seen);

      dialog.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true }));
      harness.fixture.detectChanges();
      dialog.remove();

      expect(seen).toHaveBeenCalledOnce();
      expect(harness.root.querySelector('.wheel')).toBeNull();
    });
  });

  it('reports a clip that could not load and plays nothing', async () => {
    const { fixture, root, played, down, up } = setup(() => Promise.reject(new Error('offline')));
    down('b');
    down('1', 'Digit1');
    up('b');
    await fixture.whenStable();
    fixture.detectChanges();
    expect(played).toEqual([]);
    expect(root.querySelector('[role="status"]')).not.toBeNull();
  });
});
