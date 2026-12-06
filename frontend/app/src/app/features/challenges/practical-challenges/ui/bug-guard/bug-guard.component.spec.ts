import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { LaunchSoundsService } from '../../data-access/launch-sounds.service';
import { provideFakeI18n } from '../../../../../core/i18n/i18n-testing';

import { BugGuardComponent } from './bug-guard.component';

describe('BugGuardComponent', () => {
  let fixture: ComponentFixture<BugGuardComponent> | undefined;
  let sounds: { play: ReturnType<typeof vi.fn> };
  let cancelled: number[];

  beforeEach(() => {
    cancelled = [];
    vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue(
      {} as CanvasRenderingContext2D,
    );
    vi.stubGlobal(
      'requestAnimationFrame',
      vi.fn(() => 1),
    );
    vi.stubGlobal(
      'cancelAnimationFrame',
      vi.fn((frame: number) => cancelled.push(frame)),
    );
    sounds = { play: vi.fn() };
    TestBed.configureTestingModule({
      imports: [BugGuardComponent],
      providers: [provideFakeI18n(), { provide: LaunchSoundsService, useValue: sounds }],
    });
  });

  function host(): HTMLElement {
    if (fixture === undefined) {
      throw new Error('Fixture is not initialized');
    }
    return fixture.nativeElement as HTMLElement;
  }

  afterEach(() => {
    fixture?.destroy();
    fixture = undefined;
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  it('renders the game canvas with an accessible name', () => {
    fixture = TestBed.createComponent(BugGuardComponent);
    fixture.detectChanges();

    expect(host().querySelector('canvas')).toBeTruthy();
    expect(host().querySelector('button')).toBeTruthy();
  });

  it('fills its container when requested and keeps the default aspect ratio otherwise', () => {
    fixture = TestBed.createComponent(BugGuardComponent);
    fixture.detectChanges();
    const game = host().querySelector<HTMLElement>('.game');
    if (game === null) throw new Error('Game is not rendered');

    expect(game.style.aspectRatio).toBe('4 / 3');
    expect(game.classList.contains('fill')).toBe(false);

    fixture.componentRef.setInput('fill', true);
    fixture.detectChanges();
    expect(game.style.aspectRatio).toBe('');
    expect(game.classList.contains('fill')).toBe(true);
  });

  it('starts and focuses the game when Play is activated', () => {
    fixture = TestBed.createComponent(BugGuardComponent);
    fixture.detectChanges();
    const canvas = host().querySelector<HTMLCanvasElement>('canvas');
    if (canvas === null) {
      throw new Error('Game canvas is not rendered');
    }
    const focus = vi.spyOn(canvas, 'focus');

    const playButton = host().querySelector<HTMLButtonElement>('.overlay button');
    if (playButton === null) {
      throw new Error('Play button is not rendered');
    }
    playButton.click();
    fixture.detectChanges();

    expect(fixture.componentInstance.paused()).toBe(false);
    expect(focus).toHaveBeenCalled();
    expect(sounds.play).toHaveBeenCalledWith('start');
  });

  it('pauses with P and when the canvas loses focus', () => {
    fixture = TestBed.createComponent(BugGuardComponent);
    fixture.detectChanges();
    fixture.componentInstance.play();
    fixture.componentInstance.key(new KeyboardEvent('keydown', { key: 'p' }), true);
    expect(fixture.componentInstance.paused()).toBe(true);

    fixture.componentInstance.play();
    const canvas = host().querySelector<HTMLCanvasElement>('canvas');
    if (canvas === null) {
      throw new Error('Game canvas is not rendered');
    }
    canvas.dispatchEvent(new FocusEvent('blur'));
    fixture.detectChanges();
    expect(fixture.componentInstance.paused()).toBe(true);
  });

  it('pauses when the pause button receives focus before the click', () => {
    fixture = TestBed.createComponent(BugGuardComponent);
    fixture.detectChanges();
    fixture.componentInstance.play();
    fixture.detectChanges();
    const canvas = host().querySelector<HTMLCanvasElement>('canvas');
    const button = host().querySelector<HTMLButtonElement>('footer button');
    if (canvas === null || button === null) throw new Error('Game controls are not rendered');

    button.dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
    canvas.dispatchEvent(new FocusEvent('blur', { relatedTarget: button }));
    button.click();

    expect(fixture.componentInstance.paused()).toBe(true);
    expect(sounds.play).toHaveBeenLastCalledWith('tab');
  });

  it('keeps the canvas focused when the pause button is pressed with the mouse', () => {
    fixture = TestBed.createComponent(BugGuardComponent);
    fixture.detectChanges();
    const button = host().querySelector<HTMLButtonElement>('footer button');
    if (button === null) throw new Error('Pause button is not rendered');

    const event = new MouseEvent('mousedown', { bubbles: true, cancelable: true });
    button.dispatchEvent(event);

    expect(event.defaultPrevented).toBe(true);
  });

  it('plays game-over only when the last file is lost', () => {
    fixture = TestBed.createComponent(BugGuardComponent);
    fixture.detectChanges();
    const game = fixture.componentInstance as unknown as {
      files: boolean[];
      bugs: { x: number; y: number; target: number; speed: number }[];
      spawn: number;
      update: (dt: number, height: number) => void;
    };
    game.files = [true, true, false, false];
    game.spawn = 1;
    game.bugs = [{ x: 90, y: 400, target: 0, speed: 0 }];
    game.update(0, 450);
    expect(sounds.play).toHaveBeenLastCalledWith('file-lost');

    game.bugs = [{ x: 230, y: 400, target: 1, speed: 0 }];
    game.update(0, 450);
    expect(sounds.play).toHaveBeenLastCalledWith('game-over');
    expect(fixture.componentInstance.lost()).toBe(true);
  });

  it('cancels its animation frame on destroy', () => {
    fixture = TestBed.createComponent(BugGuardComponent);
    fixture.detectChanges();
    fixture.destroy();

    expect(cancelled).toContain(1);
    fixture = undefined;
  });

  describe('animation loop', () => {
    let queue: FrameRequestCallback[];

    function runFrame(time: number): void {
      const callbacks = queue;
      queue = [];
      callbacks.forEach(callback => callback(time));
    }

    beforeEach(() => {
      queue = [];
      // One mock per method of the context, created the first time it is read. The loop draws
      // hundreds of frames with dozens of calls each: a new mock for every read made the test
      // take seconds, and far more when the process had already registered many mocks.
      const context = new Proxy<Record<string, unknown>>(
        {},
        {
          get: (target, key: string) => {
            if (!(key in target)) target[key] = vi.fn();
            return target[key];
          },
          set: (target, key: string, value) => {
            target[key] = value;
            return true;
          },
        },
      );
      vi.mocked(HTMLCanvasElement.prototype.getContext).mockReturnValue(
        context as unknown as CanvasRenderingContext2D,
      );
      vi.stubGlobal(
        'requestAnimationFrame',
        // Only the game loop is queued; Angular schedules its own unrelated frames too.
        vi.fn((callback: FrameRequestCallback) =>
          callback.name === 'tick' ? queue.push(callback) : 0,
        ),
      );
    });

    it('draws one static frame and stops scheduling before the game starts', () => {
      fixture = TestBed.createComponent(BugGuardComponent);
      fixture.detectChanges();
      expect(queue).toHaveLength(1);

      for (let i = 1; i <= 5; i++) runFrame(i * 16);

      expect(queue).toHaveLength(0);
    });

    it('keeps scheduling while playing and stops after a last frame on pause', () => {
      fixture = TestBed.createComponent(BugGuardComponent);
      fixture.detectChanges();
      runFrame(16);
      fixture.componentInstance.play();
      expect(queue).toHaveLength(1);
      runFrame(32);
      runFrame(48);
      expect(queue).toHaveLength(1);

      fixture.componentInstance.pause();
      runFrame(64);

      expect(queue).toHaveLength(0);
    });

    it('does not duplicate frames when play is called twice', () => {
      fixture = TestBed.createComponent(BugGuardComponent);
      fixture.detectChanges();
      runFrame(16);
      fixture.componentInstance.play();
      fixture.componentInstance.play();

      expect(queue).toHaveLength(1);
    });

    it('stops the loop after the idle auto-pause', () => {
      fixture = TestBed.createComponent(BugGuardComponent);
      fixture.detectChanges();
      runFrame(16);
      fixture.componentInstance.play();
      for (let t = 1; t <= 400 && !fixture.componentInstance.paused(); t++) runFrame(t * 40);

      expect(fixture.componentInstance.paused()).toBe(true);
      expect(queue).toHaveLength(0);
    });

    it('pauses and stops the loop when the document becomes hidden', () => {
      fixture = TestBed.createComponent(BugGuardComponent);
      fixture.detectChanges();
      runFrame(16);
      fixture.componentInstance.play();
      vi.spyOn(document, 'hidden', 'get').mockReturnValue(true);
      document.dispatchEvent(new Event('visibilitychange'));
      runFrame(32);

      expect(fixture.componentInstance.paused()).toBe(true);
      expect(queue).toHaveLength(0);
    });

    it('resumes the loop when playing again after a pause', () => {
      fixture = TestBed.createComponent(BugGuardComponent);
      fixture.detectChanges();
      runFrame(16);
      fixture.componentInstance.play();
      fixture.componentInstance.pause();
      runFrame(32);
      expect(queue).toHaveLength(0);

      fixture.componentInstance.play();

      expect(queue).toHaveLength(1);
    });
  });
});
