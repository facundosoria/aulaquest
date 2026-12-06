import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ArcadeWalkwayComponent } from './arcade-walkway.component';
import { ArcadeSpaceFinaleComponent, SPACE_ROCKET_CLOCK } from './arcade-space-finale.component';
import { worldWidthFor } from './walkway-path';

describe('Space rocket delivery integration', () => {
  let fixture: ComponentFixture<ArcadeWalkwayComponent>;
  let walkway: ArcadeWalkwayComponent;
  const matchMedia = window.matchMedia;
  beforeEach(() => {
    vi.stubGlobal(
      'requestAnimationFrame',
      vi.fn(() => 1),
    );
    vi.stubGlobal('cancelAnimationFrame', vi.fn());
    window.matchMedia = (query: string): MediaQueryList =>
      ({ matches: false, media: query }) as MediaQueryList;
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(ArcadeWalkwayComponent);
    fixture.componentRef.setInput('questions', [
      { itemVersionId: 1, statement: 'Test', type: 'TRUE_FALSE', points: 1, payload: {} },
    ]);
    fixture.componentRef.setInput('answers', { 1: { value: true } });
    fixture.componentRef.setInput('world', 'SPACE');
    fixture.componentRef.setInput('pet', { kind: 'DRONE' });
    fixture.detectChanges();
    walkway = fixture.componentInstance;
  });
  afterEach(() => {
    fixture.destroy();
    window.matchMedia = matchMedia;
    vi.unstubAllGlobals();
  });
  const finale = (): ArcadeSpaceFinaleComponent =>
    fixture.debugElement.query(By.directive(ArcadeSpaceFinaleComponent))
      .componentInstance as ArcadeSpaceFinaleComponent;
  const deliver = (): void => {
    walkway.confirmExit();
    fixture.componentRef.setInput('submitted', true);
    fixture.componentRef.setInput('outcomes', { 1: 'correct' });
    fixture.detectChanges();
    fixture.detectChanges();
  };

  it('replaces only the old rocket picture and preserves the map bounds and floor', () => {
    expect(walkway.worldWidth()).toBe(worldWidthFor(walkway.doorX()));
    expect(walkway.art().terrain?.platformTop).toBe(
      'assets/theoretical-challenges/arcade/space/props/platform-top.png',
    );
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('.world > img.finale')).toBeNull();
    expect(finale().preloadSources).toContain(
      'assets/theoretical-challenges/arcade/space/rocket-finale/pixel-v2/rocket-closed.png',
    );
    expect(finale().preloadSources.some(path => path.endsWith('/astronaut-walk-alt.png'))).toBe(
      true,
    );
    expect(finale().preloadSources.every(path => !path.includes('previews'))).toBe(true);
    expect(finale().geometry().baseX).toBeLessThan(0);
    expect(finale().petX()).toBe(finale().petOffset());
  });
  it('uses the approved pixel sprites and retains rocket alignment while the hatch opens', () => {
    const root = fixture.nativeElement as HTMLElement;
    const rocket = root.querySelector<HTMLImageElement>('.rocket')!;
    expect(rocket.src).toContain('pixel-v2/rocket-closed.png');
    expect(root.querySelector<HTMLImageElement>('.astronaut')?.src).toContain(
      'pixel-v2/astronaut-idle.png',
    );
    const placement = [rocket.style.left, rocket.style.bottom, rocket.style.width];
    deliver();
    finale().elapsed.set(600);
    fixture.detectChanges();
    expect([rocket.style.left, rocket.style.bottom, rocket.style.width]).toEqual(placement);
    expect(root.querySelector<HTMLImageElement>('.rocket-open')?.src).toContain(
      'pixel-v2/rocket-open.png',
    );
    expect(root.querySelector<HTMLImageElement>('.astronaut')?.src).toContain(
      'pixel-v2/astronaut-walk',
    );
    finale().elapsed.set(1900);
    fixture.detectChanges();
    expect(root.querySelector<HTMLElement>('.rocket-open')?.style.opacity).toBe('0');
  });

  it('starts only after delivery succeeds and submits once', () => {
    const exit = vi.fn();
    walkway.exit.subscribe(exit);
    walkway.confirmExit();
    walkway.confirmExit();
    fixture.componentRef.setInput('delivery', 'sending');
    fixture.detectChanges();
    expect(exit).toHaveBeenCalledOnce();
    expect(walkway.rescueActive()).toBe(false);
    fixture.componentRef.setInput('submitted', true);
    fixture.componentRef.setInput('outcomes', { 1: 'correct' });
    fixture.detectChanges();
    expect(walkway.rescueActive()).toBe(true);
    expect(finale().sprite()).toEqual(walkway.spriteStyle(walkway.player().idle));
    expect(exit).toHaveBeenCalledOnce();
  });
  it.each(['DRONE', 'PENGUIN'])('boards both crew members using the actual %s pet', kind => {
    fixture.componentRef.setInput('pet', { kind });
    fixture.detectChanges();
    deliver();
    const scene = finale();
    expect(scene.sprite()).toEqual(walkway.spriteStyle(walkway.player().idle));
    scene.elapsed.set(1200);
    expect(scene.astronautVisible()).toBe(true);
    scene.elapsed.set(1350);
    expect(scene.astronautVisible()).toBe(false);
    expect(scene.petVisible()).toBe(true);
    scene.elapsed.set(1500);
    expect(scene.boarding()).toBeGreaterThan(0);
    expect(scene.boarding()).toBeLessThan(1);
    scene.elapsed.set(1660);
    fixture.detectChanges();
    expect(scene.petVisible()).toBe(false);
    expect(scene.petX()).toBeCloseTo(scene.geometry().baseX);
    expect(scene.petY()).toBeCloseTo(51 * scene.scale());
    const element = fixture.debugElement.query(By.directive(ArcadeSpaceFinaleComponent))
      .nativeElement as HTMLElement;
    expect(element.querySelector<HTMLElement>('.astronaut')?.style.visibility).toBe('hidden');
    expect(element.querySelector<HTMLElement>('.passenger')?.style.visibility).toBe('hidden');
    scene.elapsed.set(1900);
    fixture.detectChanges();
    expect(element.querySelector('.flame')).toBeNull();
    scene.elapsed.set(2100);
    fixture.detectChanges();
    expect(element.querySelector('.vehicle .flame')).not.toBeNull();
  });
  it('skips into the normal reverse correction tour without submitting again', () => {
    const exit = vi.fn();
    walkway.exit.subscribe(exit);
    deliver();
    finale().elapsed.set(3700);
    expect(finale().pose().angle).toBeCloseTo(45);
    walkway.finishSpecialFinale();
    fixture.detectChanges();
    expect(walkway.rescueActive()).toBe(false);
    expect(walkway.tourDone()).toBe(false);
    expect(walkway.tourX()).not.toBeNull();
    expect(exit).toHaveBeenCalledOnce();
    expect(finale().particles()).toHaveLength(0);
    const element = fixture.debugElement.query(By.directive(ArcadeSpaceFinaleComponent))
      .nativeElement as HTMLElement;
    expect(element.querySelector('.vehicle')).toBeNull();
  });
  it('does not start the event when submission fails', () => {
    walkway.confirmExit();
    fixture.componentRef.setInput('delivery', 'sending');
    fixture.detectChanges();
    fixture.componentRef.setInput('delivery', 'idle');
    fixture.detectChanges();
    expect(walkway.rescueActive()).toBe(false);
    expect(walkway.closing()).toBe(false);
  });
  it('uses the existing reduced motion review path', () => {
    window.matchMedia = (query: string): MediaQueryList =>
      ({ matches: query === '(prefers-reduced-motion: reduce)', media: query }) as MediaQueryList;
    deliver();
    expect(walkway.rescueActive()).toBe(false);
    expect(walkway.tourDone()).toBe(true);
  });
});

describe('Space rocket clock cleanup', () => {
  let fixture: ComponentFixture<ArcadeSpaceFinaleComponent>;
  let callbacks: FrameRequestCallback[];
  const clock = {
    request: vi.fn((callback: FrameRequestCallback): number => {
      callbacks.push(callback);
      return callbacks.length;
    }),
    cancel: vi.fn(),
  };
  beforeEach(() => {
    callbacks = [];
    clock.request.mockClear();
    clock.cancel.mockClear();
    TestBed.configureTestingModule({
      providers: [{ provide: SPACE_ROCKET_CLOCK, useValue: clock }],
    });
    fixture = TestBed.createComponent(ArcadeSpaceFinaleComponent);
    fixture.componentRef.setInput('sprite', {});
    fixture.componentRef.setInput('active', true);
    fixture.detectChanges();
  });
  afterEach(() => fixture.destroy());
  it('finishes once at 5070 ms without queuing more frames', () => {
    const done = vi.fn();
    fixture.componentInstance.finished.subscribe(done);
    callbacks.shift()?.(0);
    callbacks.shift()?.(5070);
    expect(done).toHaveBeenCalledOnce();
    expect(callbacks).toHaveLength(0);
  });
  it('cancels an in-flight frame on destruction', () => {
    const done = vi.fn();
    fixture.componentInstance.finished.subscribe(done);
    fixture.destroy();
    expect(clock.cancel).toHaveBeenCalledOnce();
    callbacks.shift()?.(6000);
    expect(done).not.toHaveBeenCalled();
    expect(fixture.componentInstance.elapsed()).toBe(0);
  });
});
