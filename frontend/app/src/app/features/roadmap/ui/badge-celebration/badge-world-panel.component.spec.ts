import { type ComponentFixture, TestBed } from '@angular/core/testing';
import type { GenericAchievementBadge } from '@2026-p4-fe/ui';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSystemSettingsTesting } from '../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { Biome } from '../../data-access/roadmap/biomes';
import { BadgeWorldPanelComponent } from './badge-world-panel.component';

const badge = (id: string, label: string): GenericAchievementBadge => ({
  id,
  label,
  earned: true,
  description: `Motivo de ${label}`,
});

describe('BadgeWorldPanelComponent', () => {
  let fixture: ComponentFixture<BadgeWorldPanelComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideSystemSettingsTesting(), provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(BadgeWorldPanelComponent);
  });

  function show(
    badges: GenericAchievementBadge[],
    biomes: Record<string, Biome> = {},
  ): HTMLElement {
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('badges', badges);
    fixture.componentRef.setInput('biomes', biomes);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('is an accessible dialog with the title, the name and the reason', () => {
    const el = show([badge('b-1', 'Primeros pasos')]);
    const card = el.querySelector('.card');

    expect(card?.getAttribute('role')).toBe('dialog');
    expect(card?.getAttribute('aria-modal')).toBe('true');
    expect(el.querySelector('.title')?.textContent).toContain('¡Ganaste una insignia!');
    expect(el.querySelector('.name')?.textContent).toContain('Primeros pasos');
    expect(el.querySelector('.how')?.textContent).toContain('Motivo de Primeros pasos');
    expect(el.querySelector('.nav')).toBeNull();
  });

  it('describes the dialog with the reason only when the badge has one', () => {
    const withReason = show([badge('b-1', 'Primera')]);
    expect(withReason.querySelector('.card')?.getAttribute('aria-describedby')).toBe(
      'badge-world-how',
    );
    expect(withReason.querySelector('#badge-world-how')).not.toBeNull();

    fixture.componentRef.setInput('badges', [{ ...badge('b-2', 'Segunda'), description: '' }]);
    fixture.detectChanges();

    expect(withReason.querySelector('.card')?.hasAttribute('aria-describedby')).toBe(false);
  });

  it('takes the colours of the card from the biome of the badge', () => {
    const el = show([badge('b-1', 'Primera')], { 'b-1': 'Snow' });

    expect(el.querySelector<HTMLElement>('.card')?.style.getPropertyValue('--frame')).toBe(
      '#d8ecf9',
    );
  });

  it('cuts the shine with the shape of the badge image, so it never shows as a square', () => {
    const withImage = { ...badge('b-1', 'Primera'), imageUrl: '/assets/medal.png' };
    const el = show([withImage]);

    const medal = el.querySelector<HTMLElement>('.badge');
    expect(medal?.classList.contains('with-image')).toBe(true);
    expect(medal?.style.getPropertyValue('--badge-shape')).toContain('/assets/medal.png');
  });

  it('has no shine for a badge drawn without an image', () => {
    const el = show([badge('b-1', 'Primera')]);

    expect(el.querySelector('.badge')?.classList.contains('with-image')).toBe(false);
  });

  it('uses the forest for a badge whose unit has no biome', () => {
    const el = show([badge('b-1', 'Primera')]);

    expect(el.querySelector<HTMLElement>('.card')?.style.getPropertyValue('--frame')).toBe(
      '#8aa84a',
    );
  });

  it('closes with Escape and on the backdrop, but not on a click inside', () => {
    const el = show([badge('b-1', 'Primeros pasos')]);
    const closed: boolean[] = [];
    fixture.componentInstance.closed.subscribe(() => closed.push(true));

    el.querySelector<HTMLElement>('.card')!.click();
    expect(closed).toEqual([]);

    el.querySelector<HTMLElement>('.backdrop')!.click();
    expect(closed).toEqual([true]);

    el.querySelector('.card')?.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    expect(closed).toEqual([true, true]);
  });

  it('moves between several badges, each with its own biome', () => {
    const el = show([badge('b-1', 'Primera'), badge('b-2', 'Segunda')], {
      'b-1': 'Forest',
      'b-2': 'Nether',
    });

    expect(el.querySelector('.position')?.textContent).toContain('1 de 2');
    [...el.querySelectorAll<HTMLElement>('.nav .step')][1].click();
    fixture.detectChanges();

    expect(el.querySelector('.name')?.textContent).toContain('Segunda');
    expect(el.querySelector<HTMLElement>('.card')?.style.getPropertyValue('--frame')).toBe(
      '#ff7a33',
    );
  });
});
