import { OverlayContainer } from '@angular/cdk/overlay';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { vi } from 'vitest';

import { AppearanceService, GenericPopover, GenericStatusIcon } from '@2026-p4-fe/ui';

import { provideFakeI18n } from '../../i18n/i18n-testing';
import type { Role } from '../../models/auth.model';
import { TokenStoreService } from '../../services/token-store.service';
import { HelpHintComponent } from './help-hint.component';
import {
  HELP_MASCOT_SOURCE,
  HelpMascot,
  HelpSources,
  HelpStepKeys,
  HelpTopic,
} from './help-hint.models';
import { HelpMascotStage } from './mascot/help-mascot-stage.service';
import { StaffHintComponent } from './staff-hint.component';

const DICTIONARY: Record<string, string> = {
  'core.helpHint.trigger': 'Ayuda: {{ topic }}',
  'core.helpHint.close': 'Cerrar la ayuda',
  'core.helpHint.previous': 'Anterior',
  'core.helpHint.next': 'Siguiente',
  'core.helpHint.step': 'Paso {{ current }} de {{ total }}',
  'test.coins.title': 'Monedas',
  'test.coins.s1': 'Primer paso.',
  'test.coins.s2': 'Segundo paso.',
  'test.coins.s3': 'Tercer paso.',
  'test.coins.staff': 'Resumen para staff.',
  'test.items.staff': 'Resumen de hasta {{ max }}.',
  'test.xp.title': 'XP',
  'test.xp.s1': 'Un solo paso.',
  'test.items.title': 'Hasta {{ max }} ítems',
  'test.items.s1': 'Se usan hasta {{ max }}.',
};

const COINS: HelpTopic = {
  id: 'coins',
  titleKey: 'test.coins.title',
  stepKeys: ['test.coins.s1', 'test.coins.s2', 'test.coins.s3'],
};

const COINS_WITH_SUMMARY: HelpTopic = { ...COINS, staffKey: 'test.coins.staff' };

const ITEMS: HelpTopic = {
  id: 'items',
  titleKey: 'test.items.title',
  stepKeys: ['test.items.s1'],
};

const XP: HelpTopic = {
  id: 'xp',
  titleKey: 'test.xp.title',
  stepKeys: ['test.xp.s1'],
};

describe('HelpHintComponent', () => {
  let fixture: ComponentFixture<HelpHintComponent>;
  const stage = {
    show: vi.fn<HelpMascotStage['show']>(() => Promise.resolve()),
    hide: vi.fn<HelpMascotStage['hide']>(() => Promise.resolve()),
    hop: vi.fn<HelpMascotStage['hop']>(),
    cheer: vi.fn<HelpMascotStage['cheer']>(),
    speak: vi.fn<HelpMascotStage['speak']>(),
    poke: vi.fn<HelpMascotStage['poke']>(),
    preload: vi.fn<HelpMascotStage['preload']>(() => Promise.resolve()),
    /** True while a mascot is on stage; a real stage stays inactive when it could not draw one. */
    active: true,
  };
  let loadSpy: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    vi.clearAllMocks();
    loadSpy = vi.fn();
    stage.active = true;
  });

  afterEach(() => vi.restoreAllMocks());

  function create(
    options: {
      topic?: HelpTopic;
      params?: Record<string, number>;
      mascot?: HelpMascot | null;
      /** Roles of the session; none by default, like a page with nobody signed in. */
      roles?: Role[];
    } = {},
  ): void {
    const { topic = COINS, params, mascot = null, roles = [] } = options;
    TestBed.configureTestingModule({
      providers: [
        provideFakeI18n(DICTIONARY),
        {
          provide: HELP_MASCOT_SOURCE,
          useValue: { mascot: signal(mascot), load: loadSpy },
        },
        { provide: HelpMascotStage, useValue: stage },
        { provide: TokenStoreService, useValue: { roles: signal(roles) } },
      ],
    });
    fixture = TestBed.createComponent(HelpHintComponent);
    fixture.componentRef.setInput('topic', topic);
    if (params) fixture.componentRef.setInput('params', params);
    fixture.detectChanges();
  }

  function trigger(): HTMLButtonElement | null {
    return (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      'button[aria-haspopup="dialog"]',
    );
  }

  function panel(): HTMLElement | null {
    return document.querySelector<HTMLElement>('[role="dialog"]');
  }

  function stepText(): string {
    return panel()?.querySelector('.step')?.textContent?.trim() ?? '';
  }

  /** What a screen reader gets from a button: its aria-label, or else its text. */
  function labelOf(button: HTMLButtonElement): string {
    return button.getAttribute('aria-label') ?? button.textContent?.trim() ?? '';
  }

  function buttonLabels(): string[] {
    return Array.from(panel()?.querySelectorAll<HTMLButtonElement>('button') ?? []).map(labelOf);
  }

  function arrow(label: string): HTMLButtonElement {
    return Array.from(panel()!.querySelectorAll<HTMLButtonElement>('.nav button')).find(
      candidate => labelOf(candidate) === label,
    )!;
  }

  async function settle(): Promise<void> {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  async function open(): Promise<void> {
    trigger()!.click();
    await settle();
  }

  async function press(key: string): Promise<void> {
    panel()!.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true }));
    await settle();
  }

  async function clickButton(label: string): Promise<void> {
    const button = Array.from(panel()!.querySelectorAll<HTMLButtonElement>('button')).find(
      candidate => labelOf(candidate) === label,
    );
    button!.click();
    await settle();
  }

  it('shows an info button named after the concept, with the help closed', () => {
    create();

    expect(trigger()!.getAttribute('aria-label')).toBe('Ayuda: Monedas');
    expect(trigger()!.getAttribute('aria-expanded')).toBe('false');
    expect(panel()).toBeNull();
  });

  it('fills the placeholders of the title and the steps with its params', async () => {
    create({ topic: ITEMS, params: { max: 4 } });

    await open();

    expect(trigger()!.getAttribute('aria-label')).toBe('Ayuda: Hasta 4 ítems');
    expect(stepText()).toBe('Se usan hasta 4.');
  });

  it('opens a dialog named after the concept with the first step', async () => {
    create();

    await open();

    expect(panel()!.getAttribute('aria-label')).toBe('Monedas');
    expect(stepText()).toBe('Primer paso.');
    expect(trigger()!.getAttribute('aria-expanded')).toBe('true');
  });

  it('announces the step to screen readers and has "Anterior" disabled on the first one', async () => {
    create();

    await open();

    expect(panel()!.querySelector('.tpi-sr-only')?.textContent?.trim()).toBe('Paso 1 de 3');
    expect(panel()!.querySelector('.live')?.getAttribute('aria-live')).toBe('polite');
    expect(panel()!.querySelector('.live')?.getAttribute('aria-atomic')).toBe('true');
    expect(buttonLabels()).toEqual(['Cerrar la ayuda', 'Anterior', 'Siguiente']);
    expect(arrow('Anterior').disabled).toBe(true);
    expect(arrow('Siguiente').disabled).toBe(false);
  });

  it('closes with a small cross and moves with two arrows, none of them with text', async () => {
    create();

    await open();

    for (const button of Array.from(panel()!.querySelectorAll('button'))) {
      expect(button.textContent?.trim()).toBe('');
      expect(button.querySelector('svg')).not.toBeNull();
    }
    expect(panel()!.querySelector('.head button')?.getAttribute('aria-label')).toBe(
      'Cerrar la ayuda',
    );
  });

  it('closes with the cross', async () => {
    create();
    await open();

    await clickButton('Cerrar la ayuda');

    expect(panel()).toBeNull();
  });

  it('keeps the focus inside the pop when it reaches the last step with the right arrow', async () => {
    create();
    await open();
    await clickButton('Siguiente');
    arrow('Siguiente').focus();

    await clickButton('Siguiente');

    expect(arrow('Siguiente').disabled).toBe(true);
    expect(labelOf(document.activeElement as HTMLButtonElement)).toBe('Anterior');
  });

  it('announces the number of the step together with its text, number first', async () => {
    create();
    await open();
    const live = (): string =>
      (panel()!.querySelector('.live')?.textContent ?? '').replace(/\s+/g, ' ').trim();
    expect(live()).toBe('Paso 1 de 3 Primer paso.');

    await clickButton('Siguiente');

    expect(live()).toBe('Paso 2 de 3 Segundo paso.');
  });

  it('keeps the height of the longest step with an invisible copy of every step', async () => {
    create();
    await open();

    const copies = Array.from(panel()!.querySelectorAll('.sizer .step-size'));

    expect(copies.map(copy => copy.textContent?.trim())).toEqual([
      'Primer paso.',
      'Segundo paso.',
      'Tercer paso.',
    ]);
    expect(panel()!.querySelector('.sizer')?.getAttribute('aria-hidden')).toBe('true');
    // The copies are not the text of the step: that one is only in the live region.
    expect(stepText()).toBe('Primer paso.');
  });

  it('goes forward and back with the buttons', async () => {
    create();
    await open();

    await clickButton('Siguiente');
    expect(stepText()).toBe('Segundo paso.');
    expect(buttonLabels()).toContain('Anterior');

    await clickButton('Anterior');
    expect(stepText()).toBe('Primer paso.');
  });

  it('keeps the focus inside the pop when it goes back to the first step', async () => {
    create();
    await open();
    await clickButton('Siguiente');
    const previous = Array.from(panel()!.querySelectorAll<HTMLButtonElement>('button')).find(
      candidate => labelOf(candidate) === 'Anterior',
    )!;
    previous.focus();

    previous.click();
    await settle();

    const focused = document.activeElement as HTMLButtonElement;
    expect(panel()!.contains(focused)).toBe(true);
    expect(labelOf(focused)).toBe('Siguiente');
    // And the keyboard still works from there.
    focused.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
    await settle();
    expect(stepText()).toBe('Segundo paso.');
  });

  it('goes forward with Enter and the right arrow, and back with the left arrow', async () => {
    create();
    await open();

    await press('Enter');
    expect(stepText()).toBe('Segundo paso.');

    await press('ArrowRight');
    expect(stepText()).toBe('Tercer paso.');

    await press('ArrowLeft');
    expect(stepText()).toBe('Segundo paso.');
  });

  it('disables the right arrow on the last step and closes with Enter', async () => {
    create();
    await open();
    await press('Enter');
    await press('Enter');

    expect(arrow('Siguiente').disabled).toBe(true);
    expect(arrow('Anterior').disabled).toBe(false);

    await press('Enter');

    expect(panel()).toBeNull();
  });

  it('does not close with the right arrow on the last step', async () => {
    create();
    await open();
    await press('ArrowRight');
    await press('ArrowRight');

    await press('ArrowRight');

    expect(stepText()).toBe('Tercer paso.');
    expect(panel()).not.toBeNull();
  });

  it('closes with Escape and starts again from the first step', async () => {
    create();
    await open();
    await press('Enter');

    await press('Escape');
    expect(panel()).toBeNull();

    await open();
    expect(stepText()).toBe('Primer paso.');
  });

  it('does not close a help opened again while the old one was still fading out', async () => {
    const finishers: (() => void)[] = [];
    const animate = vi.fn(() => ({
      finished: new Promise<void>(resolve => finishers.push(resolve)),
    }));
    create();
    await open();
    Object.defineProperty(panel()!, 'animate', { value: animate, configurable: true });

    await press('Escape'); // starts the fade-out of the first opening
    trigger()!.click(); // the button closes it for good...
    await settle();
    await open(); // ...and the student opens it again
    finishers[0](); // the old fade-out ends late
    await settle();

    expect(animate).toHaveBeenCalledTimes(1);
    expect(panel()).not.toBeNull();
    expect(trigger()!.getAttribute('aria-expanded')).toBe('true');
  });

  it('creates nothing of the pop while it is closed', () => {
    create();

    expect(panel()).toBeNull();
    expect((fixture.nativeElement as HTMLElement).querySelectorAll('.hint').length).toBe(0);
  });

  it('does not change the step while the pop is fading out', async () => {
    const animate = vi.fn(() => ({ finished: new Promise<void>(() => undefined) }));
    create();
    await open();
    Object.defineProperty(panel()!, 'animate', { value: animate, configurable: true });

    await press('Escape'); // starts the fade-out and it never ends in this test
    await press('ArrowRight');
    await clickButton('Siguiente');

    expect(stepText()).toBe('Primer paso.');
  });

  it('does not take the focus from another control when it goes back to the first step', async () => {
    create();
    await open();
    await clickButton('Siguiente');
    const close = Array.from(panel()!.querySelectorAll<HTMLButtonElement>('button')).find(
      candidate => labelOf(candidate) === 'Cerrar la ayuda',
    )!;
    close.focus();

    close.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowLeft', bubbles: true }));
    await settle();

    expect(stepText()).toBe('Primer paso.');
    expect(document.activeElement).toBe(close);
  });

  it('does not take the Escape of a page element that has the focus', async () => {
    create();
    await open();
    const field = document.createElement('input');
    document.body.appendChild(field);
    const reached = vi.fn();
    document.body.addEventListener('keydown', reached);

    field.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    await settle();
    document.body.removeEventListener('keydown', reached);
    field.remove();

    // The listener of the help did not stop it: the rest of the page hears it (the library closes the pop).
    expect(reached).toHaveBeenCalledTimes(1);
  });

  it('does not close on a pointerdown, only on the click (scrolling must not close it)', async () => {
    create();
    await open();

    document.body.dispatchEvent(new Event('pointerdown', { bubbles: true }));
    await settle();

    expect(panel()).not.toBeNull();
  });

  describe('clicks and Escape that belong to another overlay', () => {
    let other: HTMLElement;

    beforeEach(() => {
      create();
      other = document.createElement('div');
      TestBed.inject(OverlayContainer).getContainerElement().appendChild(other);
    });

    afterEach(() => other.remove());

    it('keeps the help open on a click inside another overlay', async () => {
      await open();

      other.dispatchEvent(new Event('click', { bubbles: true }));
      await settle();

      expect(panel()).not.toBeNull();
    });

    it('does not swallow the Escape of another overlay', async () => {
      await open();
      const reached = vi.fn();
      document.body.addEventListener('keydown', reached);

      other.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      document.body.removeEventListener('keydown', reached);

      // The overlay that owns that Escape still gets it: the help did not stop it.
      expect(reached).toHaveBeenCalledTimes(1);
    });

    it('still closes on a click on the page and on Escape from the page', async () => {
      await open();
      document.body.dispatchEvent(new Event('click', { bubbles: true }));
      await settle();
      expect(panel()).toBeNull();

      await open();
      document.body.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      await settle();
      expect(panel()).toBeNull();
    });
  });

  describe('listening to the document', () => {
    /** The events a spy was asked to listen to (or stop listening to) that matter here. */
    const kinds = (calls: readonly (readonly unknown[])[]): string[] =>
      calls.map(call => String(call[0])).filter(type => ['keydown', 'click'].includes(type));

    it('registers nothing while the help is closed', () => {
      const add = vi.spyOn(document, 'addEventListener');

      create();

      expect(kinds(add.mock.calls)).toEqual([]);
    });

    it('listens only while it is open and lets go when it closes', async () => {
      create();
      const add = vi.spyOn(document, 'addEventListener');
      const remove = vi.spyOn(document, 'removeEventListener');

      await open();
      expect(kinds(add.mock.calls).sort()).toEqual(['click', 'keydown', 'keydown']);

      await press('Escape');
      expect(kinds(remove.mock.calls).sort()).toEqual(['click', 'keydown', 'keydown']);
    });

    it('lets go when the hint is destroyed while the help is open', async () => {
      create();
      await open();

      fixture.destroy();
      await new Promise<void>(resolve => setTimeout(resolve, 0));

      expect(panel()).toBeNull();
      // The Escape of the rest of the application is no longer swallowed.
      const reached = vi.fn();
      document.body.addEventListener('keydown', reached);
      document.body.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      document.body.removeEventListener('keydown', reached);
      expect(reached).toHaveBeenCalledTimes(1);
    });
  });

  it('goes back to the first step when the topic changes with the help open', async () => {
    create();
    await open();
    await press('Enter');
    await press('Enter');
    expect(stepText()).toBe('Tercer paso.');

    fixture.componentRef.setInput('topic', XP);
    await settle();

    expect(stepText()).toBe('Un solo paso.');
    expect(panel()!.querySelector('.tpi-sr-only')?.textContent?.trim()).toBe('Paso 1 de 1');
  });

  it('opens towards the side it is asked for', () => {
    create();
    const popover = (): GenericPopover =>
      fixture.debugElement.query(By.directive(GenericPopover)).componentInstance as GenericPopover;
    expect(popover().placement()).toBe('right');

    fixture.componentRef.setInput('placement', 'left');
    fixture.detectChanges();

    expect(popover().placement()).toBe('left');
  });

  it('closes with the close button', async () => {
    create();
    await open();

    await clickButton('Cerrar la ayuda');

    expect(panel()).toBeNull();
  });

  it('works with a single step: no arrows nor dots, only the cross', async () => {
    create({ topic: XP });

    await open();

    expect(stepText()).toBe('Un solo paso.');
    expect(panel()!.querySelector('.foot')).toBeNull();
    expect(buttonLabels()).toEqual(['Cerrar la ayuda']);
  });

  it('closes a single step help with Enter', async () => {
    create({ topic: XP });
    await open();

    await press('Enter');

    expect(panel()).toBeNull();
  });

  describe('mascot', () => {
    function gapOfPopover(): number {
      const popover = fixture.debugElement.query(By.directive(GenericPopover));
      return (popover.componentInstance as GenericPopover).gap();
    }

    it('asks for the mascot as soon as the help is shown, so it is ready on the first open', async () => {
      create({ mascot: { kind: 'chicken', variant: 'B' } });
      // Asked before opening: the source asks the server only once however many helps call it.
      expect(loadSpy).toHaveBeenCalled();
      expect(stage.show).not.toHaveBeenCalled();

      await open();

      expect(stage.show).toHaveBeenCalledTimes(1);
      expect(stage.show.mock.calls[0][0].kind).toBe('chicken');
      expect(stage.show.mock.calls[0][0].variant).toBe('B');
    });

    it('switches the 3D mascot on stage when the equipped pet changes', async () => {
      const mascotSignal = signal<HelpMascot | null>({ kind: 'ghost' });
      TestBed.configureTestingModule({
        providers: [
          provideFakeI18n(DICTIONARY),
          {
            provide: HELP_MASCOT_SOURCE,
            useValue: { mascot: mascotSignal, load: loadSpy },
          },
          { provide: HelpMascotStage, useValue: stage },
        ],
      });
      fixture = TestBed.createComponent(HelpHintComponent);
      fixture.componentRef.setInput('topic', COINS);
      fixture.detectChanges();

      await open();
      expect(stage.show).toHaveBeenCalledTimes(1);
      expect(stage.show.mock.calls[0][0].kind).toBe('ghost');

      mascotSignal.set({ kind: 'fox' });
      await settle();

      expect(stage.show).toHaveBeenCalledTimes(2);
      expect(stage.show.mock.calls[1][0].kind).toBe('fox');
    });

    it('leaves room for it between the button and the pop', () => {
      create({ mascot: { kind: 'fox' } });

      expect(gapOfPopover()).toBe(160);
    });

    describe('distance between the button and the pop', () => {
      const original = window.innerWidth;
      afterEach(() =>
        Object.defineProperty(window, 'innerWidth', { value: original, configurable: true }),
      );

      function screenOf(width: number): void {
        Object.defineProperty(window, 'innerWidth', { value: width, configurable: true });
      }

      function buttonAt(left: number, right: number): void {
        vi.spyOn(trigger()!, 'getBoundingClientRect').mockReturnValue({
          left,
          right,
          x: left,
          y: 0,
          top: 0,
          bottom: 24,
          width: right - left,
          height: 24,
          toJSON: () => ({}),
        });
      }

      it('keeps the room of the mascot when the pop opens beside the button', async () => {
        screenOf(1024);
        create({ mascot: { kind: 'fox' } });
        buttonAt(100, 124);

        await open();

        expect(gapOfPopover()).toBe(160);
      });

      it('keeps it when only the other side has room, because the pop flips to it', async () => {
        screenOf(1024);
        create({ mascot: { kind: 'fox' } });
        buttonAt(900, 924);

        await open();

        expect(gapOfPopover()).toBe(160);
      });

      it('does not push the pop away when there is no room on either side: it goes above or below', async () => {
        screenOf(600);
        create({ mascot: { kind: 'fox' } });
        buttonAt(200, 224);

        await open();

        expect(gapOfPopover()).toBe(8);
        expect(stage.show).not.toHaveBeenCalled();
      });

      it('does not push the pop away when the screen is too narrow for the mascot', async () => {
        screenOf(500);
        create({ mascot: { kind: 'fox' } });

        await open();

        expect(gapOfPopover()).toBe(8);
      });

      it('does not push the pop away when it is asked above or below the button', async () => {
        for (const placement of ['top', 'bottom'] as const) {
          TestBed.resetTestingModule();
          create({ mascot: { kind: 'fox' } });
          fixture.componentRef.setInput('placement', placement);
          fixture.detectChanges();

          await open();

          expect(gapOfPopover()).toBe(8);
          await press('Escape');
        }
      });

      it('asks again when the window changes size while the help is open', async () => {
        screenOf(1024);
        create({ mascot: { kind: 'fox' } });
        buttonAt(100, 124);
        await open();
        expect(gapOfPopover()).toBe(160);

        screenOf(500);
        window.dispatchEvent(new Event('resize'));
        await settle();

        expect(gapOfPopover()).toBe(8);
      });
    });

    describe('appearance', () => {
      afterEach(() => TestBed.inject(AppearanceService).set('arcade'));

      it('does not bring it in the sober appearance, nor leave room for it', async () => {
        create({ mascot: { kind: 'fox' } });
        TestBed.inject(AppearanceService).set('sober');
        fixture.detectChanges();

        expect(gapOfPopover()).toBe(8);
        await open();

        expect(stage.show).not.toHaveBeenCalled();
      });

      it('brings it in again when the appearance goes back to arcade', async () => {
        create({ mascot: { kind: 'fox' } });
        TestBed.inject(AppearanceService).set('sober');
        await open();
        expect(stage.show).not.toHaveBeenCalled();

        TestBed.inject(AppearanceService).set('arcade');
        await settle();

        expect(stage.show).toHaveBeenCalledTimes(1);
      });

      it('takes it down when the appearance changes to sober with the help open', async () => {
        create({ mascot: { kind: 'fox' } });
        await open();
        expect(stage.show).toHaveBeenCalledTimes(1);

        TestBed.inject(AppearanceService).set('sober');
        await settle();

        expect(stage.hide).toHaveBeenCalledTimes(1);
      });
    });

    it('takes it down when the help closes', async () => {
      create({ mascot: { kind: 'fox' } });
      await open();

      await press('Escape');

      expect(stage.hide).toHaveBeenCalledTimes(1);
    });

    it('asks nothing of the stage when no mascot could be drawn', async () => {
      create({ mascot: { kind: 'fox' } });
      await open();
      stage.active = false;
      stage.speak.mockClear();

      await press('Enter');
      await press('Enter');

      expect(stage.hop).not.toHaveBeenCalled();
      expect(stage.cheer).not.toHaveBeenCalled();
      expect(stage.speak).not.toHaveBeenCalled();
    });

    it('hops when the step changes and cheers on the last one', async () => {
      create({ mascot: { kind: 'fox' } });
      await open();

      await press('Enter');
      expect(stage.hop).toHaveBeenCalledTimes(1);
      expect(stage.cheer).not.toHaveBeenCalled();

      await press('Enter');
      expect(stage.cheer).toHaveBeenCalledTimes(1);
    });

    it('talks for about as long as the step takes to read', async () => {
      create({ mascot: { kind: 'fox' } });
      await open();
      await press('Enter');

      const calls = stage.speak.mock.calls;
      const seconds = calls[calls.length - 1][0];

      expect(seconds).toBeGreaterThanOrEqual(0.8);
      expect(seconds).toBeLessThanOrEqual(2.4);
    });

    describe('early load', () => {
      const glyph = (): HTMLElement =>
        (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('.glyph')!;

      afterEach(() => {
        Reflect.deleteProperty(window, 'requestIdleCallback');
        Reflect.deleteProperty(window, 'cancelIdleCallback');
      });

      it('loads the mascot when the pointer reaches the "i"', () => {
        create({ mascot: { kind: 'fox' } });

        glyph().dispatchEvent(new Event('pointerenter'));

        expect(stage.preload).toHaveBeenCalledTimes(1);
        expect(stage.preload).toHaveBeenCalledWith('fox', undefined);
      });

      it('loads the mascot when the "i" gets the focus', () => {
        create({ mascot: { kind: 'chicken', variant: 'B' } });

        glyph().dispatchEvent(new FocusEvent('focusin', { bubbles: true }));

        expect(stage.preload).toHaveBeenCalledWith('chicken', 'B');
      });

      it('asks the stage once, however many times the pointer or the focus come', () => {
        create({ mascot: { kind: 'fox' } });

        glyph().dispatchEvent(new Event('pointerenter'));
        glyph().dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
        glyph().dispatchEvent(new Event('pointerenter'));

        expect(stage.preload).toHaveBeenCalledTimes(1);
      });

      it('loads it by itself when the browser is idle, before anyone touches the "i"', () => {
        Object.defineProperty(window, 'requestIdleCallback', {
          configurable: true,
          value: (callback: () => void): number => {
            callback();
            return 1;
          },
        });
        Object.defineProperty(window, 'cancelIdleCallback', {
          configurable: true,
          value: (): void => undefined,
        });

        create({ mascot: { kind: 'fox' } });

        expect(stage.preload).toHaveBeenCalledWith('fox', undefined);
      });

      it('loads nothing when there is no pet', () => {
        create({ mascot: null });

        glyph().dispatchEvent(new Event('pointerenter'));
        glyph().dispatchEvent(new FocusEvent('focusin', { bubbles: true }));

        expect(stage.preload).not.toHaveBeenCalled();
      });

      it('loads nothing when there is no room beside the pop for the mascot', () => {
        const original = window.innerWidth;
        Object.defineProperty(window, 'innerWidth', { value: 400, configurable: true });
        try {
          create({ mascot: { kind: 'fox' } });

          glyph().dispatchEvent(new Event('pointerenter'));

          expect(stage.preload).not.toHaveBeenCalled();
        } finally {
          Object.defineProperty(window, 'innerWidth', { value: original, configurable: true });
        }
      });
    });

    describe('where it stands', () => {
      const rect = (left: number, width: number): DOMRect =>
        ({ left, right: left + width, top: 200, width, height: 180, bottom: 380 }) as DOMRect;

      async function areaWith(button: DOMRect, pop: DOMRect): Promise<unknown> {
        create({ mascot: { kind: 'fox' } });
        await open();
        vi.spyOn(trigger()!, 'getBoundingClientRect').mockReturnValue(button);
        vi.spyOn(panel()!, 'getBoundingClientRect').mockReturnValue(pop);
        return stage.show.mock.calls[0][0].area();
      }

      it('stands between the button and the pop when the pop opens to the right', async () => {
        // The column is 152 wide (92-244): the mascot takes 92-204, and 204-244 is left free.
        expect(await areaWith(rect(100, 24), rect(244, 360))).toEqual({
          left: 92,
          top: 180,
          width: 112,
          height: 220,
        });
      });

      it('stands between them too when the pop flips to the left of the button', async () => {
        // The column is 580-732: the free strip is next to the pop, so the mascot starts at 620.
        expect(await areaWith(rect(700, 24), rect(220, 360))).toEqual({
          left: 620,
          top: 180,
          width: 112,
          height: 220,
        });
      });

      it('leaves a free strip between the mascot and the pop on either side', async () => {
        const right = (await areaWith(rect(100, 24), rect(244, 360))) as {
          left: number;
          width: number;
        };

        expect(244 - (right.left + right.width)).toBe(40);
      });

      it('keeps its height with a tall pop, centred on it', async () => {
        const tall = { ...rect(244, 360), top: 100, height: 400, bottom: 500 } as DOMRect;

        const area = (await areaWith(rect(100, 24), tall)) as { top: number; height: number };

        expect(area.height).toBe(220);
        expect(area.top).toBe(190);
      });

      it('keeps the same height with a short pop, centred on it', async () => {
        const short = { ...rect(244, 360), top: 100, height: 240, bottom: 340 } as DOMRect;

        const area = (await areaWith(rect(100, 24), short)) as { top: number; height: number };

        expect(area.height).toBe(220);
        expect(area.top).toBe(110);
      });

      it('does not leave the screen when the pop is at the very top', async () => {
        const atTop = { ...rect(244, 360), top: 0, height: 100, bottom: 100 } as DOMRect;

        const area = (await areaWith(rect(100, 24), atTop)) as { top: number; height: number };

        expect(area.top).toBe(0);
        expect(area.height).toBe(220);
      });

      it('has no place when the pop opens above or below the button', async () => {
        expect(await areaWith(rect(300, 24), rect(200, 360))).toBeNull();
      });

      it('has no place when the column would fall outside the screen', async () => {
        expect(await areaWith(rect(0, 24), rect(100, 360))).toBeNull();
      });
    });

    describe('a click on the mascot', () => {
      const box = (left: number, width: number): DOMRect =>
        ({ left, right: left + width, top: 200, width, height: 180, bottom: 380 }) as DOMRect;

      /** Opens the help with the pop to the right of the button: the mascot stands at x 92-204. */
      async function openBesideTheButton(mascot: HelpMascot | null): Promise<void> {
        create({ mascot });
        await open();
        vi.spyOn(trigger()!, 'getBoundingClientRect').mockReturnValue(box(100, 24));
        vi.spyOn(panel()!, 'getBoundingClientRect').mockReturnValue(box(244, 360));
      }

      async function clickAt(x: number, y: number): Promise<void> {
        document.body.dispatchEvent(
          new MouseEvent('click', { bubbles: true, clientX: x, clientY: y }),
        );
        await settle();
      }

      it('makes it jump, and the help stays open', async () => {
        await openBesideTheButton({ kind: 'fox' });

        await clickAt(180, 250);

        expect(stage.poke).toHaveBeenCalledTimes(1);
        expect(panel()).not.toBeNull();
      });

      it('does not reach the control that is under it, nor follow its link', async () => {
        await openBesideTheButton({ kind: 'fox' });
        const under = document.createElement('a');
        under.href = '#under-the-mascot';
        const reached = vi.fn();
        under.addEventListener('click', reached);
        document.body.appendChild(under);
        const click = new MouseEvent('click', {
          bubbles: true,
          cancelable: true,
          clientX: 180,
          clientY: 250,
        });

        under.dispatchEvent(click);
        await settle();

        expect(reached).not.toHaveBeenCalled();
        expect(click.defaultPrevented).toBe(true);
        expect(stage.poke).toHaveBeenCalledTimes(1);
        under.remove();
      });

      it('with no mascot drawn (no WebGL, a model that did not load, a lost context), that column is page: the click closes the help and reaches what is under it', async () => {
        await openBesideTheButton({ kind: 'fox' });
        stage.active = false;
        const under = document.createElement('a');
        under.href = '#under-the-mascot';
        const reached = vi.fn((event: Event) => event.preventDefault());
        under.addEventListener('click', reached);
        document.body.appendChild(under);

        under.dispatchEvent(
          new MouseEvent('click', { bubbles: true, cancelable: true, clientX: 180, clientY: 250 }),
        );
        await settle();

        expect(reached).toHaveBeenCalledTimes(1);
        expect(stage.poke).not.toHaveBeenCalled();
        expect(panel()).toBeNull();
        under.remove();
      });

      it('a click beside it, on the page, still closes the help', async () => {
        await openBesideTheButton({ kind: 'fox' });

        await clickAt(80, 250);

        expect(stage.poke).not.toHaveBeenCalled();
        expect(panel()).toBeNull();
      });

      it('with no mascot on stage, that spot is just page: a click there closes the help', async () => {
        await openBesideTheButton(null);

        await clickAt(180, 250);

        expect(stage.poke).not.toHaveBeenCalled();
        expect(panel()).toBeNull();
      });
    });

    it('takes it down when the window gets too narrow and brings it back once when wide', async () => {
      const original = window.innerWidth;
      const resizeTo = async (width: number): Promise<void> => {
        Object.defineProperty(window, 'innerWidth', { value: width, configurable: true });
        window.dispatchEvent(new Event('resize'));
        await settle();
      };
      create({ mascot: { kind: 'fox' } });
      try {
        await open();
        expect(stage.show).toHaveBeenCalledTimes(1);

        await resizeTo(400);
        expect(stage.hide).toHaveBeenCalledTimes(1);

        await resizeTo(1024);
        expect(stage.show).toHaveBeenCalledTimes(2);
        await resizeTo(1100);
        expect(stage.show).toHaveBeenCalledTimes(2);
      } finally {
        Object.defineProperty(window, 'innerWidth', { value: original, configurable: true });
      }
    });

    it('shows no mascot for a legacy pet outside the 20-pet catalog', async () => {
      create({ mascot: { kind: 'dog' } });

      await open();

      expect(stage.show).not.toHaveBeenCalled();
      expect(gapOfPopover()).toBe(8);
      expect(stepText()).toBe('Primer paso.');
    });

    it('does not touch the stage at all while there is no mascot', async () => {
      create();

      await open();
      await press('Enter');
      await press('Escape');

      expect(stage.show).not.toHaveBeenCalled();
      expect(stage.hop).not.toHaveBeenCalled();
      expect(stage.hide).not.toHaveBeenCalled();
    });
  });

  it('only allows one to three steps and at least one source (compile-time rules)', () => {
    const topicWith = (stepKeys: HelpStepKeys): HelpTopic => ({
      id: 'a',
      titleKey: 'k',
      stepKeys,
    });

    // @ts-expect-error four steps are no longer a brief help
    const tooLong = topicWith(['1', '2', '3', '4']);
    const valid = topicWith(['1', '2', '3']);
    // @ts-expect-error a list of sources without any source must not compile
    const noSource: HelpSources = [];

    expect([tooLong.id, valid.id, noSource.length]).toEqual(['a', 'a', 0]);
  });
  it('draws the icon at 12 px by default and bigger when asked, inside the same touch target', () => {
    create();
    const icon = (): GenericStatusIcon =>
      fixture.debugElement.query(By.directive(GenericStatusIcon))
        .componentInstance as GenericStatusIcon;
    const glyph = (): HTMLElement => trigger()!.querySelector<HTMLElement>('.glyph')!;
    expect(icon().size()).toBe(12);
    expect(['1.5rem', '24px']).toContain(getComputedStyle(glyph()).minWidth);
    expect(['1.5rem', '24px']).toContain(getComputedStyle(glyph()).minHeight);

    fixture.componentRef.setInput('iconSize', 20);
    fixture.detectChanges();

    expect(icon().size()).toBe(20);
    // The glyph wraps the icon and keeps the 24 x 24 px minimum target (help-hint.component.css).
    expect(glyph().querySelector('generic-status-icon')).not.toBeNull();
    expect(['1.5rem', '24px']).toContain(getComputedStyle(glyph()).minWidth);
    expect(['1.5rem', '24px']).toContain(getComputedStyle(glyph()).minHeight);
  });

  describe('alignment of the pop', () => {
    function popover(): GenericPopover {
      return fixture.debugElement.query(By.directive(GenericPopover))
        .componentInstance as GenericPopover;
    }

    function placeButtonAt(top: number): void {
      vi.spyOn(trigger()!, 'getBoundingClientRect').mockReturnValue({
        top,
        bottom: top + 24,
        left: 100,
        right: 124,
        width: 24,
        height: 24,
        x: 100,
        y: top,
        toJSON: () => ({}),
      });
    }

    it('grows downwards from a button in the upper part of the window', () => {
      create();
      placeButtonAt(window.innerHeight * 0.2);

      trigger()!.dispatchEvent(new Event('focusin', { bubbles: true }));
      fixture.detectChanges();

      expect(popover().alignment()).toBe('start');
    });

    it('grows upwards from a button in the lower part, so it does not flip above it', () => {
      create();
      placeButtonAt(window.innerHeight * 0.9);

      trigger()!.dispatchEvent(new Event('focusin', { bubbles: true }));
      fixture.detectChanges();

      expect(popover().alignment()).toBe('end');
    });

    it('measures again each time, because the button moves when the page scrolls', () => {
      create();
      placeButtonAt(window.innerHeight * 0.2);
      trigger()!.dispatchEvent(new Event('focusin', { bubbles: true }));
      fixture.detectChanges();
      expect(popover().alignment()).toBe('start');

      placeButtonAt(window.innerHeight * 0.8);
      // pointerenter does not bubble: in a browser it reaches the host when the pointer enters it.
      (fixture.nativeElement as HTMLElement).dispatchEvent(new Event('pointerenter'));
      fixture.detectChanges();

      expect(popover().alignment()).toBe('end');
    });

    it('respects an alignment asked for by the screen', () => {
      create();
      fixture.componentRef.setInput('alignment', 'center');
      placeButtonAt(window.innerHeight * 0.9);

      trigger()!.dispatchEvent(new Event('focusin', { bubbles: true }));
      fixture.detectChanges();

      expect(popover().alignment()).toBe('center');
    });
  });

  describe('by role', () => {
    function staffHint(): HTMLElement | null {
      return (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('app-staff-hint');
    }

    const staffCases: Role[][] = [['PROFESSOR'], ['GESTOR'], ['ADMIN'], ['STUDENT', 'PROFESSOR']];
    for (const roles of staffCases) {
      it(`shows the quiet tooltip, not the step-by-step help, to ${roles.join(' + ')}`, () => {
        create({ roles });

        expect(staffHint()).not.toBeNull();
        expect(trigger()).toBeNull();
        expect(fixture.debugElement.query(By.directive(GenericPopover))).toBeNull();
      });
    }

    const studentCases: Role[][] = [['STUDENT'], []];
    for (const roles of studentCases) {
      it(`keeps the step-by-step help, with its mascot button, for ${roles.join(' + ') || 'nobody signed in'}`, () => {
        create({ roles });

        expect(staffHint()).toBeNull();
        expect(trigger()).not.toBeNull();
      });
    }

    it('gives the tooltip every step joined in one text, and the usual button name', () => {
      create({ roles: ['PROFESSOR'], topic: COINS });
      const staff = fixture.debugElement.query(By.directive(StaffHintComponent))
        .componentInstance as StaffHintComponent;

      expect(staff.text()).toBe('Primer paso. Segundo paso. Tercer paso.');
      expect(staff.label()).toBe('Ayuda: Monedas');
    });

    it('keeps a topic of one step as it is', () => {
      create({ roles: ['PROFESSOR'], topic: XP });
      const staff = fixture.debugElement.query(By.directive(StaffHintComponent))
        .componentInstance as StaffHintComponent;

      expect(staff.text()).toBe('Un solo paso.');
    });

    it('opens the tooltip of staff on the side the screen asked for', () => {
      create({ roles: ['PROFESSOR'], topic: COINS });
      const staff = fixture.debugElement.query(By.directive(StaffHintComponent))
        .componentInstance as StaffHintComponent;
      expect(staff.position()).toBe('right');

      fixture.componentRef.setInput('placement', 'left');
      fixture.detectChanges();

      expect(staff.position()).toBe('left');
    });

    it('gives staff the short text of the topic when it has one, instead of the steps', () => {
      create({ roles: ['PROFESSOR'], topic: COINS_WITH_SUMMARY });
      const staff = fixture.debugElement.query(By.directive(StaffHintComponent))
        .componentInstance as StaffHintComponent;

      expect(staff.text()).toBe('Resumen para staff.');
    });

    it('fills the params of the short text for staff', () => {
      create({
        roles: ['ADMIN'],
        topic: { ...ITEMS, staffKey: 'test.items.staff' },
        params: { max: 3 },
      });
      const staff = fixture.debugElement.query(By.directive(StaffHintComponent))
        .componentInstance as StaffHintComponent;

      expect(staff.text()).toBe('Resumen de hasta 3.');
    });

    it('ignores the short text for a student, who still goes through the steps', async () => {
      create({ roles: ['STUDENT'], topic: COINS_WITH_SUMMARY });
      await open();

      expect(staffHint()).toBeNull();
      expect(stepText()).toBe('Primer paso.');
    });

    it('follows the params of the topic in the tooltip text', () => {
      create({ roles: ['ADMIN'], topic: ITEMS, params: { max: 3 } });
      const staff = fixture.debugElement.query(By.directive(StaffHintComponent))
        .componentInstance as StaffHintComponent;

      expect(staff.text()).toBe('Se usan hasta 3.');
    });

    it('passes the icon size on, so staff and student see the same "i"', () => {
      create({ roles: ['PROFESSOR'] });
      fixture.componentRef.setInput('iconSize', 20);
      fixture.detectChanges();
      const staff = fixture.debugElement.query(By.directive(StaffHintComponent))
        .componentInstance as StaffHintComponent;

      expect(staff.iconSize()).toBe(20);
    });

    it('does not ask for a mascot or put one on stage for staff', () => {
      create({ roles: ['PROFESSOR'], mascot: { kind: 'fox' } });

      expect(stage.show).not.toHaveBeenCalled();
    });
  });
});
