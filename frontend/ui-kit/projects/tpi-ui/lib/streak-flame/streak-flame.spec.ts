import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { AppearanceService } from '../theme/appearance.service';
import { GenericStreakFlame } from './streak-flame';

describe('GenericStreakFlame', () => {
  let fixture: ComponentFixture<GenericStreakFlame>;
  let appearance: AppearanceService;

  beforeEach(async () => {
    localStorage.clear();
    document.documentElement.removeAttribute('data-appearance');

    await TestBed.configureTestingModule({
      imports: [GenericStreakFlame],
    }).compileComponents();

    appearance = TestBed.inject(AppearanceService);
    fixture = TestBed.createComponent(GenericStreakFlame);
    fixture.componentRef.setInput('days', 5);
    fixture.detectChanges();
  });

  it('should show the pixel flame with the days', () => {
    expect(fixture.nativeElement.querySelector('generic-item-icon')).toBeTruthy();
    expect(fixture.nativeElement.textContent).toContain('5');
    expect(fixture.nativeElement.textContent).toContain('días');
  });

  it('should keep the same layout in sober mode', () => {
    appearance.set('sober');
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('generic-item-icon')).toBeTruthy();
    expect(fixture.nativeElement.textContent).toContain('días');
  });

  it('should build the accessible name from the days while the streak is alive', () => {
    expect(fixture.nativeElement.getAttribute('aria-label')).toBe('Racha de 5 días');
  });

  it('should accept a builder that replaces the active accessible name', () => {
    fixture.componentRef.setInput('activeLabel', (days: number) => `${days}-day streak`);
    fixture.detectChanges();
    expect(fixture.nativeElement.getAttribute('aria-label')).toBe('5-day streak');
  });

  it('shows a localized day unit alongside a matching accessible name', () => {
    fixture.componentRef.setInput('days', 1);
    fixture.componentRef.setInput('dayUnit', 'day');
    fixture.componentRef.setInput('activeLabel', (days: number) => `${days} day streak`);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.unit')?.textContent).toBe('day');
    expect(fixture.nativeElement.getAttribute('aria-label')).toBe('1 day streak');

    fixture.componentRef.setInput('days', 3);
    fixture.componentRef.setInput('dayUnit', 'days');
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.unit')?.textContent).toBe('days');

    fixture.componentRef.setInput('days', 1);
    fixture.componentRef.setInput('dayUnit', '');
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.unit')?.textContent).toBe('día');
  });

  it('should switch to the overridable lost label once the streak is broken', () => {
    fixture.componentRef.setInput('active', false);
    fixture.detectChanges();
    expect(fixture.nativeElement.getAttribute('aria-label')).toBe('Racha perdida');

    fixture.componentRef.setInput('lostLabel', 'Streak lost');
    fixture.detectChanges();
    expect(fixture.nativeElement.getAttribute('aria-label')).toBe('Streak lost');
  });

  it('uses singular day unit when days is 1', () => {
    fixture.componentRef.setInput('days', 1);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.unit')?.textContent).toBe('día');
    expect(fixture.nativeElement.getAttribute('aria-label')).toBe('Racha de 1 día');

    fixture.componentRef.setInput('dayUnitSingular', 'day');
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.unit')?.textContent).toBe('day');
    expect(fixture.nativeElement.getAttribute('aria-label')).toBe('Racha de 1 day');
  });

  it('uses plural day unit when days is greater than 1', () => {
    fixture.componentRef.setInput('days', 2);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.unit')?.textContent).toBe('días');
    expect(fixture.nativeElement.getAttribute('aria-label')).toBe('Racha de 2 días');

    fixture.componentRef.setInput('dayUnitPlural', 'days');
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.unit')?.textContent).toBe('days');
    expect(fixture.nativeElement.getAttribute('aria-label')).toBe('Racha de 2 days');
  });

  it('uses plural day unit when days is 0', () => {
    fixture.componentRef.setInput('days', 0);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.unit')?.textContent).toBe('días');
    expect(fixture.nativeElement.getAttribute('aria-label')).toBe('Racha de 0 días');

    fixture.componentRef.setInput('dayUnitPlural', 'days');
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.unit')?.textContent).toBe('days');
    expect(fixture.nativeElement.getAttribute('aria-label')).toBe('Racha de 0 days');
  });

  it('gives precedence to dayUnit over singular and plural unit inputs when set', () => {
    fixture.componentRef.setInput('days', 1);
    fixture.componentRef.setInput('dayUnitSingular', 'jour');
    fixture.componentRef.setInput('dayUnitPlural', 'jours');
    fixture.componentRef.setInput('dayUnit', 'dia');
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.unit')?.textContent).toBe('dia');
    expect(fixture.nativeElement.getAttribute('aria-label')).toBe('Racha de 1 dia');

    fixture.componentRef.setInput('days', 3);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.unit')?.textContent).toBe('dia');
    expect(fixture.nativeElement.getAttribute('aria-label')).toBe('Racha de 3 dia');
  });

  it('passes the resolved unit as the second argument to activeLabel', () => {
    let capturedDays = -1;
    let capturedUnit = '';
    fixture.componentRef.setInput('days', 4);
    fixture.componentRef.setInput('dayUnitPlural', 'dias');
    fixture.componentRef.setInput('activeLabel', (days: number, unit: string) => {
      capturedDays = days;
      capturedUnit = unit;
      return `${days} ${unit} active`;
    });
    fixture.detectChanges();
    expect(capturedDays).toBe(4);
    expect(capturedUnit).toBe('dias');
    expect(fixture.nativeElement.getAttribute('aria-label')).toBe('4 dias active');
  });
});
