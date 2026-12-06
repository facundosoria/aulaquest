import { TestBed } from '@angular/core/testing';
import { Mock, vi } from 'vitest';

import { LoggerService } from '../../../logger/logger.service';
import type { PetVariant } from './help-mascot.catalog';
import {
  HELP_MASCOT_CLOCK,
  HELP_MASCOT_RENDERER_FACTORY,
  HelpMascotStage,
  RendererFactory,
  StageRequest,
} from './help-mascot-stage.service';
import type { ClipRole } from './help-mascot.pose';
import type { MascotRenderer } from './help-mascot.renderer';

interface FakeRenderer {
  readonly renderer: MascotRenderer;
  readonly setPet: Mock<MascotRenderer['setPet']>;
  readonly preload: Mock<MascotRenderer['preload']>;
  readonly draw: Mock<MascotRenderer['draw']>;
  readonly clear: Mock<MascotRenderer['clear']>;
  readonly dispose: Mock<MascotRenderer['dispose']>;
  /** Makes the renderer report that the browser took its WebGL context away. */
  readonly loseContext: () => void;
}

/** A renderer that records what it is asked to do, so the stage logic runs without WebGL. */
function fakeRenderer(
  roles: ReadonlySet<ClipRole> | null = new Set<ClipRole>(['idle']),
): FakeRenderer {
  const setPet = vi.fn<MascotRenderer['setPet']>(() => Promise.resolve(roles));
  const preload = vi.fn<MascotRenderer['preload']>(() => Promise.resolve());
  const draw = vi.fn<MascotRenderer['draw']>();
  const clear = vi.fn<MascotRenderer['clear']>();
  const dispose = vi.fn<MascotRenderer['dispose']>();
  const lostListeners: (() => void)[] = [];
  const renderer: MascotRenderer = {
    setPet,
    preload,
    unitsPerPixel: (height: number): number => 1.6 / height,
    draw,
    clear,
    onContextLost: (listener: () => void): void => {
      lostListeners.push(listener);
    },
    dispose,
  };
  const loseContext = (): void => lostListeners.forEach(listener => listener());
  return { renderer, setPet, preload, draw, clear, dispose, loseContext };
}

const AREA = { left: 100, top: 100, width: 112, height: 160 };
const ORIGIN = { left: 40, top: 160, width: 24, height: 24 } as DOMRect;

function request(kind: string, variant?: PetVariant): StageRequest {
  return { kind, variant, area: () => AREA, origin: () => ORIGIN };
}

function stageCanvas(): HTMLCanvasElement | null {
  return document.querySelector<HTMLCanvasElement>('canvas[aria-hidden="true"]');
}

describe('HelpMascotStage', () => {
  let clock = 10;
  let factory: Mock<RendererFactory>;
  let fake: FakeRenderer;

  function configure(renderer: FakeRenderer | 'fails'): void {
    clock = 10;
    if (renderer === 'fails') {
      factory = vi.fn<RendererFactory>(() => Promise.reject(new Error('no WebGL')));
    } else {
      fake = renderer;
      factory = vi.fn<RendererFactory>(() => Promise.resolve(renderer.renderer));
    }
    TestBed.configureTestingModule({
      providers: [
        { provide: HELP_MASCOT_CLOCK, useValue: (): number => clock },
        { provide: HELP_MASCOT_RENDERER_FACTORY, useValue: factory },
      ],
    });
  }

  function lastDraw(): Parameters<MascotRenderer['draw']> {
    const calls = fake.draw.mock.calls;
    return calls[calls.length - 1];
  }

  beforeEach(() => {
    // The frame loop is driven by hand with `advance`, never by real animation frames.
    vi.spyOn(window, 'requestAnimationFrame').mockReturnValue(1);
    vi.spyOn(window, 'cancelAnimationFrame').mockImplementation(() => undefined);
  });

  afterEach(() => {
    vi.restoreAllMocks();
    stageCanvas()?.remove();
  });

  it('is dormant: nothing is created until a mascot is shown', () => {
    configure(fakeRenderer());

    const stage = TestBed.inject(HelpMascotStage);

    expect(stage.active).toBe(false);
    expect(factory).not.toHaveBeenCalled();
    expect(stageCanvas()).toBeNull();
  });

  describe('preload', () => {
    it('gets the renderer and the model ready without showing anything', async () => {
      configure(fakeRenderer());
      const stage = TestBed.inject(HelpMascotStage);

      await stage.preload('fox');

      expect(factory).toHaveBeenCalledTimes(1);
      expect(fake.preload).toHaveBeenCalledTimes(1);
      expect(fake.preload.mock.calls[0][0].url).toBe('assets/harbor/mascotas/Fox.glb');
      expect(fake.setPet).not.toHaveBeenCalled();
      expect(stage.active).toBe(false);
      expect(stageCanvas()?.hidden).toBe(true);
    });

    it('lets the first show reuse the renderer it created, without creating another', async () => {
      configure(fakeRenderer());
      const stage = TestBed.inject(HelpMascotStage);

      await stage.preload('fox');
      await stage.show(request('fox'));

      expect(factory).toHaveBeenCalledTimes(1);
      expect(stage.active).toBe(true);
    });

    it('passes variant B for chicken and robot', async () => {
      configure(fakeRenderer());
      const stage = TestBed.inject(HelpMascotStage);

      await stage.preload('chicken', 'B');

      expect(fake.preload.mock.calls[0][0].variant).toBe('B');
    });

    it('does nothing for a pet outside the 20-pet catalog', async () => {
      configure(fakeRenderer());
      const stage = TestBed.inject(HelpMascotStage);

      await stage.preload('dog');

      expect(factory).not.toHaveBeenCalled();
      expect(stageCanvas()).toBeNull();
    });

    it('does not fail when the renderer cannot start: show then simply has no mascot', async () => {
      configure('fails');
      const stage = TestBed.inject(HelpMascotStage);

      // A rejection here would fail the test: preload must swallow the failure.
      await stage.preload('fox');
      await stage.show(request('fox'));

      expect(stage.active).toBe(false);
    });
  });

  it('shows nothing for a pet outside the 20-pet catalog, and does not fail', async () => {
    configure(fakeRenderer());
    const stage = TestBed.inject(HelpMascotStage);

    await stage.show(request('dog'));

    expect(stage.active).toBe(false);
    expect(factory).not.toHaveBeenCalled();
  });

  it('shows the procedural owl and passes variant B for chicken and robot', async () => {
    configure(fakeRenderer(new Set<ClipRole>()));
    const stage = TestBed.inject(HelpMascotStage);

    await stage.show(request('owl'));
    expect(fake.setPet.mock.calls[0][0]).toBe('owl');
    expect(fake.setPet.mock.calls[0][1].url).toBeNull();

    await stage.show(request('chicken', 'B'));
    expect(fake.setPet.mock.calls[1][1].url).toBe(
      'assets/harbor/cosmetics/mixed/chicken_plushie_B.gltf',
    );
    expect(fake.setPet.mock.calls[1][1].variant).toBe('B');
  });

  it('shows the mascot: starts the renderer once, loads the model and draws', async () => {
    configure(fakeRenderer());
    const stage = TestBed.inject(HelpMascotStage);

    await stage.show(request('fox'));
    clock = 10.2;
    stage.advance(clock);

    expect(stage.active).toBe(true);
    expect(factory).toHaveBeenCalledTimes(1);
    expect(fake.setPet.mock.calls[0][0]).toBe('fox');
    expect(fake.setPet.mock.calls[0][1].type).toBe('ground');
    expect(lastDraw()[0].visible).toBe(true);
    expect(stageCanvas()!.hidden).toBe(false);
    expect(stageCanvas()!.style.zIndex).toBe('99999');
    expect(document.body.lastElementChild).toBe(stageCanvas());
  });

  it('reuses the renderer for the next mascot', async () => {
    configure(fakeRenderer());
    const stage = TestBed.inject(HelpMascotStage);

    await stage.show(request('fox'));
    await stage.show(request('zombie'));

    expect(factory).toHaveBeenCalledTimes(1);
    expect(fake.setPet).toHaveBeenCalledTimes(2);
  });

  it('passes the greeting and the reactions to the renderer as clip requests', async () => {
    configure(fakeRenderer(new Set<ClipRole>(['idle', 'greet', 'hop', 'cheer'])));
    const stage = TestBed.inject(HelpMascotStage);
    // The robot hops and dances the standard way: its clips are asked for right away.
    await stage.show(request('robot'));
    clock = 10.1;
    stage.advance(clock);
    const greeting = lastDraw()[1];

    stage.hop();
    clock = 10.2;
    stage.advance(clock);
    const hop = lastDraw()[1];

    stage.cheer();
    clock = 10.3;
    stage.advance(clock);
    const cheer = lastDraw()[1];

    expect(greeting).toEqual([{ role: 'greet', cap: 1.8 }]);
    expect(hop).toEqual([{ role: 'hop', cap: 0.9 }]);
    expect(cheer).toEqual([{ role: 'cheer', cap: 1.5 }]);
  });

  it('turns the mascot towards the pop: away from the info button, on either side', async () => {
    configure(fakeRenderer());
    const stage = TestBed.inject(HelpMascotStage);
    // The button is left of the spot (ORIGIN at x 40, the spot at 100-212): the pop is right.
    await stage.show(request('robot'));
    clock = 10.7; // the entrance is over and it has not glanced around yet
    stage.advance(clock);
    const towardsTheRight = lastDraw()[0].yaw;

    const buttonOnTheRight = { left: 300, top: 160, width: 24, height: 24 } as DOMRect;
    clock = 20;
    await stage.show({ kind: 'robot', area: () => AREA, origin: () => buttonOnTheRight });
    clock = 20.7;
    stage.advance(clock);
    const towardsTheLeft = lastDraw()[0].yaw;

    expect(towardsTheRight).toBeGreaterThan(0.2);
    expect(towardsTheLeft).toBeLessThan(-0.2);
  });

  it('makes the mascot jump when the student clicks it', async () => {
    configure(fakeRenderer(new Set<ClipRole>(['idle', 'hop'])));
    const stage = TestBed.inject(HelpMascotStage);
    await stage.show(request('robot'));
    clock = 10.8; // the entrance is over
    stage.advance(clock);

    stage.poke();
    clock = 10.82;
    stage.advance(clock);

    expect(lastDraw()[1]).toEqual([{ role: 'hop', cap: 0.9 }]);
  });

  it('does nothing on a click when no mascot is on stage', () => {
    configure(fakeRenderer(new Set<ClipRole>(['idle', 'hop'])));
    const stage = TestBed.inject(HelpMascotStage);

    expect(() => stage.poke()).not.toThrow();
  });

  it('flies back to the button and leaves the stage empty', async () => {
    configure(fakeRenderer());
    const stage = TestBed.inject(HelpMascotStage);
    await stage.show(request('fox'));
    clock = 11;
    stage.advance(clock);

    await stage.hide();
    clock = 11.1;
    stage.advance(clock);
    expect(stage.active).toBe(true);
    clock = 11.5;
    stage.advance(clock);

    expect(stage.active).toBe(false);
    expect(fake.clear).toHaveBeenCalled();
    expect(stageCanvas()!.hidden).toBe(true);
  });

  it('clears the canvas, without failing, while the spot it stands on is not on screen', async () => {
    configure(fakeRenderer());
    const stage = TestBed.inject(HelpMascotStage);
    let onScreen = true;
    await stage.show({
      kind: 'fox',
      area: () => (onScreen ? AREA : null),
      origin: () => ORIGIN,
    });
    onScreen = false;
    clock = 10.5;

    stage.advance(clock);

    expect(fake.clear).toHaveBeenCalled();
  });

  it('keeps flying back to the button after the pop it stood beside is gone', async () => {
    configure(fakeRenderer());
    const stage = TestBed.inject(HelpMascotStage);
    let onScreen = true;
    await stage.show({ kind: 'fox', area: () => (onScreen ? AREA : null), origin: () => ORIGIN });
    clock = 11;
    stage.advance(clock);
    await stage.hide();
    onScreen = false; // the pop finished fading out
    fake.draw.mockClear();
    clock = 11.1;
    stage.advance(clock);

    expect(fake.draw).toHaveBeenCalledTimes(1);
    expect(lastDraw()[2]).toEqual(AREA);
  });

  it('shows no mascot when the renderer cannot start (no WebGL) and says so in the log', async () => {
    configure('fails');
    const warn = vi
      .spyOn(TestBed.inject(LoggerService), 'warn')
      .mockImplementation(() => undefined);
    const stage = TestBed.inject(HelpMascotStage);

    await stage.show(request('fox'));

    expect(stage.active).toBe(false);
    expect(warn).toHaveBeenCalledTimes(1);
  });

  it('shows no mascot when the model cannot be loaded (the assets are not there yet)', async () => {
    configure(fakeRenderer(null));
    const stage = TestBed.inject(HelpMascotStage);

    await stage.show(request('fox'));

    expect(stage.active).toBe(false);
  });

  it('a newer request wins over an older one whose model was still loading', async () => {
    configure(fakeRenderer());
    const stage = TestBed.inject(HelpMascotStage);
    let release: () => void = () => undefined;
    const gate = new Promise<void>(resolve => {
      release = resolve;
    });
    const roles = new Set<ClipRole>(['idle']);
    fake.setPet.mockImplementation(async (kind: string) => {
      if (kind === 'fox') await gate;
      return roles;
    });

    const slow = stage.show(request('fox'));
    await new Promise<void>(resolve => setTimeout(resolve, 0)); // the fox model is now loading
    await stage.show(request('zombie'));
    release();
    await slow;

    expect(fake.setPet.mock.calls.map(call => call[0])).toEqual(['fox', 'zombie']);
    expect(stage.active).toBe(true);
    // The fox arrived late: it must not have replaced the zombie or entered again.
    clock = 10.1;
    stage.advance(clock);
    expect(fake.draw).toHaveBeenCalledTimes(1);
  });

  describe('the canvas covers only where the mascot can be', () => {
    const SPOT = { left: 600, top: 300, width: 112, height: 160 };
    const BUTTON = {
      left: 520,
      top: 360,
      right: 544,
      bottom: 384,
      width: 24,
      height: 24,
    } as DOMRect;

    function ask(area = SPOT, origin: DOMRect | null = BUTTON): StageRequest {
      return { kind: 'fox', area: () => area, origin: () => origin };
    }

    function box(canvas: HTMLCanvasElement): {
      left: string;
      top: string;
      width: string;
      height: string;
    } {
      return {
        left: canvas.style.left,
        top: canvas.style.top,
        width: canvas.style.width,
        height: canvas.style.height,
      };
    }

    it('is the spot and the info button with some room around, not the whole window', async () => {
      configure(fakeRenderer());
      const stage = TestBed.inject(HelpMascotStage);

      await stage.show(ask());
      clock = 10.2;
      stage.advance(clock);

      // 0.8 of the stage height (128 px) around the button (left) and the spot (right).
      expect(box(stageCanvas()!)).toEqual({
        left: '392px',
        top: '172px',
        width: '448px',
        height: '416px',
      });
    });

    it('draws the spot relative to the canvas', async () => {
      configure(fakeRenderer());
      const stage = TestBed.inject(HelpMascotStage);

      await stage.show(ask());
      clock = 10.2;
      stage.advance(clock);

      expect(lastDraw()[2]).toEqual({ left: 208, top: 128, width: 112, height: 160 });
    });

    it('never goes out of the window', async () => {
      configure(fakeRenderer());
      const stage = TestBed.inject(HelpMascotStage);

      await stage.show(ask({ left: 10, top: 5, width: 112, height: 160 }, null));
      clock = 10.2;
      stage.advance(clock);

      const canvas = stageCanvas()!;
      expect(canvas.style.left).toBe('0px');
      expect(canvas.style.top).toBe('0px');
      expect(lastDraw()[2]).toEqual({ left: 10, top: 5, width: 112, height: 160 });

      await stage.show(ask({ left: 900, top: 700, width: 112, height: 160 }, null));
      clock = 10.4;
      stage.advance(clock);

      const right = parseFloat(canvas.style.left) + parseFloat(canvas.style.width);
      const bottom = parseFloat(canvas.style.top) + parseFloat(canvas.style.height);
      expect(right).toBeLessThanOrEqual(window.innerWidth);
      expect(bottom).toBeLessThanOrEqual(window.innerHeight);
    });

    it('follows the spot when the pop moves, and only touches its style when that changes', async () => {
      configure(fakeRenderer());
      const stage = TestBed.inject(HelpMascotStage);
      let spot = SPOT;
      await stage.show({ kind: 'fox', area: () => spot, origin: () => BUTTON });
      clock = 10.2;
      stage.advance(clock);
      const canvas = stageCanvas()!;
      const before = box(canvas);
      const setLeft = vi.spyOn(canvas.style, 'left', 'set');

      clock = 10.3;
      stage.advance(clock);
      expect(setLeft).not.toHaveBeenCalled();

      spot = { ...SPOT, left: SPOT.left + 40 };
      clock = 10.4;
      stage.advance(clock);

      expect(setLeft).toHaveBeenCalledTimes(1);
      expect(box(canvas).left).toBe(before.left);
      expect(box(canvas).width).toBe('488px');
    });
  });

  describe('when the browser takes the WebGL context away', () => {
    it('drops the mascot and the canvas, says so in the log, and keeps the stage usable', async () => {
      configure(fakeRenderer());
      const warn = vi.spyOn(TestBed.inject(LoggerService), 'warn');
      const stage = TestBed.inject(HelpMascotStage);
      await stage.show(request('fox'));
      clock = 10.2;
      stage.advance(clock);
      expect(stage.active).toBe(true);

      fake.loseContext();

      expect(stage.active).toBe(false);
      expect(stageCanvas()).toBeNull();
      expect(fake.dispose).toHaveBeenCalledTimes(1);
      expect(warn.mock.calls[0][0]).toContain('context was lost');
      // No frame is drawn on a dead context.
      fake.draw.mockClear();
      stage.advance(10.4);
      expect(fake.draw).not.toHaveBeenCalled();
    });

    it('starts again with a new renderer and canvas the next time a help opens', async () => {
      configure(fakeRenderer());
      const stage = TestBed.inject(HelpMascotStage);
      await stage.show(request('fox'));
      fake.loseContext();
      // The help of that moment closes: the stage has nothing to take down.
      await stage.hide();
      expect(stage.active).toBe(false);

      await stage.show(request('fox'));

      expect(factory).toHaveBeenCalledTimes(2);
      expect(stage.active).toBe(true);
      expect(stageCanvas()).not.toBeNull();
    });

    it('ignores a report from a renderer that is not the one in use any more', async () => {
      configure(fakeRenderer());
      const stage = TestBed.inject(HelpMascotStage);
      await stage.show(request('fox'));
      const late = fake.loseContext;
      TestBed.resetTestingModule();
      // A late report after the stage was released must not throw.
      expect(() => late()).not.toThrow();
    });
  });

  it('releases the renderer and the canvas when the app goes away', async () => {
    configure(fakeRenderer());
    const stage = TestBed.inject(HelpMascotStage);
    await stage.show(request('fox'));
    clock = 10.2;
    stage.advance(clock);
    expect(stageCanvas()).not.toBeNull();

    TestBed.resetTestingModule();

    expect(fake.dispose).toHaveBeenCalledTimes(1);
    expect(stageCanvas()).toBeNull();
    expect(stage.active).toBe(false);
  });
});
