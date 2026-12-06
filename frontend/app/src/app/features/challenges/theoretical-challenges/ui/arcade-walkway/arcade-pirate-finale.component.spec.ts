import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ArcadeWalkwayComponent } from './arcade-walkway.component';
import { ArcadePirateFinaleComponent } from './arcade-pirate-finale.component';

describe('Pirate treasure finale', () => {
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
    fixture.componentRef.setInput('world', 'PIRATE_ISLAND');
    fixture.componentRef.setInput('piratePixelPreview', false);
    fixture.componentRef.setInput('pet', { kind: 'DRONE' });
    fixture.detectChanges();
    walkway = fixture.componentInstance;
  });

  afterEach(() => {
    fixture.destroy();
    window.matchMedia = matchMedia;
    vi.unstubAllGlobals();
  });

  it('places the visible chest base on the floor for both chest images', () => {
    for (const submitted of [false, true]) {
      fixture.componentRef.setInput('submitted', submitted);
      fixture.detectChanges();
      const chest = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('.chest')!;
      const width = Number.parseFloat(chest.style.width);
      // Both delivered 330 x 310 PNGs have their ground anchor at row 295.
      expect(Number.parseFloat(chest.style.bottom) + (width * 15) / 330).toBeCloseTo(0);
    }
  });

  it('keeps the whole chest on dry ground with open sea to its right', () => {
    walkway.measure(1000, 600);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const sea = host.querySelector<HTMLElement>('.world > .sea');
    const finale = fixture.debugElement.query(By.directive(ArcadePirateFinaleComponent))
      .componentInstance as ArcadePirateFinaleComponent;
    expect(sea).not.toBeNull();
    expect(Number.parseFloat(sea!.style.left)).toBeGreaterThan(
      walkway.doorX() + finale.chestSize() / 2,
    );
    expect(walkway.worldWidth() - walkway.doorX()).toBeGreaterThanOrEqual(700);
    walkway.goToNext();
    expect(walkway.playerX()).toBeLessThan(walkway.doorX());
    expect(walkway.grounded()).toBe(true);
    expect(walkway.nearby()).toBe('door');
  });

  it('docks in the sea and leaves to the right with the passenger and front layer aligned', () => {
    walkway.confirmExit();
    fixture.componentRef.setInput('submitted', true);
    fixture.componentRef.setInput('outcomes', {});
    fixture.detectChanges();
    fixture.detectChanges();
    const finale = fixture.debugElement.query(By.directive(ArcadePirateFinaleComponent))
      .componentInstance as ArcadePirateFinaleComponent;
    const sea = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('.world > .sea')!;
    finale.elapsed.set(1550);
    const dock = finale.boatX();
    expect(dock).toBeGreaterThanOrEqual(Number.parseFloat(sea.style.left) - walkway.doorX());
    finale.elapsed.set(2880);
    fixture.detectChanges();
    expect(finale.boatX()).toBeGreaterThan(dock);
    expect(finale.petX()).toBeCloseTo(finale.boatX() + (finale.boatWidth() * 162) / 332);
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector<HTMLImageElement>('.boat')!.src).toContain('/boat_right_01.png');
    expect(host.querySelector<HTMLElement>('.gunwale')!.style.transform).toBe(
      host.querySelector<HTMLElement>('.boat')!.style.transform,
    );
    finale.elapsed.set(3900);
    expect(finale.boatX() + finale.anchorScreenX()).toBeGreaterThan(finale.sceneWidth());
  });

  it('uses matching delivered frames and anchors the waterline and passenger in both directions', () => {
    const finale = fixture.debugElement.query(By.directive(ArcadePirateFinaleComponent))
      .componentInstance as ArcadePirateFinaleComponent;
    fixture.componentRef.setInput('submitted', true);
    walkway.rescueActive.set(true);
    fixture.detectChanges();
    for (const [time, direction, height, waterline, feetX, feetY] of [
      [2400, 'left', 285, 230, 191, 205],
      [2880, 'right', 295, 238, 162, 213],
    ] as const) {
      finale.elapsed.set(time);
      fixture.detectChanges();
      const host = fixture.nativeElement as HTMLElement;
      const boat = host.querySelector<HTMLImageElement>('.boat')!;
      const front = host.querySelector<HTMLImageElement>('.gunwale')!;
      expect(boat.src).toContain(`/boat_${direction}_01.png`);
      expect(front.src).toContain(`/front_${direction}_01.png`);
      const scale = finale.boatWidth() / 332;
      expect(Number.parseFloat(boat.style.height)).toBeCloseTo(height * scale);
      expect(finale.boatY()).toBeCloseTo(-(height - waterline) * scale);
      expect(finale.petX()).toBeCloseTo(finale.boatX() + feetX * scale);
      expect(finale.petY()).toBeCloseTo((waterline - feetY) * scale);
      expect(front.style.transform).toBe(boat.style.transform);
    }
  });

  it('previews one pixel-art pose with its hull in front of the passenger and contact on the sea', () => {
    const finale = fixture.debugElement.query(By.directive(ArcadePirateFinaleComponent))
      .componentInstance as ArcadePirateFinaleComponent;
    fixture.componentRef.setInput('piratePixelPreview', true);
    walkway.rescueActive.set(true);
    fixture.detectChanges();
    finale.elapsed.set(2880);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const boat = host.querySelector<HTMLImageElement>('.boat')!;
    const hull = host.querySelector<HTMLImageElement>('.gunwale')!;
    expect(boat.src).toContain('boat-pixel-preview.png');
    expect(hull.src).toBe(boat.src);
    expect(hull.style.clipPath).toBe('inset(74% 0 0 0)');
    expect(host.querySelector('.water-contact')).not.toBeNull();
    expect(host.querySelector('.splash')).toBeNull();
    const scale = finale.boatWidth() / 1374;
    expect(finale.petX()).toBeCloseTo(finale.boatX() + 800 * scale);
    expect(finale.petY()).toBeCloseTo((1065 - 940) * scale);
    finale.elapsed.set(2400);
    fixture.detectChanges();
    expect(boat.style.transform).toContain('scaleX(-1)');
  });

  it('uses the matching pixel-art chest states with their visible bases on the ground', () => {
    fixture.componentRef.setInput('piratePixelPreview', true);
    for (const [submitted, name, margin] of [
      [false, 'chest-pixel-closed.png', 97],
      [true, 'chest-pixel-open.png', 98],
    ] as const) {
      fixture.componentRef.setInput('submitted', submitted);
      fixture.detectChanges();
      const chest = (fixture.nativeElement as HTMLElement).querySelector<HTMLImageElement>(
        '.chest',
      )!;
      expect(chest.src).toContain(name);
      expect(
        Number.parseFloat(chest.style.bottom) +
          (Number.parseFloat(chest.style.width) * margin) / 1374,
      ).toBeCloseTo(0);
    }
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
    const finale = fixture.debugElement.query(By.directive(ArcadePirateFinaleComponent))
      .componentInstance as ArcadePirateFinaleComponent;
    expect(finale.sprite()).toEqual(walkway.spriteStyle(walkway.player().idle));
    finale.elapsed.set(1800);
    expect(finale.boarding()).toBeGreaterThan(0);
    finale.elapsed.set(2880);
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
});
