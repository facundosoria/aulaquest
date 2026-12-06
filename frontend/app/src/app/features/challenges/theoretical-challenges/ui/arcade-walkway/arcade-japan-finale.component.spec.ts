import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ArcadeWalkwayComponent } from './arcade-walkway.component';
import { ArcadeJapanFinaleComponent } from './arcade-japan-finale.component';

describe('Japan guardian finale', () => {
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
    fixture.componentRef.setInput('questions', []);
    fixture.componentRef.setInput('world', 'JAPAN');
    fixture.componentRef.setInput('pet', { kind: 'DRONE' });
    fixture.detectChanges();
    walkway = fixture.componentInstance;
  });

  afterEach(() => {
    fixture.destroy();
    window.matchMedia = matchMedia;
    vi.unstubAllGlobals();
  });

  it('starts only after a registered delivery and skips to review without resubmitting', () => {
    const exit = vi.fn();
    walkway.exit.subscribe(exit);
    walkway.confirmExit();
    walkway.confirmExit();
    fixture.componentRef.setInput('delivery', 'sending');
    fixture.detectChanges();
    expect(exit).toHaveBeenCalledOnce();
    expect(walkway.rescueActive()).toBe(false);
    fixture.componentRef.setInput('submitted', true);
    fixture.componentRef.setInput('outcomes', {});
    fixture.detectChanges();
    fixture.detectChanges();
    expect(walkway.rescueActive()).toBe(true);
    const finale = fixture.debugElement.query(By.directive(ArcadeJapanFinaleComponent))
      .componentInstance as ArcadeJapanFinaleComponent;
    expect(finale.sprite()).toEqual(walkway.spriteStyle(walkway.player().idle));
    finale.elapsed.set(1800);
    expect(finale.boarding()).toBeGreaterThan(0);
    finale.elapsed.set(3000);
    expect(finale.boarding()).toBe(1);
    expect(walkway.tourX()).toBeNull();
    // The page releases delivery feedback before the scene can start its review tour.
    fixture.componentRef.setInput('delivery', 'idle');
    fixture.detectChanges();
    walkway.finishSpecialFinale();
    fixture.detectChanges();
    expect(walkway.rescueActive()).toBe(false);
    expect(walkway.tourX() !== null || walkway.tourDone()).toBe(true);
    expect(exit).toHaveBeenCalledOnce();
  });

  it('does not start if delivery fails', () => {
    walkway.confirmExit();
    fixture.componentRef.setInput('delivery', 'sending');
    fixture.detectChanges();
    fixture.componentRef.setInput('delivery', 'idle');
    fixture.detectChanges();
    expect(walkway.rescueActive()).toBe(false);
    expect(walkway.closing()).toBe(false);
  });
  it('keeps the guardian beside the pet and leaves to the right with the real pet sprite', () => {
    const finale = fixture.debugElement.query(By.directive(ArcadeJapanFinaleComponent))
      .componentInstance as ArcadeJapanFinaleComponent;
    expect(finale.dragonX()).toBeGreaterThan(0);
    walkway.confirmExit();
    fixture.componentRef.setInput('submitted', true);
    fixture.detectChanges();
    finale.elapsed.set(3000);
    const middle = finale.dragonX();
    expect(finale.boarding()).toBe(1);
    expect(finale.dragonPose()).toMatch(/^fly_/);
    finale.elapsed.set(3900);
    expect(finale.dragonX()).toBeGreaterThan(middle);
    expect(finale.petX()).toBeGreaterThan(finale.dragonX());
  });

  it('skips the cinematic when reduced motion is requested', () => {
    fixture.destroy();
    window.matchMedia = (query: string): MediaQueryList =>
      ({ matches: query === '(prefers-reduced-motion: reduce)', media: query }) as MediaQueryList;
    fixture = TestBed.createComponent(ArcadeWalkwayComponent);
    fixture.componentRef.setInput('questions', []);
    fixture.componentRef.setInput('world', 'JAPAN');
    fixture.detectChanges();
    walkway = fixture.componentInstance;
    walkway.confirmExit();
    fixture.componentRef.setInput('submitted', true);
    fixture.detectChanges();
    expect(walkway.rescueActive()).toBe(false);
    expect(walkway.closing()).toBe(false);
  });
});
