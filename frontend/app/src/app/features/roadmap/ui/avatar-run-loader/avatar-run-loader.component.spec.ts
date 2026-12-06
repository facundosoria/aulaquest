import { TestBed, type ComponentFixture } from '@angular/core/testing';
import * as THREE from 'three';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { AvatarModularService } from '../../engine/avatar-modular.service';
import {
  AVATAR_RUN_CLIPS_LOADER,
  AVATAR_RUN_RENDERER_FACTORY,
  AvatarRunLoaderComponent,
} from './avatar-run-loader.component';
import type { AvatarRunRenderer } from './avatar-run-loader.renderer';

interface Faked {
  readonly renderer: AvatarRunRenderer;
  readonly setAvatar: ReturnType<typeof vi.fn>;
  readonly draw: ReturnType<typeof vi.fn>;
  readonly dispose: ReturnType<typeof vi.fn>;
  readonly onContextLost: ReturnType<typeof vi.fn>;
  readonly setPace: ReturnType<typeof vi.fn>;
}

function fakeRenderer(): Faked {
  const setAvatar = vi.fn();
  const draw = vi.fn();
  const dispose = vi.fn();
  const onContextLost = vi.fn();
  const resize = vi.fn();
  const setPace = vi.fn();
  const renderer: AvatarRunRenderer = {
    setAvatar,
    draw,
    resize,
    setPace,
    onContextLost,
    dispose,
  };
  return { renderer, setAvatar, draw, dispose, onContextLost, setPace };
}

/** Dispatch a key the way a browser would: on the window, cancellable. */
function press(key: string, init: KeyboardEventInit = {}): KeyboardEvent {
  const event = new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true, ...init });
  window.dispatchEvent(event);
  return event;
}

/** jsdom ships no `matchMedia`: the component reads it with an optional call, so a stub is enough. */
function stubMatchMedia(matches: boolean): void {
  const list = {
    matches,
    media: '(prefers-reduced-motion: reduce)',
    onchange: null,
    addEventListener: () => undefined,
    removeEventListener: () => undefined,
    addListener: () => undefined,
    removeListener: () => undefined,
    dispatchEvent: () => false,
  } as unknown as MediaQueryList;
  Object.defineProperty(window, 'matchMedia', {
    configurable: true,
    writable: true,
    value: (): MediaQueryList => list,
  });
}

interface Mounted {
  readonly fixture: ComponentFixture<AvatarRunLoaderComponent>;
  readonly fake: Faked;
  readonly factory: ReturnType<typeof vi.fn>;
  readonly avatars: {
    read: () => { characterClass: string; pet: string } | null;
    buildAvatar: ReturnType<typeof vi.fn>;
  };
  readonly clips: ReturnType<typeof vi.fn>;
  readonly build: { body: THREE.Group; group: THREE.Group; detach: ReturnType<typeof vi.fn> };
}

function mount(
  options: { webgl?: boolean; config?: boolean; reducedMotion?: boolean } = {},
): Mounted {
  const fake = fakeRenderer();
  const factory = vi.fn().mockReturnValue(fake.renderer);
  const build = { body: new THREE.Group(), group: new THREE.Group(), detach: vi.fn() };
  const avatars = {
    read: (): { characterClass: string; pet: string } | null =>
      options.config === false ? null : { characterClass: 'Knight', pet: 'fox' },
    buildAvatar: vi.fn().mockResolvedValue(build),
  };
  const clips = vi
    .fn()
    .mockResolvedValue([
      new THREE.AnimationClip('Running_A', 1),
      new THREE.AnimationClip('Running_B', 1),
    ]);
  vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue(
    options.webgl === false ? null : ({} as never),
  );
  stubMatchMedia(options.reducedMotion ?? false);

  TestBed.configureTestingModule({
    providers: [
      provideSpanishI18n(),
      { provide: AVATAR_RUN_RENDERER_FACTORY, useValue: factory },
      { provide: AVATAR_RUN_CLIPS_LOADER, useValue: clips },
      { provide: AvatarModularService, useValue: avatars },
    ],
  });
  const fixture = TestBed.createComponent(AvatarRunLoaderComponent);
  return { fixture, fake, factory, avatars, clips, build };
}

/**
 * Lets the loader finish its (mocked) asynchronous start before the assertions. It is not
 * `whenStable()`: the promises of the component are not tasks of the Angular scheduler.
 */
async function start(fixture: ComponentFixture<AvatarRunLoaderComponent>): Promise<void> {
  fixture.detectChanges();
  const el = fixture.nativeElement as HTMLElement;
  await vi.waitFor(() => expect(el.querySelector('.message')).not.toBeNull());
  await Promise.resolve();
  fixture.detectChanges();
}

afterEach(() => {
  vi.restoreAllMocks();
  vi.useRealTimers();
});

describe('AvatarRunLoaderComponent', () => {
  it('shows the running avatar once the renderer and the clips are ready', async () => {
    const { fixture, fake, factory } = mount();
    fixture.detectChanges();
    await vi.waitFor(() => expect(fake.setAvatar).toHaveBeenCalled());
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(factory).toHaveBeenCalledTimes(1);
    expect(fake.setAvatar).toHaveBeenCalledWith(expect.any(THREE.Object3D), expect.any(Array));
    expect(el.querySelector('canvas')?.classList.contains('is-ready')).toBe(true);
    expect(el.querySelector('generic-spinner')).toBeNull();
    fixture.destroy();
  });

  it('announces the load with text, not with the decorative canvas', async () => {
    const { fixture } = mount();
    fixture.detectChanges();
    await start(fixture);

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('canvas')?.getAttribute('aria-hidden')).toBe('true');
    expect(el.querySelector('.message')?.textContent?.trim()).toBe('Cargando…');
    fixture.destroy();
  });

  it('keeps its card unless the host asks for it bare', () => {
    const { fixture } = mount({ webgl: false });
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.classList.contains('is-bare')).toBe(false);

    fixture.componentRef.setInput('bare', '');
    fixture.detectChanges();
    expect(el.classList.contains('is-bare')).toBe(true);
    fixture.destroy();
  });

  it('falls back to the kit spinner when the browser has no WebGL', () => {
    const { fixture, factory } = mount({ webgl: false });
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(factory).not.toHaveBeenCalled();
    expect(el.querySelector('generic-spinner')).not.toBeNull();
    expect(el.querySelector('canvas')?.classList.contains('is-ready')).toBe(false);
    fixture.destroy();
  });

  it('changes the copy instead of repeating it when the wait is long', () => {
    vi.useFakeTimers();
    const { fixture } = mount({ webgl: false });
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;

    vi.advanceTimersByTime(8000);
    fixture.detectChanges();

    expect(el.querySelector('.message')?.textContent?.trim()).toContain('Sigue cargando');
    fixture.destroy();
  });

  it('draws a still frame and runs no loop when the student asked for less motion', async () => {
    const { fixture, fake } = mount({ reducedMotion: true });
    fixture.detectChanges();
    await vi.waitFor(() => expect(fake.draw).toHaveBeenCalledTimes(1));
    fixture.detectChanges();

    expect(fake.setAvatar).toHaveBeenCalledTimes(1);
    fixture.destroy();
  });

  it('shows the student avatar without its pet and releases it when the screen closes', async () => {
    const { fixture, avatars, build } = mount();
    fixture.detectChanges();
    await vi.waitFor(() => expect(avatars.buildAvatar).toHaveBeenCalled());
    fixture.detectChanges();

    expect(avatars.buildAvatar).toHaveBeenCalledWith(
      expect.objectContaining({ characterClass: 'Knight', pet: 'none' }),
    );
    fixture.destroy();
    expect(build.detach).toHaveBeenCalled();
  });

  it('releases the WebGL context when the screen closes', async () => {
    const { fixture, fake } = mount();
    fixture.detectChanges();
    await vi.waitFor(() => expect(fake.setAvatar).toHaveBeenCalled());
    fixture.detectChanges();

    fixture.destroy();
    expect(fake.dispose).toHaveBeenCalled();
  });

  it('keeps the spinner instead of showing a T-pose when the clips cannot be read', async () => {
    const { fixture, fake, clips } = mount();
    clips.mockResolvedValue([]);
    fixture.detectChanges();
    await vi.waitFor(() => expect(fake.dispose).toHaveBeenCalledTimes(1));
    fixture.detectChanges();

    expect(fake.setAvatar).not.toHaveBeenCalled();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('generic-spinner')).not.toBeNull();
    expect(el.querySelector('canvas')?.classList.contains('is-ready')).toBe(false);
    fixture.destroy();
  });
});

describe('AvatarRunLoaderComponent sprint', () => {
  /** Waits until the avatar is on screen, which is when the mini-game takes the keys. */
  async function play(fixture: ComponentFixture<AvatarRunLoaderComponent>): Promise<HTMLElement> {
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    await vi.waitFor(() => expect(el.querySelector('.meter')).not.toBeNull());
    return el;
  }

  const filled = (el: HTMLElement): number => el.querySelectorAll('.chevron.is-on').length;

  it('only speeds up when the sides alternate', async () => {
    const { fixture } = mount();
    const el = await play(fixture);

    press('a');
    fixture.detectChanges();
    expect(filled(el)).toBe(1);

    press('a');
    fixture.detectChanges();
    expect(filled(el)).toBe(1);

    press('d');
    fixture.detectChanges();
    expect(filled(el)).toBe(2);
    fixture.destroy();
  });

  it('counts the arrows the same way as A and D', async () => {
    const { fixture } = mount();
    const el = await play(fixture);

    press('ArrowLeft');
    press('ArrowRight');
    fixture.detectChanges();

    expect(filled(el)).toBe(2);
    fixture.destroy();
  });

  it('ignores the auto-repeat of a held key, so holding it cannot build speed', async () => {
    const { fixture } = mount();
    const el = await play(fixture);

    press('a');
    const repeated = press('d', { repeat: true });
    fixture.detectChanges();

    expect(filled(el)).toBe(1);
    expect(repeated.defaultPrevented).toBe(false);
    fixture.destroy();
  });

  it('takes the step keys from the 3D world and leaves the rest alone', async () => {
    const { fixture } = mount();
    await play(fixture);

    expect(press('a').defaultPrevented).toBe(true);
    expect(press('ArrowRight').defaultPrevented).toBe(true);
    expect(press('q').defaultPrevented).toBe(false);
    expect(press('d', { ctrlKey: true }).defaultPrevented).toBe(false);
    fixture.destroy();
  });

  it('celebrates the full stride once', async () => {
    const { fixture } = mount();
    const el = await play(fixture);

    for (const key of ['a', 'd', 'a', 'd', 'a', 'd', 'a', 'd']) press(key);
    fixture.detectChanges();

    expect(filled(el)).toBe(4);
    expect(el.querySelector('.badge')?.textContent).toContain('A todo ritmo');
    fixture.destroy();
  });

  it('plays from the on-screen buttons too', async () => {
    const { fixture } = mount();
    const el = await play(fixture);
    const buttons = el.querySelectorAll<HTMLElement>('generic-button.step');
    expect(buttons).toHaveLength(2);

    buttons[0].click();
    buttons[1].click();
    fixture.detectChanges();

    expect(filled(el)).toBe(2);
    fixture.destroy();
  });

  it('does not offer the game when the student asked for less motion', async () => {
    const { fixture, fake } = mount({ reducedMotion: true });
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    await vi.waitFor(() =>
      expect(el.querySelector('canvas')?.classList.contains('is-ready')).toBe(true),
    );

    expect(el.querySelector('.meter')).toBeNull();
    expect(el.querySelectorAll('generic-button.step')).toHaveLength(0);

    press('a');
    fixture.detectChanges();
    expect(fake.setPace).not.toHaveBeenCalled();
    fixture.destroy();
  });

  it('stops listening to the keys once the screen is gone', async () => {
    const { fixture } = mount();
    await play(fixture);
    fixture.destroy();

    // The handler claims the keys of the sprint; gone with the component, they stay untouched.
    expect(press('a').defaultPrevented).toBe(false);
  });
});
