import { TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';

import type { StudentLevel } from '../../data-access/roadmap/roadmap.models';
import { LevelHudComponent } from './level-hud.component';

const MID_LEVEL: StudentLevel = {
  level: 1,
  totalXp: 450,
  currentLevelXp: 0,
  nextLevelXp: 500,
  xpToNextLevel: 50,
  maxLevel: false,
};

function render(level: StudentLevel | null | undefined): HTMLElement {
  const fixture = TestBed.createComponent(LevelHudComponent);
  fixture.componentRef.setInput('level', level);
  fixture.detectChanges();
  return fixture.nativeElement as HTMLElement;
}

describe('LevelHudComponent', () => {
  beforeEach(() => TestBed.configureTestingModule({ providers: [provideSpanishI18n()] }));

  it('shows a compact level and XP summary without the percentage', () => {
    const el = render(MID_LEVEL);

    expect(el.querySelector('.level-hud-level')?.textContent).toMatch(/Nivel\s*1/);
    expect(el.querySelector('.level-hud-amount')?.textContent).toMatch(/450\s*\/\s*500\s*XP/);
    expect(el.textContent).not.toContain('%');
    expect(el.textContent).not.toContain('Faltan');
    expect(el.querySelector('[role="progressbar"]')?.getAttribute('aria-valuenow')).toBe('450');
    expect(el.querySelector('[role="progressbar"]')?.getAttribute('aria-valuemax')).toBe('500');
  });

  it('names the XP bar so screen readers hear what is missing without opening the detail', () => {
    const bar = render(MID_LEVEL).querySelector('[role="progressbar"]');

    expect(bar?.getAttribute('aria-label')).toBe('Progreso de XP');
    expect(bar?.getAttribute('aria-valuetext')).toBe('Faltan 50 XP para el nivel 2');
  });

  it('measures the bar inside the current level, not against the total XP', () => {
    const el = render({
      level: 2,
      totalXp: 600,
      currentLevelXp: 500,
      nextLevelXp: 1200,
      xpToNextLevel: 600,
      maxLevel: false,
    });

    const bar = el.querySelector('[role="progressbar"]');
    expect(bar?.getAttribute('aria-valuenow')).toBe('100');
    expect(bar?.getAttribute('aria-valuemax')).toBe('700');
    expect(el.querySelector('.level-hud-amount')?.textContent).toMatch(/100\s*\/\s*700\s*XP/);
  });

  it('on the max level exposes an accessible label and no missing XP text', () => {
    const el = render({
      level: 10,
      totalXp: 12500,
      currentLevelXp: 12000,
      nextLevelXp: null,
      xpToNextLevel: null,
      maxLevel: true,
    });

    const bar = el.querySelector('[role="progressbar"]');
    expect(bar?.getAttribute('aria-label')).toBe('Progreso de XP');
    expect(bar?.getAttribute('aria-valuetext')).toBe('Nivel máximo');
    expect(el.querySelector('.level-hud-amount')?.textContent).toMatch(/12.500\s*XP/);
    expect(el.textContent).not.toContain('Falta');
    expect(bar?.getAttribute('aria-valuenow')).toBe('1');
  });
  it('uses the singular when only 1 XP is missing', () => {
    const el = render({ ...MID_LEVEL, totalXp: 499, xpToNextLevel: 1 });
    const bar = el.querySelector('[role="progressbar"]');

    expect(bar?.getAttribute('aria-label')).toBe('Progreso de XP');
    expect(bar?.getAttribute('aria-valuetext')).toBe('Falta 1 XP para el nivel 2');
  });
  it('renders nothing while the level is not available', () => {
    expect(render(undefined).querySelector('.level-hud')).toBeNull();
    expect(render(null).querySelector('.level-hud')).toBeNull();
  });

  it('keeps zero XP visible without inventing a level when only progress is available', () => {
    const fixture = TestBed.createComponent(LevelHudComponent);
    fixture.componentRef.setInput('level', null);
    fixture.componentRef.setInput('xpTotal', 0);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;

    expect(el.querySelector('.level-hud-fallback-value')?.textContent).toBe('0');
    expect(el.querySelector('generic-level-badge')).toBeNull();
    expect(el.querySelector('[role="progressbar"]')).toBeNull();
  });

  it('shows the level response total when the fallback total is stale', () => {
    const fixture = TestBed.createComponent(LevelHudComponent);
    fixture.componentRef.setInput('level', MID_LEVEL);
    fixture.componentRef.setInput('xpTotal', 100);
    fixture.detectChanges();

    expect(
      (fixture.nativeElement as HTMLElement).querySelector('.level-hud-amount strong')?.textContent,
    ).toBe('450');
  });

  it('opens the missing XP in a dismissible detail without repeating the total', () => {
    const el = render(MID_LEVEL);
    const trigger = el.querySelector<HTMLButtonElement>('generic-popover button')!;

    expect(trigger.getAttribute('aria-label')).toBe('Ver progreso del nivel 1');
    trigger.click();
    TestBed.tick();

    const dialog = document.querySelector('[role="dialog"]');
    expect(dialog?.querySelector('.level-hud-remaining')?.textContent).toBe('50 XP');
    expect(dialog?.textContent).toContain('para llegar al nivel 2');
    expect(dialog?.textContent).not.toContain('XP total');
    expect(dialog?.textContent).not.toContain('450');
    expect(trigger.getAttribute('aria-expanded')).toBe('true');

    dialog?.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    TestBed.tick();

    expect(trigger.getAttribute('aria-expanded')).toBe('false');
  });
});
