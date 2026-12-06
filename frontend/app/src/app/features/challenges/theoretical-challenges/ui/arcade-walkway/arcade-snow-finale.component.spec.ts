import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { STUDENT_PET_IDS } from '../../../../../core/roadmap/student-pet.contract';
import { ArcadeWalkwayComponent } from './arcade-walkway.component';
import { ArcadeSnowFinaleComponent } from './arcade-snow-finale.component';
import { CABLECAR_DURATION_MS, CABLE_SLOPE, CABLE_HANGER_Y, cablecarFrame } from './snow-cablecar';

describe('Snow cablecar and background avalanche', () => {
  let fixture: ComponentFixture<ArcadeWalkwayComponent>;
  let walkway: ArcadeWalkwayComponent;
  let frames: Map<number, FrameRequestCallback>;
  const matchMedia = window.matchMedia;
  const play = vi.fn((): Promise<void> => Promise.resolve());
  beforeEach(() => {
    frames = new Map();
    let sequence = 0;
    vi.stubGlobal('requestAnimationFrame', (callback: FrameRequestCallback) => {
      frames.set(++sequence, callback);
      return sequence;
    });
    vi.stubGlobal('cancelAnimationFrame', (id: number) => frames.delete(id));
    vi.stubGlobal(
      'Audio',
      class {
        volume = 0;
        play = play;
        pause = vi.fn();
      },
    );
    play.mockClear();
    window.matchMedia = (query: string): MediaQueryList =>
      ({ matches: false, media: query }) as MediaQueryList;
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(ArcadeWalkwayComponent);
    fixture.componentRef.setInput('questions', []);
    fixture.componentRef.setInput('world', 'SNOW');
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
    window.matchMedia = matchMedia;
    vi.unstubAllGlobals();
  });
  const visual = (): ArcadeSnowFinaleComponent =>
    fixture.debugElement.query(By.directive(ArcadeSnowFinaleComponent))
      .componentInstance as ArcadeSnowFinaleComponent;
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
  it('waits for registered delivery before ringing and prevents duplicate submission', () => {
    expect(play).not.toHaveBeenCalled();
    const exit = confirm();
    walkway.confirmExit();
    expect(exit).toHaveBeenCalledOnce();
    expect(walkway.rescueActive()).toBe(false);
    expect(play).not.toHaveBeenCalled();
    acknowledge();
    expect(play).toHaveBeenCalledOnce();
    expect(walkway.rescueActive()).toBe(true);
    expect(walkway.tourX()).toBeNull();
    expect(visual().cabinX() + visual().anchorScreenX()).toBeGreaterThan(1180);
  });
  it('opens before boarding and closes before departure, without changing the pet sprite', () => {
    confirm();
    acknowledge();
    const event = visual();
    event.elapsed.set(1150);
    expect(event.frame().open).toBe(true);
    expect(event.frame().boarding).toBe(0);
    event.elapsed.set(2100);
    expect(event.frame().boarding).toBe(1);
    expect(event.frame().departure).toBe(0);
    fixture.detectChanges();
    const passenger = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(
      '.passenger',
    )!;
    expect(passenger.style.visibility).not.toBe('hidden');
    const offset = event.petX() - event.cabinX();
    event.elapsed.set(2300);
    expect(event.frame().open).toBe(false);
    fixture.detectChanges();
    expect(passenger.style.visibility).toBe('hidden');
    event.elapsed.set(3000);
    expect(event.petX() - event.cabinX()).toBeCloseTo(offset);
    expect(event.petY() - event.cabinY()).toBeCloseTo(event.cabinHeight() * 0.09);
    expect(event.sprite()).toEqual(walkway.spriteStyle(walkway.player().idle));
    event.elapsed.set(3550);
    expect(event.cabinX() + event.anchorScreenX()).toBeGreaterThan(1180);
  });
  it('keeps the hanger on the ascending cable throughout arrival and departure', () => {
    confirm();
    acknowledge();
    const event = visual();
    for (const time of [0, 700, 1150, 2300, 3000, 3550]) {
      event.elapsed.set(time);
      const cableY =
        event.cableBottom() +
        CABLE_SLOPE * (event.anchorScreenX() + event.cabinX() + event.cabinWidth() * 0.5);
      expect(cableY).toBeCloseTo(event.cabinY() + event.cabinHeight() * (1 - CABLE_HANGER_Y));
    }
  });
  it('starts the background avalanche after boarding and never changes answers', () => {
    confirm();
    acknowledge();
    const event = visual();
    event.elapsed.set(2100);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('.avalanche-effect')).toBeNull();
    event.elapsed.set(2500);
    fixture.detectChanges();
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-arcade-snow-finale.avalanche'),
    ).not.toBeNull();
    expect((fixture.nativeElement as HTMLElement).querySelectorAll('.snow-particle')).toHaveLength(
      18,
    );
    expect(walkway.answers()).toEqual({ 1: { value: 0 } });
  });
  it.each([320, 640, 1180])('fits the parked cabin at width %s', width => {
    walkway.measure(width, 774);
    walkway.playerX.set(walkway.doorX());
    fixture.detectChanges();
    confirm();
    acknowledge();
    visual().elapsed.set(1150);
    expect(
      visual().anchorScreenX() + visual().cabinX() + visual().cabinWidth(),
    ).toBeLessThanOrEqual(width);
  });
  it('uses every existing nonhuman pet unchanged and at its existing scale', () => {
    for (const kind of STUDENT_PET_IDS) {
      fixture.componentRef.setInput('pet', { kind });
      fixture.detectChanges();
      expect(visual().sprite()).toEqual(walkway.spriteStyle(walkway.player().idle));
      expect(visual().petSize()).toBeCloseTo((walkway.playerSize() * 774) / 100);
    }
  });
  it('unlocks on asynchronous delivery errors without ringing', () => {
    confirm();
    fixture.componentRef.setInput('delivery', 'idle');
    fixture.detectChanges();
    expect(walkway.closing()).toBe(false);
    expect(walkway.rescueActive()).toBe(false);
    expect(play).not.toHaveBeenCalled();
  });
  it('unlocks after synchronous delivery failure', () => {
    walkway.confirmExit();
    fixture.detectChanges();
    expect(walkway.rescuePending()).toBe(false);
    expect(walkway.closing()).toBe(false);
  });
  it('reuses skip to release correction without another delivery', () => {
    const exit = confirm();
    acknowledge();
    (fixture.nativeElement as HTMLElement)
      .querySelector<HTMLButtonElement>('.rescue-skip button')!
      .click();
    fixture.detectChanges();
    expect(exit).toHaveBeenCalledOnce();
    expect(walkway.rescueActive()).toBe(false);
    expect(walkway.tourX() !== null || walkway.tourDone()).toBe(true);
  });
  it('allows Escape to skip', () => {
    const exit = confirm();
    acknowledge();
    walkway.onKeyDown(new KeyboardEvent('keydown', { key: 'Escape' }));
    fixture.detectChanges();
    expect(walkway.rescueActive()).toBe(false);
    expect(exit).toHaveBeenCalledOnce();
  });
  it('respects reduced motion without starting the camera shake or avalanche', () => {
    window.matchMedia = (query: string): MediaQueryList =>
      ({ matches: query === '(prefers-reduced-motion: reduce)', media: query }) as MediaQueryList;
    confirm();
    acknowledge();
    expect(walkway.rescueActive()).toBe(false);
    expect(walkway.tourDone()).toBe(true);
    expect(play).not.toHaveBeenCalled();
  });
  it('finishes naturally once in under four seconds and releases existing correction', () => {
    const exit = confirm();
    acknowledge();
    visual().elapsed.set(CABLECAR_DURATION_MS - 1);
    const callbacks = [...frames.values()];
    frames.clear();
    callbacks.forEach(callback => callback(performance.now() + 50));
    fixture.detectChanges();
    expect(cablecarFrame(CABLECAR_DURATION_MS).done).toBe(true);
    expect(CABLECAR_DURATION_MS).toBeLessThanOrEqual(4000);
    expect(walkway.rescueActive()).toBe(false);
    expect(walkway.closing()).toBe(false);
    expect(
      (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('.actor.player')!.style
        .visibility,
    ).toBe('hidden');
    expect(walkway.tourX() !== null || walkway.tourDone()).toBe(true);
    expect(exit).toHaveBeenCalledOnce();
    expect(walkway.answers()).toEqual({ 1: { value: 0 } });
  });
});
