import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { STUDENT_PET_IDS } from '../../../../../core/roadmap/student-pet.contract';
import { ArcadeWalkwayComponent } from './arcade-walkway.component';
import { ArcadeDesertFinaleComponent } from './arcade-desert-finale.component';
import { SPHINX_DURATION_MS, mummyProgress, sphinxFrame } from './desert-sphinx';

describe('Desert sphinx event timeline', () => {
  it('opens before the pet escapes, closes after it is safe and ends within four seconds', () => {
    expect(sphinxFrame(0).phase).toBe('MUMMIES_APPROACH');
    expect(sphinxFrame(800).phase).toBe('SPHINX_OPENING');
    expect(sphinxFrame(1100).open).toBe(true);
    expect(sphinxFrame(1100).escape).toBe(0);
    expect(sphinxFrame(1600).phase).toBe('PLAYER_ESCAPE');
    expect(sphinxFrame(1600).escape).toBeGreaterThan(0);
    expect(sphinxFrame(2100).escape).toBe(1);
    expect(sphinxFrame(2100).open).toBe(true);
    expect(sphinxFrame(2750).open).toBe(false);
    expect(sphinxFrame(3000).phase).toBe('MUMMIES_BLOCKED');
    expect(sphinxFrame(SPHINX_DURATION_MS).phase).toBe('DONE');
    expect(SPHINX_DURATION_MS).toBeLessThanOrEqual(4000);
    expect(mummyProgress(0, 0)).toBe(0);
    expect(mummyProgress(2600, 2)).toBe(1);
  });
});

describe('Desert sphinx submission integration', () => {
  let fixture: ComponentFixture<ArcadeWalkwayComponent>;
  let walkway: ArcadeWalkwayComponent;
  let frames: Map<number, FrameRequestCallback>;
  const originalMatchMedia = window.matchMedia;

  beforeEach(() => {
    frames = new Map();
    let sequence = 0;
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
    fixture.componentRef.setInput('questions', []);
    fixture.componentRef.setInput('world', 'DESERT');
    fixture.componentRef.setInput('pet', { kind: 'DRONE' });
    fixture.componentRef.setInput('answers', { 1: { value: 0 } });
    fixture.detectChanges();
    walkway = fixture.componentInstance;
    walkway.measure(1180, 774);
    walkway.playerX.set(walkway.doorX());
    fixture.detectChanges();
  });

  afterEach(() => {
    fixture.destroy();
    window.matchMedia = originalMatchMedia;
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  const visual = (): ArcadeDesertFinaleComponent =>
    fixture.debugElement.query(By.directive(ArcadeDesertFinaleComponent))
      .componentInstance as ArcadeDesertFinaleComponent;
  const releaseDelivery = (): void => {
    fixture.componentRef.setInput('delivery', 'idle');
    fixture.detectChanges();
    fixture.detectChanges();
  };
  const eventPositions = (): number[] =>
    visual()
      .mummies()
      .map(mummy => mummy.left);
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
    fixture.detectChanges();
    fixture.detectChanges();
  };

  it('stops beside the sphinx before asking to submit', () => {
    walkway.goToNext();
    fixture.detectChanges();
    const event = visual();
    const sphinxLeft = event.entryX() - event.width() * 0.4;
    expect(walkway.playerX()).toBeCloseTo(walkway.exitStandX());
    expect(walkway.nearby()).toBe('door');
    expect(event.petOffset() + event.petSize() / 2).toBeLessThan(sphinxLeft);
    walkway.interact();
    fixture.detectChanges();
    expect(walkway.confirmingExit()).toBe(true);
  });

  it('shows the closed sphinx before confirmation and starts only after one successful submission', () => {
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector<HTMLImageElement>('.sphinx')?.src).toContain('sphinx_closed.png');
    expect(host.querySelectorAll('.mummy')).toHaveLength(0);
    const exit = confirm();
    walkway.confirmExit();
    expect(exit).toHaveBeenCalledOnce();
    expect(walkway.rescueActive()).toBe(false);
    expect(walkway.closing()).toBe(true);
    acknowledge();
    expect(walkway.rescueActive()).toBe(true);
    expect(host.querySelectorAll('.mummy')).toHaveLength(3);
    expect(walkway.tourX()).toBeNull();
    expect(walkway.tourDone()).toBe(false);
  });

  it('keeps the sphinx position and dimensions fixed while opening and closing', () => {
    confirm();
    acknowledge();
    const element = (fixture.nativeElement as HTMLElement).querySelector<HTMLImageElement>(
      '.sphinx',
    )!;
    const geometry = [
      element.style.left,
      element.style.bottom,
      element.style.width,
      element.style.height,
    ];
    visual().elapsed.set(1600);
    fixture.detectChanges();
    expect(element.src).toContain('sphinx_open_portal.png');
    expect([
      element.style.left,
      element.style.bottom,
      element.style.width,
      element.style.height,
    ]).toEqual(geometry);
    visual().elapsed.set(2750);
    fixture.detectChanges();
    expect(element.src).toContain('sphinx_closed.png');
    expect([
      element.style.left,
      element.style.bottom,
      element.style.width,
      element.style.height,
    ]).toEqual(geometry);
  });

  it('moves the original pet into the portal and leaves the mummies outside after closing', () => {
    confirm();
    acknowledge();
    const event = visual();
    const initial = event.petX();
    event.elapsed.set(1600);
    fixture.detectChanges();
    expect(event.petX()).toBeGreaterThan(initial);
    expect(event.walkSprite()).toEqual(
      walkway.spriteStyle(walkway.player().walk, walkway.jogFrameSeconds()),
    );
    expect((fixture.nativeElement as HTMLElement).querySelector('.escaping-pet')).not.toBeNull();
    event.elapsed.set(2100);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('.escaping-pet')).toBeNull();
    event.elapsed.set(2800);
    fixture.detectChanges();
    expect(event.mummies().every(mummy => mummy.left + mummy.width / 2 < event.entryX())).toBe(
      true,
    );
    expect(event.mummies().every(mummy => mummy.image.includes('reach_'))).toBe(true);
    expect(walkway.answers()).toEqual({ 1: { value: 0 } });
  });

  it.each([320, 640, 1180])('keeps the whole sphinx on screen at width %s', width => {
    walkway.measure(width, 774);
    walkway.playerX.set(walkway.doorX());
    fixture.detectChanges();
    const event = visual();
    const left = event.anchorScreenX() + event.entryX() - event.width() * 0.4;
    expect(left).toBeGreaterThanOrEqual(0);
    expect(left + event.width()).toBeLessThanOrEqual(width);
  });

  it('uses existing idle and walking sprites for every selectable pet, including non-human ones', () => {
    for (const kind of STUDENT_PET_IDS) {
      fixture.componentRef.setInput('pet', { kind });
      fixture.detectChanges();
      expect(visual().idleSprite()).toEqual(walkway.spriteStyle(walkway.player().idle));
      expect(visual().walkSprite()).toEqual(
        walkway.spriteStyle(walkway.player().walk, walkway.jogFrameSeconds()),
      );
      expect(visual().petSize()).toBeCloseTo((walkway.playerSize() * 774) / 100);
    }
  });

  it('restores control without starting the escape after failed submission', () => {
    confirm();
    fixture.componentRef.setInput('delivery', 'idle');
    fixture.detectChanges();
    expect(walkway.rescueActive()).toBe(false);
    expect(walkway.closing()).toBe(false);
    expect(walkway.playerGone()).toBe(false);
    expect((fixture.nativeElement as HTMLElement).querySelectorAll('.mummy')).toHaveLength(0);
  });

  it('handles synchronous submission failure without leaving the scene locked', () => {
    walkway.confirmExit();
    fixture.detectChanges();
    expect(walkway.rescuePending()).toBe(false);
    expect(walkway.closing()).toBe(false);
  });

  it('reuses the skip action to go straight to correction without another submission', () => {
    const exit = confirm();
    acknowledge();
    (fixture.nativeElement as HTMLElement)
      .querySelector<HTMLButtonElement>('.rescue-skip button')!
      .click();
    fixture.detectChanges();
    expect(exit).toHaveBeenCalledOnce();
    expect(walkway.rescueActive()).toBe(false);
    expect(walkway.playerGone()).toBe(true);
    releaseDelivery();
    expect((fixture.nativeElement as HTMLElement).querySelectorAll('.mummy')).toHaveLength(3);
    expect(walkway.tourX() !== null || walkway.tourDone()).toBe(true);
  });

  it('respects reduced motion and starts correction only after successful submission', () => {
    window.matchMedia = (query: string): MediaQueryList =>
      ({ matches: query === '(prefers-reduced-motion: reduce)' }) as MediaQueryList;
    const exit = confirm();
    acknowledge();
    expect(walkway.rescueActive()).toBe(false);
    releaseDelivery();
    expect((fixture.nativeElement as HTMLElement).querySelectorAll('.mummy')).toHaveLength(3);
    expect(walkway.tourDone()).toBe(true);
    expect(exit).toHaveBeenCalledOnce();
  });

  it('finishes naturally before the existing correction tour begins', () => {
    const exit = confirm();
    acknowledge();
    visual().elapsed.set(SPHINX_DURATION_MS - 1);
    const callbacks = [...frames.values()];
    frames.clear();
    callbacks.forEach(callback => callback(performance.now() + 50));
    fixture.detectChanges();
    expect(walkway.rescueActive()).toBe(false);
    expect(walkway.closing()).toBe(false);
    releaseDelivery();
    expect(walkway.tourX() !== null || walkway.tourDone()).toBe(true);
    expect(walkway.answers()).toEqual({ 1: { value: 0 } });
    expect(exit).toHaveBeenCalledOnce();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelectorAll('.mummy')).toHaveLength(3);
    expect(host.querySelectorAll('.foot-dust')).toHaveLength(0);
    expect(
      [...host.querySelectorAll<HTMLImageElement>('.mummy')].every(mummy =>
        mummy.src.includes('reach_'),
      ),
    ).toBe(true);
    const positions = eventPositions();
    walkway.playerX.set(walkway.playerX() - 100);
    fixture.detectChanges();
    expect(eventPositions()).toEqual(positions);
  });
});
