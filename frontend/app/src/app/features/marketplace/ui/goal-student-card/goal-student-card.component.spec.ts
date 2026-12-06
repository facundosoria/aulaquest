import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Router, provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericProgress } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { GoalSummary } from '../../data-access/course-goals-student.models';
import { itemIconKinds } from '../../../../testing/dom.testing';
import { AuctionTimeComponent } from '../auction-time/auction-time.component';
import { GoalStudentCardComponent } from './goal-student-card.component';

const NOW = Date.parse('2026-11-05T12:00:00Z');
const HOUR = 3_600_000;
/** A deadline of the platform clock (UTC) this many ms from `NOW`. */
const closesIn = (ms: number): string => new Date(NOW + ms).toISOString().slice(0, 19);

const goal: GoalSummary = {
  goalId: 12,
  title: 'Sesión de práctica extra',
  status: 'OPEN',
  benefitType: 'ITEM',
  rewardItem: { customName: 'Escudo del parcial', customDescription: 'Absorbe 2 fallos.' },
  contributionMode: 'FIXED',
  targetAmount: 2500,
  confirmedAmount: 1750,
  progressPercent: 70,
  contributorsCount: 5,
  closesAt: closesIn(24 * HOUR),
  remainingSeconds: 86_400,
};

describe('GoalStudentCardComponent', () => {
  let fixture: ComponentFixture<GoalStudentCardComponent>;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const show = (patch: Partial<GoalSummary> = {}): void => {
    fixture.componentRef.setInput('goal', { ...goal, ...patch });
    fixture.detectChanges();
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [GoalStudentCardComponent],
      providers: [provideRouter([]), provideSpanishI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(GoalStudentCardComponent);
    fixture.componentRef.setInput('courseId', 'course-1');
    fixture.componentRef.setInput('now', NOW);
    show();
  });

  it('names the goal, its status and how many contributed', () => {
    expect(host().querySelector('.name')?.textContent).toContain('Sesión de práctica extra');
    expect(host().querySelector('.badges')?.textContent).toContain('Abierta');
    expect(host().querySelector('.badges')?.textContent).toContain('5 aportantes');
    expect(host().querySelector('.shared')?.textContent).toContain('Meta compartida');
  });

  it('shows the confirmed progress with what is missing, as a named progress bar', () => {
    const progress = host().querySelector('.progress')?.textContent ?? '';
    expect(progress).toContain('70%');
    expect(progress).toContain('1.750 / 2.500 monedas');
    expect(progress).toContain('Faltan 750 monedas');

    const bar = fixture.debugElement.query(By.directive(GenericProgress))
      .componentInstance as GenericProgress;
    expect(bar.value()).toBe(70);
  });

  it('counts down to the deadline of the platform, with the stage named by a badge', () => {
    const time = fixture.debugElement.query(By.directive(AuctionTimeComponent))
      .componentInstance as AuctionTimeComponent;

    expect(time.auction().endsAt).toBe(new Date(NOW + 24 * HOUR).toISOString());
    expect(host().querySelector('app-countdown')).toBeTruthy();
    expect(host().querySelector('app-auction-time .stage')).toBeTruthy();
    // The goal has no opening date, so a week is assumed from the end: 6 days in, one day left.
    expect(host().getAttribute('data-stage')).toBe('red');
  });

  it('says the closing date next to the link to the goal', () => {
    expect(host().querySelector('.footer .closes')?.textContent).toContain('Cierra el');
    const link = host().querySelector<HTMLAnchorElement>('a[genericButton]');
    expect(link?.getAttribute('href')).toBe('/courses/course-1/market/goals/12');
    expect(link?.textContent).toContain('Ver meta');
    expect(link?.getAttribute('aria-label')).toContain('Sesión de práctica extra');
  });

  it('renders market benefit component with item art in card layout without duplicate art', () => {
    show({
      benefitType: 'ITEM',
      rewardItem: {
        customName: 'Escudo Dorado',
        customDescription: 'Protege contra fallas',
        itemType: 'SHIELD',
        configuration: { charges: 3, applicableChallenges: 'ALL' },
        iconShape: 2,
        iconVariant: 'ruby',
      },
    });

    expect(host().querySelector('.benefit-box app-market-benefit')).toBeTruthy();
    expect(host().querySelector('.benefit-box .name')?.textContent).toBe('Escudo Dorado');
    expect(host().querySelector('.benefit-box .summary')?.textContent).toContain('Cargas: 3');
    expect(host().querySelector('.art app-item-art')).toBeTruthy();
    expect(host().querySelector('.benefit-box app-item-art')).toBeNull();
    expect(host().querySelectorAll('app-item-art')).toHaveLength(1);
  });

  it('renders market benefit component with external badge without duplicate trophy in card layout', () => {
    show({
      benefitType: 'EXTERNAL',
      externalBenefit: { title: 'Punto adicional', description: 'Para el parcial' },
    });

    expect(host().querySelector('.benefit-box app-market-benefit')).toBeTruthy();
    expect(host().querySelector('.benefit-box .name')?.textContent).toBe('Punto adicional');
    expect(itemIconKinds(fixture, '.benefit-box')).toEqual([]);
    expect(itemIconKinds(fixture)).toEqual(['trophy']);
    expect(itemIconKinds(fixture, '.art')).toEqual(['trophy']);
  });

  it('draws the icon picked for an external benefit in the art band', () => {
    show({
      benefitType: 'EXTERNAL',
      externalBenefit: { title: 'Punto adicional', icon: 'chest-hearts' },
    });

    expect(itemIconKinds(fixture)).toEqual(['chest-hearts']);
    expect(itemIconKinds(fixture, '.art')).toEqual(['chest-hearts']);
  });

  it('shows the reward of an item as one compact line in row layout: no second icon, no description', () => {
    fixture.componentRef.setInput('layout', 'row');
    show({
      benefitType: 'ITEM',
      rewardItem: {
        customName: 'Escudo Base',
        customDescription: 'Una descripcion muy larga que no debe verse en la fila',
        itemType: 'SHIELD',
        configuration: { charges: 1, applicableChallenges: 'ALL' },
        iconShape: 2,
        iconVariant: 'ruby',
      },
    });

    const box = host().querySelector('.benefit-box');
    expect(box?.querySelector('.benefit.is-inline')).toBeTruthy();
    expect(box?.querySelector('app-item-art, generic-item-icon')).toBeNull();
    expect(box?.querySelector('.description')).toBeNull();
    expect(box?.querySelector('.info')?.getAttribute('title')).toContain('Escudo Base · Cargas: 1');
    // The big art on the left is the only item icon of the row.
    expect(host().querySelectorAll('app-item-art')).toHaveLength(1);
  });

  it('lists the benefit in one line of the card from what the list sends', () => {
    expect(host().querySelector('.reward')?.textContent).toContain('Absorbe 2 fallos.');

    show({ rewardItem: null, benefitType: 'EXTERNAL', externalBenefit: { title: 'Clase extra' } });
    expect(host().querySelector('.reward')?.textContent).toContain('Clase extra');

    show({ rewardItem: null, externalBenefit: null });
    expect(host().querySelector('.reward')).toBeNull();
  });

  it('turns grey and says it ended once the goal is not open any more', () => {
    show({ status: 'FUNDED' });

    expect(host().getAttribute('data-stage')).toBe('closed');
    expect(host().querySelector('app-countdown')).toBeNull();
    expect(host().querySelector('app-auction-time')?.textContent).toContain('Finalizada');
    expect(host().querySelector('.badges')?.textContent).toContain('Cumplida');
    // It was funded before its date: it never "closed on" that day.
    expect(host().querySelector('.footer .closes')?.textContent).toContain(
      'Terminó antes del cierre',
    );
  });

  it('is a row of the list in row layout, with the benefit and the mode under the title', () => {
    fixture.componentRef.setInput('layout', 'row');
    fixture.detectChanges();

    expect(host().querySelector('.goal.is-row')).toBeTruthy();
    expect(host().querySelector('.badges')?.textContent).toContain('Ítem para quienes aportan');
    expect(host().querySelector('.meta')?.textContent).toContain('5 aportantes · Cuota fija');
    expect(host().querySelector('.shared')).toBeNull();
    expect(host().querySelector('.footer .closes')).toBeNull();
  });

  it('opens the goal on a click anywhere on the card, not on its own link', () => {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    host().querySelector<HTMLElement>('.name')?.click();
    expect(navigate).toHaveBeenCalledWith(['/courses', 'course-1', 'market', 'goals', '12']);

    navigate.mockClear();
    const link = host().querySelector<HTMLElement>('a[genericButton]');
    fixture.debugElement.triggerEventHandler('click', { target: link });
    expect(navigate).not.toHaveBeenCalled();
  });

  it('tells the own contribution only when the list sends it', () => {
    expect(host().querySelector('.mine')).toBeNull();

    fixture.componentRef.setInput('myContribution', {
      confirmedAmount: 150,
      pendingAmount: 0,
      status: 'CONFIRMED',
      remainingAllowance: 100,
    });
    fixture.detectChanges();
    expect(host().querySelector('.mine')?.textContent).toContain('Tu aporte: 150 monedas');
  });

  describe('a goal that is not open (Task-11815)', () => {
    /** The card reads its clock from `now`; `goal` closes 24 hours after `NOW`. */
    function showClosed(patch: Partial<GoalSummary>, now = NOW): string {
      fixture.componentRef.setInput('now', now);
      show({ remainingSeconds: 0, ...patch });
      return host().textContent ?? '';
    }

    it('shows the closing date once that date has passed', () => {
      const text = showClosed({ status: 'FUNDED' }, NOW + 48 * HOUR);
      expect(text).toContain('Cerró el');
      expect(text).not.toContain('quedan');
    });

    it('does not invent a closing date for a cancelled goal whose date has not come', () => {
      const text = showClosed({ status: 'CANCELLED' });
      expect(text).toContain('Se canceló antes del cierre');
      expect(text).not.toContain('Cerró el');
    });

    it('keeps a cancelled goal as cancelled once its scheduled date has passed', () => {
      const text = showClosed({ status: 'CANCELLED' }, NOW + 48 * HOUR);
      expect(text).toContain('Se canceló');
      expect(text).not.toContain('Cerró el');
      expect(text).not.toContain('antes del cierre');
    });

    it('does not invent a closing date for a funded goal that ended before its date', () => {
      const text = showClosed({ status: 'FUNDED' });
      expect(text).toContain('Terminó antes del cierre');
      expect(text).not.toContain('Cerró el');
    });
  });

  it('shows "<1%" and a visible minimum bar when confirmed > 0 rounds to 0% (A18)', () => {
    show({ confirmedAmount: 134, targetAmount: 676767, progressPercent: 0 });
    const progress = host().querySelector('.progress')?.textContent ?? '';
    expect(progress).toContain('<1%');
    expect(progress).not.toContain('(0%)');

    const bar = fixture.debugElement.query(By.directive(GenericProgress))
      .componentInstance as GenericProgress;
    expect(bar.value()).toBeGreaterThan(0);
  });
});
