import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ArcadeWalkwayComponent } from './arcade-walkway.component';
import { ArcadeLavaFinaleComponent } from './arcade-lava-finale.component';
import { ArcadeLavaCurtainComponent } from './arcade-lava-curtain.component';
import { ArcadeFinishSignComponent } from './arcade-finish-sign.component';

describe('Lava curtain delivery integration', () => {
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
    fixture.componentRef.setInput('world', 'LAVA');
    fixture.componentRef.setInput('pet', { kind: 'DRONE' });
    // Answered: an empty submission skips the tour back and goes straight to the sign.
    fixture.componentRef.setInput('answers', { 1: true });
    fixture.detectChanges();
    walkway = fixture.componentInstance;
  });

  afterEach(() => {
    fixture.destroy();
    window.matchMedia = matchMedia;
    vi.unstubAllGlobals();
  });

  const deliver = (): void => {
    walkway.confirmExit();
    fixture.componentRef.setInput('submitted', true);
    fixture.componentRef.setInput('outcomes', { 1: 'correct' });
    // The page leaves the delivery before the tour back starts (showResultNow).
    fixture.componentRef.setInput('delivery', 'idle');
    fixture.detectChanges();
    fixture.detectChanges();
  };

  it('submits once and starts the normal reverse tour after the curtain, without jumping to results', () => {
    const exit = vi.fn();
    walkway.exit.subscribe(exit);
    walkway.confirmExit();
    walkway.confirmExit();
    fixture.componentRef.setInput('delivery', 'sending');
    fixture.detectChanges();
    expect(exit).toHaveBeenCalledOnce();
    expect(walkway.rescueActive()).toBe(true);
    expect(fixture.debugElement.queryAll(By.directive(ArcadeFinishSignComponent))).toHaveLength(0);
    fixture.componentRef.setInput('submitted', true);
    fixture.detectChanges();
    expect(walkway.rescueActive()).toBe(true);
    fixture.componentRef.setInput('outcomes', { 1: 'correct' });
    // The page leaves the delivery before the tour back starts (showResultNow).
    fixture.componentRef.setInput('delivery', 'idle');
    fixture.detectChanges();
    fixture.detectChanges();
    expect(walkway.rescueActive()).toBe(true);
    expect(fixture.debugElement.queryAll(By.directive(ArcadeFinishSignComponent))).toHaveLength(0);
    const curtain = fixture.debugElement.query(By.directive(ArcadeLavaCurtainComponent));
    const world = (fixture.nativeElement as HTMLElement).querySelector('.world')!;
    expect(world.contains(curtain.nativeElement as HTMLElement)).toBe(false);
    (curtain.componentInstance as ArcadeLavaCurtainComponent).covered.emit();
    fixture.detectChanges();
    expect(walkway.tourDone()).toBe(false);
    expect(fixture.debugElement.queryAll(By.directive(ArcadeFinishSignComponent))).toHaveLength(0);
    (curtain.componentInstance as ArcadeLavaCurtainComponent).finished.emit();
    fixture.detectChanges();
    expect(walkway.rescueActive()).toBe(false);
    expect(walkway.tourDone()).toBe(false);
    expect(walkway.tourX()).not.toBeNull();
    expect(fixture.debugElement.query(By.directive(ArcadeLavaCurtainComponent))).toBeNull();
    expect(fixture.debugElement.queryAll(By.directive(ArcadeFinishSignComponent))).toHaveLength(0);
    expect(exit).toHaveBeenCalledOnce();
  });

  it('keeps the approved altar approach and real pet still, without rendering titan sprites', () => {
    const finale = fixture.debugElement.query(By.directive(ArcadeLavaFinaleComponent))
      .componentInstance as ArcadeLavaFinaleComponent;
    expect(finale.altarX() - 132 * finale.scale()).toBeGreaterThan(finale.petSize() / 2);
    expect(
      (fixture.nativeElement as HTMLElement).querySelectorAll('app-arcade-lava-finale img.preload'),
    ).toHaveLength(54);
    const x = walkway.playerX();
    deliver();
    expect(walkway.playerX()).toBe(x);
    const pet = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(
      '.world > .actor.player',
    )!;
    expect(pet.style.visibility).not.toBe('hidden');
    expect(pet.classList.contains('entering')).toBe(false);
    const altarElement = (fixture.nativeElement as HTMLElement).querySelector(
      'app-arcade-lava-finale',
    )!;
    expect(altarElement.querySelectorAll('img:not(.preload)')).toHaveLength(1);
    expect(altarElement.querySelectorAll('img.preload')).toHaveLength(54);
    expect(altarElement.querySelector('img')?.getAttribute('src')).toContain('/altar/');
    expect(walkway.playerX()).toBe(x);
  });

  it('skips the curtain into the reverse tour without resubmitting', () => {
    const exit = vi.fn();
    walkway.exit.subscribe(exit);
    deliver();
    walkway.finishSpecialFinale();
    fixture.detectChanges();
    expect(walkway.tourDone()).toBe(false);
    expect(walkway.tourX()).not.toBeNull();
    expect(walkway.rescueActive()).toBe(false);
    expect(fixture.debugElement.queryAll(By.directive(ArcadeFinishSignComponent))).toHaveLength(0);
    expect(exit).toHaveBeenCalledOnce();
  });

  it('can skip while the submission is pending and waits for real results without restarting the curtain', () => {
    const exit = vi.fn();
    walkway.exit.subscribe(exit);
    walkway.confirmExit();
    fixture.componentRef.setInput('delivery', 'sending');
    fixture.detectChanges();
    expect(walkway.rescueActive()).toBe(true);
    walkway.finishSpecialFinale();
    fixture.detectChanges();
    expect(walkway.rescueActive()).toBe(false);
    expect(walkway.rescuePending()).toBe(true);
    expect(walkway.tourDone()).toBe(false);
    fixture.componentRef.setInput('submitted', true);
    fixture.componentRef.setInput('outcomes', { 1: 'correct' });
    // The page leaves the delivery before the tour back starts (showResultNow).
    fixture.componentRef.setInput('delivery', 'idle');
    fixture.detectChanges();
    expect(walkway.rescueActive()).toBe(false);
    expect(walkway.tourDone()).toBe(false);
    expect(walkway.tourX()).not.toBeNull();
    expect(exit).toHaveBeenCalledOnce();
  });

  it('cancels the curtain without revealing results when submission fails', () => {
    walkway.confirmExit();
    fixture.componentRef.setInput('delivery', 'sending');
    fixture.detectChanges();
    fixture.componentRef.setInput('delivery', 'idle');
    fixture.detectChanges();
    expect(walkway.rescueActive()).toBe(false);
    expect(walkway.tourDone()).toBe(false);
    expect(walkway.closing()).toBe(false);
  });

  it('shows results directly for reduced motion', () => {
    window.matchMedia = (query: string): MediaQueryList =>
      ({ matches: query === '(prefers-reduced-motion: reduce)', media: query }) as MediaQueryList;
    deliver();
    expect(walkway.rescueActive()).toBe(false);
    expect(walkway.tourDone()).toBe(true);
    expect(fixture.debugElement.queryAll(By.directive(ArcadeFinishSignComponent))).toHaveLength(1);
  });
});
