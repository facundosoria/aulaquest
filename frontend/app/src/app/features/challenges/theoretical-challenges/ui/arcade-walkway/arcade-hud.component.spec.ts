import { ComponentFixture, TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ArcadeHudComponent } from './arcade-hud.component';

describe('ArcadeHudComponent', () => {
  let fixture: ComponentFixture<ArcadeHudComponent>;

  beforeEach((): void => {
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(ArcadeHudComponent);
    fixture.componentRef.setInput('speedLabel', '×1');
    fixture.componentRef.setInput('speedAriaLabel', 'Velocidad ×1');
    fixture.componentRef.setInput('answeredCount', 1);
    fixture.componentRef.setInput('questionCount', 3);
    fixture.componentRef.setInput('nextLabel', 'Siguiente');
  });

  it('pages question chips in tens without changing their question indexes', () => {
    fixture.componentRef.setInput('autopilot', true);
    fixture.componentRef.setInput('canJump', true);
    fixture.componentRef.setInput(
      'chips',
      Array.from({ length: 16 }, (_, index) => ({
        number: index + 1,
        answered: false,
        current: index === 0,
        outcome: null,
      })),
    );
    const jump = vi.fn();
    fixture.componentInstance.jump.subscribe(jump);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const numbers = (): string[] =>
      Array.from(host.querySelectorAll('.chip')).map(chip => chip.textContent.trim());
    expect(numbers()).toEqual(Array.from({ length: 10 }, (_, index) => String(index + 1)));
    expect(host.querySelector('.chips-previous')).toBeNull();
    host.querySelector<HTMLButtonElement>('.chips-next')!.click();
    fixture.detectChanges();
    expect(numbers()).toEqual(['11', '12', '13', '14', '15', '16']);
    expect(host.querySelector('.chips-next')).toBeNull();
    host.querySelectorAll<HTMLButtonElement>('.chip')[5].click();
    expect(jump).toHaveBeenCalledWith(15);
    host.querySelector<HTMLButtonElement>('.chips-previous')!.click();
    fixture.detectChanges();
    expect(numbers()[0]).toBe('1');
    fixture.componentRef.setInput('chips', fixture.componentInstance.chips().slice(0, 10));
    fixture.detectChanges();
    expect(host.querySelector('.chip-page')).toBeNull();
  });

  it('reveals the current question block and allows paging through submitted results', () => {
    fixture.componentRef.setInput('submitted', true);
    fixture.componentRef.setInput(
      'chips',
      Array.from({ length: 23 }, (_, index) => ({
        number: index + 1,
        answered: true,
        current: index === 22,
        outcome: 'correct',
      })),
    );
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(Array.from(host.querySelectorAll('.chip')).map(chip => chip.textContent.trim())).toEqual(
      ['21', '22', '23'],
    );
    expect(host.querySelector('.chips-next')).toBeNull();
    host.querySelector<HTMLButtonElement>('.chips-previous')!.click();
    fixture.detectChanges();
    expect(host.querySelectorAll('.chip').length).toBe(10);
    expect(host.querySelector('.chip')!.textContent.trim()).toBe('11');
  });

  it('keeps the HUD actions and touch releases independently wired', () => {
    const cycleSpeed = vi.fn<() => void>();
    const move = vi.fn<(direction: number) => void>();
    const releaseMove = vi.fn<() => void>();
    const climb = vi.fn<(direction: -1 | 0 | 1) => void>();
    const releaseClimb = vi.fn<() => void>();
    fixture.componentInstance.cycleSpeed.subscribe(cycleSpeed);
    fixture.componentInstance.move.subscribe(move);
    fixture.componentInstance.releaseMove.subscribe(releaseMove);
    fixture.componentInstance.climb.subscribe(climb);
    fixture.componentInstance.releaseClimb.subscribe(releaseClimb);
    fixture.componentRef.setInput('touchControls', true);
    fixture.componentRef.setInput('hasTerrain', true);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    host.querySelector<HTMLButtonElement>('.speed-toggle')!.click();
    const left = host.querySelectorAll<HTMLButtonElement>('.touch-controls button')[0];
    left.dispatchEvent(new Event('pointerdown'));
    left.dispatchEvent(new Event('pointerup'));
    const up = host.querySelectorAll<HTMLButtonElement>('.touch-controls button')[3];
    up.dispatchEvent(new Event('pointerdown'));
    up.dispatchEvent(new Event('pointerup'));

    expect(cycleSpeed).toHaveBeenCalledTimes(1);
    expect(move).toHaveBeenCalledWith(-1);
    expect(releaseMove).toHaveBeenCalledTimes(1);
    expect(climb).toHaveBeenCalledWith(1);
    expect(releaseClimb).toHaveBeenCalledTimes(1);
    expect(host.querySelector('.hud-count')?.textContent).toContain('1/3');
  });

  it('does not offer the next-question action after submission', () => {
    fixture.componentRef.setInput('submitted', true);
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).querySelector('.hud > .pixel-button')).toBeNull();
  });

  it('hides the next-character action while a machine or a dialog is open', () => {
    const next = (): Element | null =>
      (fixture.nativeElement as HTMLElement).querySelector('.hud > .pixel-button');
    fixture.detectChanges();
    expect(next()).not.toBeNull();

    fixture.componentRef.setInput('busy', true);
    fixture.detectChanges();
    expect(next()).toBeNull();
  });
});
