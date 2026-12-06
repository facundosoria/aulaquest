import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { STUDENT_PET_IDS } from '../../../../../core/roadmap/student-pet.contract';
import { ArcadeWalkwayComponent, REVIEW_LEFT_REACH } from './arcade-walkway.component';
import { ArcadeCemeteryFinaleComponent } from './arcade-cemetery-finale.component';
import { FERRYMAN_DURATION_MS, ferrymanFrame } from './cemetery-ferryman';

describe('Cemetery ferryman', () => {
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
    fixture.componentRef.setInput('world', 'CEMETERY');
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
  const visual = (): ArcadeCemeteryFinaleComponent =>
    fixture.debugElement.query(By.directive(ArcadeCemeteryFinaleComponent))
      .componentInstance as ArcadeCemeteryFinaleComponent;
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
    expect(walkway.tourX()).toBeNull();
    // Model the page finishing its delivery feedback, not an indefinitely pending request.
    fixture.componentRef.setInput('delivery', 'idle');
    fixture.detectChanges();
  };

  it('rings and boards only after successful registration, without submitting twice', () => {
    expect(play).not.toHaveBeenCalled();
    expect((fixture.nativeElement as HTMLElement).querySelector('.boat')).toBeNull();
    const exit = confirm();
    walkway.confirmExit();
    expect(exit).toHaveBeenCalledOnce();
    expect(play).not.toHaveBeenCalled();
    acknowledge();
    expect(play).toHaveBeenCalledOnce();
    expect(walkway.rescueActive()).toBe(true);
    expect(walkway.tourX()).toBeNull();
    expect(visual().boatX() + visual().anchorScreenX()).toBeGreaterThan(1180);
  });
  it('boards beside the dock and carries the passenger out to sea on the right', () => {
    confirm();
    acknowledge();
    const event = visual();
    event.elapsed.set(1300);
    expect(event.frame().boarding).toBe(0);
    expect(event.frame().approach).toBe(1);
    event.elapsed.set(2100);
    const seatOffset = event.petX() - event.boatX();
    const dockedX = event.boatX();
    expect(seatOffset).toBeCloseTo(event.boatWidth() * 0.35);
    expect(event.frame().boarding).toBe(1);
    expect(event.frame().departure).toBe(0);
    event.elapsed.set(3000);
    expect(event.boatX()).toBeGreaterThan(dockedX);
    expect(event.petX() - event.boatX()).toBeCloseTo(seatOffset);
    event.elapsed.set(3500);
    expect(event.boatX() + event.anchorScreenX()).toBeGreaterThan(event.sceneWidth());
    expect(walkway.answers()).toEqual({ 1: { value: 0 } });
  });
  it('preserves every nonhuman pet sprite and scale', () => {
    for (const kind of STUDENT_PET_IDS) {
      fixture.componentRef.setInput('pet', { kind });
      fixture.detectChanges();
      expect(visual().sprite()).toEqual(walkway.spriteStyle(walkway.player().idle));
      expect(visual().petSize()).toBeCloseTo((walkway.playerSize() * 774) / 100);
    }
  });
  it.each([320, 640, 1180])('keeps the docked boat within a %spx viewport', width => {
    walkway.measure(width, 774);
    walkway.playerX.set(walkway.doorX());
    fixture.detectChanges();
    confirm();
    acknowledge();
    visual().elapsed.set(1300);
    const right = visual().anchorScreenX() + visual().boatX() + visual().boatWidth();
    expect(right).toBeLessThanOrEqual(width);
    const dockLeft = -visual().dockWidth() * 0.6;
    const dockRight = dockLeft + visual().dockWidth();
    expect(visual().shoreX()).toBeGreaterThan(dockLeft);
    expect(visual().shoreX()).toBeLessThan(dockRight);
    expect(walkway.layerWidth(1) - REVIEW_LEFT_REACH).toBeCloseTo(
      walkway.doorX() + visual().shoreX(),
    );
    const water = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('.water')!;
    expect(Number.parseFloat(water.style.left)).toBeCloseTo(visual().shoreX());
  });
  it('unlocks after delivery errors without ringing or boarding', () => {
    confirm();
    fixture.componentRef.setInput('delivery', 'idle');
    fixture.detectChanges();
    expect(walkway.closing()).toBe(false);
    expect(walkway.rescueActive()).toBe(false);
    expect(play).not.toHaveBeenCalled();
  });
  it('reuses skip to start the existing review without resubmission', () => {
    const exit = confirm();
    acknowledge();
    (fixture.nativeElement as HTMLElement)
      .querySelector<HTMLButtonElement>('.rescue-skip button')!
      .click();
    fixture.detectChanges();
    expect(exit).toHaveBeenCalledOnce();
    expect(walkway.rescueActive()).toBe(false);
    expect(walkway.playerGone()).toBe(true);
    expect(walkway.tourX() !== null || walkway.tourDone()).toBe(true);
  });
  it('respects reduced motion', () => {
    window.matchMedia = (query: string): MediaQueryList =>
      ({ matches: query === '(prefers-reduced-motion: reduce)', media: query }) as MediaQueryList;
    confirm();
    acknowledge();
    expect(walkway.rescueActive()).toBe(false);
    expect(walkway.tourDone()).toBe(true);
    expect(play).not.toHaveBeenCalled();
  });
  it('finishes naturally once within four seconds before releasing review', () => {
    const exit = confirm();
    acknowledge();
    visual().elapsed.set(FERRYMAN_DURATION_MS - 1);
    const callbacks = [...frames.values()];
    frames.clear();
    callbacks.forEach(callback => callback(performance.now() + 50));
    fixture.detectChanges();
    expect(ferrymanFrame(FERRYMAN_DURATION_MS).done).toBe(true);
    expect(FERRYMAN_DURATION_MS).toBeLessThanOrEqual(4000);
    expect(walkway.rescueActive()).toBe(false);
    expect(walkway.closing()).toBe(false);
    expect(walkway.tourX() !== null || walkway.tourDone()).toBe(true);
    expect(exit).toHaveBeenCalledOnce();
  });
});
