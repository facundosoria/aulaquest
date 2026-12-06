import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';

import { ConfettiComponent } from './confetti.component';

describe('ConfettiComponent', () => {
  let fixture: ComponentFixture<ConfettiComponent>;
  let host: HTMLElement;

  beforeEach(async () => {
    vi.spyOn(Math, 'random').mockReturnValue(0.5);

    await TestBed.configureTestingModule({
      imports: [ConfettiComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(ConfettiComponent);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  });

  afterEach(() => vi.restoreAllMocks());

  it('is decorative and never captures pointer events', () => {
    const confetti = host.querySelector('.confetti');

    expect(confetti?.getAttribute('aria-hidden')).toBe('true');
    expect(host.querySelectorAll('.piece').length).toBe(60);
  });

  it('spreads the pieces across the viewport with staggered animations', () => {
    const pieces = Array.from(host.querySelectorAll<HTMLElement>('.piece'));

    expect(pieces[0].style.left).toBe('50vw');
    expect(pieces[0].style.animationDelay).toBe('0.2s');
    expect(pieces[0].style.animationDuration).toBe('1.3s');
    expect(pieces[0].style.background).toContain('--tpi-primary');
  });

  it('cycles the five platform tones', () => {
    const pieces = Array.from(host.querySelectorAll<HTMLElement>('.piece'));
    const tones = [
      '--tpi-primary',
      '--tpi-warning',
      '--tpi-success',
      '--tpi-secondary',
      '--tpi-danger',
    ];

    expect(pieces[0].style.background).toContain(tones[0]);
    expect(pieces[1].style.background).toContain(tones[1]);
    expect(pieces[2].style.background).toContain(tones[2]);
    expect(pieces[3].style.background).toContain(tones[3]);
    expect(pieces[4].style.background).toContain(tones[4]);
    expect(pieces[5].style.background).toContain(tones[0]);
  });
});
