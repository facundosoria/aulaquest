import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { STUDENT_PET_IDS } from '../../../../../core/roadmap/student-pet.contract';
import { ArcadeWalkwayComponent } from './arcade-walkway.component';
import { ArcadeZombieRescueComponent } from './arcade-zombie-rescue.component';
import {
  RESCUE_DURATION_MS,
  rescueAttachment,
  rescueFrame,
  rescueZombieFrame,
  zombieStride,
} from './zombie-rescue';

describe('Zombie rescue timeline', () => {
  it('synchronizes all four foot poses and body lift with distance traveled at any scale', () => {
    expect([0, 12, 24, 36, 48].map(distance => zombieStride(distance, 100).frame)).toEqual([
      0, 1, 2, 3, 0,
    ]);
    expect(zombieStride(0, 100).bounce).toBe(0);
    expect(zombieStride(12, 100).bounce).toBeGreaterThan(0);
    expect(zombieStride(24, 100).bounce).toBeCloseTo(0);
    expect(zombieStride(12, 100).frame).toBe(zombieStride(24, 200).frame);
    expect(zombieStride(24, 200).bounce).toBeCloseTo(zombieStride(12, 100).bounce * 2);
  });
  it('signals before arrival, lowers the rope before lifting, and leaves left after boarding', () => {
    expect(rescueFrame(0).beacon).toBe('01_active');
    expect(rescueFrame(250).beacon).toBe('02_transmitting');
    expect(rescueFrame(500).beacon).toBe('03_confirmed');
    expect(rescueFrame(1000).entrance).toBeGreaterThan(0);
    expect(rescueFrame(1000).rope).toBe(0);
    expect(rescueFrame(1800).rope).toBe(1);
    expect(rescueFrame(1800).lift).toBe(0);
    expect(rescueFrame(2200).lift).toBeGreaterThan(0);
    expect(rescueFrame(2700).lift).toBe(1);
    expect(rescueFrame(2700).departure).toBe(0);
    expect(rescueFrame(RESCUE_DURATION_MS).departure).toBe(1);
    expect(new Set([0, 125, 250].map(time => rescueFrame(time).rotor)).size).toBe(3);
  });

  it('gives every existing pet a configurable attachment without requesting humanoid sprites', () => {
    for (const kind of STUDENT_PET_IDS) {
      const attachment = rescueAttachment({ kind });
      expect(attachment.y).toBeGreaterThan(0);
      expect(attachment.y).toBeLessThanOrEqual(1);
      expect(['beam', 'hook']).toContain(attachment.mode);
    }
  });

  it('rushes the zombies in before the helicopter arrives and reaches only after the pet is lifted', () => {
    expect(rescueZombieFrame(450, 0).entrance).toBe(1);
    expect(rescueFrame(450).entrance).toBe(0);
    expect(rescueZombieFrame(1800, 0).animation).toBe('walk');
    expect(rescueZombieFrame(2350, 0).animation).toBe('reach');
    expect(rescueFrame(2350).lift).toBeGreaterThan(0.5);
    expect(rescueZombieFrame(2350, 2).animation).toBe('walk');
    expect(rescueZombieFrame(2550, 2).animation).toBe('reach');
    expect(new Set([0, 150, 300, 450].map(time => rescueZombieFrame(time, 0).frame)).size).toBe(4);
  });
});

describe('Zombie rescue submission integration', () => {
  let fixture: ComponentFixture<ArcadeWalkwayComponent>;
  let walkway: ArcadeWalkwayComponent;
  let frames: Map<number, FrameRequestCallback>;
  let sequence: number;
  const originalMatchMedia = window.matchMedia;

  beforeEach(() => {
    frames = new Map();
    sequence = 0;
    vi.stubGlobal('requestAnimationFrame', (callback: FrameRequestCallback): number => {
      frames.set(++sequence, callback);
      return sequence;
    });
    vi.stubGlobal('cancelAnimationFrame', (id: number): void => {
      frames.delete(id);
    });
    window.matchMedia = (query: string): MediaQueryList =>
      ({ matches: false, media: query }) as MediaQueryList;
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(ArcadeWalkwayComponent);
    fixture.componentRef.setInput('world', 'ZOMBIE');
    fixture.componentRef.setInput('pet', { kind: 'DRONE' });
    fixture.componentRef.setInput('questions', []);
    fixture.detectChanges();
    walkway = fixture.componentInstance;
    walkway.measure(1180, 774);
    walkway.playerX.set(walkway.doorX());
  });

  afterEach(() => {
    fixture.destroy();
    window.matchMedia = originalMatchMedia;
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  const confirm = (): ReturnType<typeof vi.fn> => {
    const exit = vi.fn();
    walkway.exit.subscribe(exit);
    walkway.confirmExit();
    fixture.componentRef.setInput('delivery', 'sending');
    fixture.detectChanges();
    return exit;
  };

  const acknowledge = (): void => {
    fixture.componentRef.setInput('submitted', true);
    fixture.componentRef.setInput('outcomes', {});
    // The page leaves the delivery before the tour back starts (showResultNow).
    fixture.componentRef.setInput('delivery', 'idle');
    fixture.detectChanges();
    fixture.detectChanges();
  };

  it('waits for successful submission, keeps correction waiting, and skips without resubmitting', () => {
    const exit = confirm();
    walkway.confirmExit();
    expect(exit).toHaveBeenCalledOnce();
    expect(walkway.rescueActive()).toBe(false);
    expect(walkway.closing()).toBe(true);
    acknowledge();
    expect(walkway.rescueActive()).toBe(true);
    expect(walkway.tourX()).toBeNull();
    expect(walkway.tourDone()).toBe(false);
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.rescue-skip button')).not.toBeNull();
    host.querySelector<HTMLButtonElement>('.rescue-skip button')!.click();
    fixture.detectChanges();
    expect(walkway.rescueActive()).toBe(false);
    expect(walkway.closing()).toBe(false);
    expect(walkway.playerGone()).toBe(true);
    expect(exit).toHaveBeenCalledOnce();
    expect(walkway.tourX() !== null || walkway.tourDone()).toBe(true);
  });

  it('restores controls without playing or extracting a pet when submission fails', () => {
    confirm();
    fixture.componentRef.setInput('delivery', 'idle');
    fixture.detectChanges();
    expect(walkway.rescueActive()).toBe(false);
    expect(walkway.rescuePending()).toBe(false);
    expect(walkway.closing()).toBe(false);
    expect(walkway.playerGone()).toBe(false);
  });

  it('restores controls after a synchronous failure that never rendered the sending state', () => {
    walkway.confirmExit();
    fixture.detectChanges();
    expect(walkway.rescuePending()).toBe(false);
    expect(walkway.closing()).toBe(false);
  });

  it('omits motion on successful submission when reduced motion is requested', () => {
    window.matchMedia = (query: string): MediaQueryList =>
      ({ matches: query === '(prefers-reduced-motion: reduce)' }) as MediaQueryList;
    const exit = confirm();
    acknowledge();
    expect(walkway.rescueActive()).toBe(false);
    expect(walkway.tourDone()).toBe(true);
    expect(walkway.closing()).toBe(false);
    expect(exit).toHaveBeenCalledOnce();
  });

  it('uses the original pet sprite, completes only once and releases its animation frame', () => {
    const exit = confirm();
    acknowledge();
    const rescue = fixture.debugElement.query(By.directive(ArcadeZombieRescueComponent))
      .componentInstance as ArcadeZombieRescueComponent;
    expect(rescue.sprite()).toEqual(walkway.spriteStyle(walkway.player().idle));
    const host = fixture.nativeElement as HTMLElement;
    const sprite = host.querySelector<HTMLElement>('app-arcade-zombie-rescue .rescued-pet .sprite');
    expect(sprite?.style.backgroundImage).toContain(walkway.player().idle.image);
    rescue.elapsed.set(RESCUE_DURATION_MS - 1);
    const callbacks = [...frames.values()];
    frames.clear();
    callbacks.forEach(callback => callback(performance.now() + 50));
    fixture.detectChanges();
    expect(walkway.rescueActive()).toBe(false);
    expect(exit).toHaveBeenCalledOnce();
    expect(host.querySelector('app-arcade-zombie-rescue .helicopter')).toBeNull();
  });

  it('caps asset pixel scale to the viewport while keeping integer pixels', () => {
    for (const width of [320, 640, 1180]) {
      walkway.measure(width, 774);
      expect(Number.isInteger(walkway.rescuePixel())).toBe(true);
      expect(walkway.rescuePixel() * 128).toBeLessThan(width);
    }
  });

  it('brings the whole group from offscreen left and stops them short of the pet', () => {
    confirm();
    acknowledge();
    const rescue = fixture.debugElement.query(By.directive(ArcadeZombieRescueComponent))
      .componentInstance as ArcadeZombieRescueComponent;
    expect(rescue.zombies()).toHaveLength(3);
    expect(rescue.zombies().every(zombie => zombie.left < -rescue.anchorScreenX())).toBe(true);
    expect(
      rescue.zombies().every(zombie => zombie.image.includes('/zombie-cop/zombie_walk_')),
    ).toBe(true);
    rescue.elapsed.set(450);
    expect(rescue.zombies()[0].left).toBeGreaterThan(-rescue.sceneWidth());
    expect(rescue.zombies()[0].left).toBeLessThan(0);
    rescue.elapsed.set(2700);
    expect(rescue.zombies().every(zombie => zombie.left < rescue.petOffset())).toBe(true);
    expect(
      rescue.zombies().every(zombie => zombie.image.includes('/zombie-cop/zombie_reach_')),
    ).toBe(true);
    expect(rescue.zombies().every(zombie => zombie.width / zombie.height === 64 / 80)).toBe(true);
    expect((rescue.zombies()[0].height * 53) / 80).toBeCloseTo(
      (((rescue.sceneHeight() * rescue.npcSize()) / 100) * 26) / 64,
    );
    expect(rescue.frame().lift).toBe(1);
  });

  it('still lifts a full size pet on a narrow screen instead of shrinking the pet to match the helicopter', () => {
    walkway.measure(320, 774);
    confirm();
    acknowledge();
    const rescue = fixture.debugElement.query(By.directive(ArcadeZombieRescueComponent))
      .componentInstance as ArcadeZombieRescueComponent;
    const size = (walkway.playerSize() * 774) / 100;
    expect(rescue.petSize()).toBeCloseTo(size);
    rescue.elapsed.set(2700);
    expect(rescue.lift()).toBeGreaterThan(0);
    expect(rescue.cabin() + rescue.pixel() * 52).toBeLessThan(774 * 0.83);
  });
});
