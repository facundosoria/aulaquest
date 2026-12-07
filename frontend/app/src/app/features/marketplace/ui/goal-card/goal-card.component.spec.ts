import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { RegionalFormatService } from '../../../../core/format';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { GoalSummary } from '../../data-access/course-goals-manage.models';
import { itemIconKinds } from '../../../../testing/dom.testing';
import { GoalCardComponent } from './goal-card.component';

/** A month before the mock goal closes: far from any closing warning. */
const NOW = new Date(Date.UTC(2026, 10, 1, 12, 0, 0));

describe('GoalCardComponent', () => {
  let component: GoalCardComponent;
  let fixture: ComponentFixture<GoalCardComponent>;

  const mockGoal: GoalSummary = {
    goalId: 42,
    title: 'Comprar proyector',
    status: 'OPEN',
    benefitType: 'ITEM',
    contributionMode: 'FREE',
    targetAmount: 1000,
    confirmedAmount: 400,
    progressPercent: 40,
    contributorsCount: 4,
    closesAt: '2026-12-01T23:59:59',
    remainingSeconds: 7200,
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [GoalCardComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        provideHttpClient(),
        provideHttpClientTesting(),
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(GoalCardComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('courseId', 'COURSE_PROG4_2026');
    fixture.componentRef.setInput('goal', mockGoal);
    fixture.componentRef.setInput('now', NOW);
    fixture.detectChanges();
  });

  function badgeLabels(): string[] {
    const root = fixture.nativeElement as HTMLElement;
    return Array.from(root.querySelectorAll('generic-badge')).map(
      badge => badge.textContent?.trim() ?? '',
    );
  }

  function render(goal: Partial<GoalSummary>, now: Date = NOW): HTMLElement {
    fixture.componentRef.setInput('goal', { ...mockGoal, ...goal });
    fixture.componentRef.setInput('now', now);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('renders reward item benefit with name, summary and description', () => {
    const root = render({
      benefitType: 'ITEM',
      rewardItem: {
        customName: 'Escudo protector',
        customDescription: 'Protege contra fallas',
        itemType: 'SHIELD',
        configuration: { charges: 2, applicableChallenges: 'ALL' },
      },
    });
    expect(root.querySelector('.goal-benefit-box app-market-benefit')).toBeTruthy();
    expect(root.querySelector('.goal-benefit-box .name')?.textContent).toBe('Escudo protector');
    expect(root.querySelector('.goal-benefit-box .summary')?.textContent).toContain('Cargas: 2');
    expect(root.querySelector('.goal-benefit-box .description')?.textContent).toBe(
      'Protege contra fallas',
    );
    expect(root.querySelectorAll('app-item-art')).toHaveLength(1);
    expect(root.querySelector('.goal-title-link app-item-art.goal-icon')).toBeTruthy();
    expect(root.querySelector('.goal-benefit-box app-item-art')).toBeNull();
  });

  it('draws the icon picked for an external benefit, and a trophy when none was picked', () => {
    render({ benefitType: 'EXTERNAL', externalBenefit: { title: 'Pizza', icon: 'fire' } });
    expect(itemIconKinds(fixture, '.goal-title-link')).toEqual(['fire']);

    render({ benefitType: 'EXTERNAL', externalBenefit: { title: 'Pizza', icon: null } });
    expect(itemIconKinds(fixture, '.goal-title-link')).toEqual(['trophy']);
  });

  it('renders external benefit with badge and description', () => {
    const root = render({
      benefitType: 'EXTERNAL',
      externalBenefit: {
        title: 'Punto extra en parcial',
        description: 'Válido para el recuperatorio',
      },
    });
    expect(root.querySelector('.goal-benefit-box app-market-benefit')).toBeTruthy();
    expect(root.querySelector('.goal-benefit-box .badge-row')?.textContent).toContain(
      'Beneficio externo',
    );
    expect(root.querySelector('.goal-benefit-box .name')?.textContent).toBe(
      'Punto extra en parcial',
    );
    expect(root.querySelector('.goal-benefit-box .description')?.textContent).toBe(
      'Válido para el recuperatorio',
    );
    expect(root.querySelector('.goal-benefit-box generic-item-icon[kind="trophy"]')).toBeNull();
  });

  it('renders goal title and progress, with the thousands grouped', () => {
    const native = fixture.nativeElement as HTMLElement;
    expect(native.textContent).toContain('Comprar proyector');
    expect(native.textContent).toContain('40%');
    expect(native.querySelector('.coins-progress')?.textContent?.replace(/\s+/g, ' ').trim()).toBe(
      '400 / 1.000',
    );
  });

  it('clamps a long title to two lines and shows it whole only on the title', () => {
    const title = 'W'.repeat(150);
    const root = render({ title });
    const heading = root.querySelector<HTMLElement>('.goal-title');
    if (!heading) throw new Error('No goal title');

    expect(heading.textContent?.trim()).toBe(title);
    expect(heading.getAttribute('title')).toBe(title);
    expect(root.querySelector('.goal-title-link')?.hasAttribute('title')).toBe(false);
    // An unbroken title wraps first, so the clamp can cut it at the second line.
    const style = getComputedStyle(heading);
    expect(style.overflowWrap).toBe('anywhere');
    expect(style.overflow).toBe('hidden');
    // jsdom resolves the reserved `2lh` height to pixels, so the clamp is checked instead.
    expect(style.display).toBe('-webkit-box');
    expect(style.getPropertyValue('-webkit-line-clamp')).toBe('2');
    expect(style.getPropertyValue('line-clamp')).toBe('2');
  });

  it('groups the thousands of the confirmed and target amounts (el equipo del módulo)', () => {
    fixture.componentRef.setInput('goal', {
      ...mockGoal,
      confirmedAmount: 123456789,
      targetAmount: 987654321,
    });
    fixture.detectChanges();

    const progress = (fixture.nativeElement as HTMLElement).querySelector('.coins-progress');
    expect(progress?.textContent?.replace(/\s+/g, ' ').trim()).toBe('123.456.789 / 987.654.321');
  });

  it('determines status tone correctly', () => {
    expect(component.statusTone()).toBe('primary');
  });

  /** Visible texts of the buttons and links; the menu trigger has no text and is left out. */
  function actionLabels(): string[] {
    const root = fixture.nativeElement as HTMLElement;
    return Array.from(root.querySelectorAll('.card-actions button, .card-actions a'))
      .map(action => action.textContent?.trim() ?? '')
      .filter(Boolean);
  }

  /** The entries of the "more" menu, as the card hands them to the kit dropdown. */
  function menu(): { id: string; label: string; danger?: boolean }[] {
    return component.menuItems();
  }

  function clickAction(label: string): void {
    const root = fixture.nativeElement as HTMLElement;
    Array.from(root.querySelectorAll<HTMLButtonElement>('button'))
      .find(button => button.textContent?.trim() === label)
      ?.click();
  }

  it('moves cancelling an OPEN goal to the menu in red; no destructive button stays in view (P8)', () => {
    let cancelledId: number | null = null;
    component.cancelGoal.subscribe(id => (cancelledId = id));

    expect(actionLabels()).toEqual([]);
    expect(menu()).toEqual([
      { id: 'viewDetail', label: 'Ver detalle' },
      { id: 'edit', label: 'Editar' },
      { id: 'cancel', label: 'Cancelar meta', danger: true },
    ]);

    component.pick(menu()[2]);
    expect(cancelledId).toBe(42);
  });

  it('keeps only publishing in view on a DRAFT goal; discarding goes last and in red', () => {
    fixture.componentRef.setInput('goal', { ...mockGoal, status: 'DRAFT' });
    fixture.detectChanges();
    let publishedId: number | null = null;
    let discardedId: number | null = null;
    component.publish.subscribe(id => (publishedId = id));
    component.discard.subscribe(id => (discardedId = id));

    expect(actionLabels()).toEqual(['Publicar meta']);
    expect(menu()).toEqual([
      { id: 'viewDetail', label: 'Ver detalle' },
      { id: 'edit', label: 'Editar' },
      { id: 'discardDraft', label: 'Descartar borrador', danger: true },
    ]);

    clickAction('Publicar meta');
    component.pick(menu()[2]);
    expect(publishedId).toBe(42);
    expect(discardedId).toBe(42);
  });

  it('emits detail and edit requests without navigating from the card', () => {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const view = vi.fn();
    const edit = vi.fn();
    component.viewDetail.subscribe(view);
    component.edit.subscribe(edit);
    component.pick(menu()[0]);
    component.pick(menu()[1]);
    expect(view).toHaveBeenCalledWith(42);
    expect(edit).toHaveBeenCalledWith(42);
    expect(navigate).not.toHaveBeenCalled();
  });

  it('makes the whole card open the editor while the goal can be edited', () => {
    fixture.componentRef.setInput('goal', { ...mockGoal, status: 'OPEN' });
    fixture.detectChanges();
    const link = (fixture.nativeElement as HTMLElement).querySelector('a.goal-title-link');
    expect(link?.getAttribute('href')).toBe('/courses/COURSE_PROG4_2026/market/goals/42/edit');
  });

  it('makes the whole card a link to the goal detail once it can no longer be edited', () => {
    fixture.componentRef.setInput('goal', { ...mockGoal, status: 'CANCELLED' });
    fixture.detectChanges();
    const link = (fixture.nativeElement as HTMLElement).querySelector('a.goal-title-link');
    expect(link?.getAttribute('href')).toBe('/courses/COURSE_PROG4_2026/market/goals/42');
  });

  it('turns only the pressed action into its busy text while the card is busy', () => {
    fixture.componentRef.setInput('goal', { ...mockGoal, status: 'DRAFT' });
    fixture.detectChanges();

    clickAction('Publicar meta');
    fixture.componentRef.setInput('busy', true);
    fixture.detectChanges();

    expect(actionLabels()).toContain('Publicando…');
    expect(actionLabels()).not.toContain('Publicar meta');

    fixture.componentRef.setInput('busy', false);
    fixture.detectChanges();

    expect(actionLabels()).toContain('Publicar meta');
    expect(actionLabels()).not.toContain('Publicando…');
  });

  it.each(['FUNDED', 'SETTLING', 'FAILED', 'CANCELLED', 'FORFEITING'] as const)(
    'offers no mutation on a %s goal',
    status => {
      fixture.componentRef.setInput('goal', { ...mockGoal, status });
      fixture.detectChanges();

      expect(actionLabels()).not.toContain('Editar');
      expect(actionLabels()).not.toContain('Cancelar meta');
      expect(actionLabels()).not.toContain('Publicar meta');
    },
  );

  function remainingText(): string | undefined {
    const root = fixture.nativeElement as HTMLElement;
    return root.querySelector('.deadline-remaining')?.textContent?.trim();
  }

  it('labels the contributors count with translated copy', () => {
    const root = fixture.nativeElement as HTMLElement;
    const contributors = root.querySelector('.contributors')?.textContent?.replace(/\s+/g, ' ');

    expect(contributors?.trim()).toBe('Aportantes: 4');
  });

  it('shows the closing date read as UTC, next to the time left on the given clock', () => {
    const expectedDate = TestBed.inject(RegionalFormatService).dateTime('2026-12-01T23:59:59Z');
    const native = fixture.nativeElement as HTMLElement;

    expect(native.textContent).toContain(expectedDate);
    expect(remainingText()).toBe('(quedan 30 días)');
  });

  it('says one day, not hours, between 24 and 48 hours before closing', () => {
    render({}, new Date(Date.UTC(2026, 10, 30, 21, 59, 59)));

    expect(remainingText()).toBe('(queda 1 día)');
  });

  describe('closing state of an OPEN goal (issue #11155)', () => {
    it('shows no closing badge while more than 24 hours remain', () => {
      expect(badgeLabels()).not.toContain('Cierra pronto');
      expect(badgeLabels()).not.toContain('Cierre en proceso');
    });

    it('flags a goal closing within 24 hours and keeps the countdown in hours', () => {
      render({}, new Date(Date.UTC(2026, 11, 1, 18, 0, 0)));

      expect(badgeLabels()).toContain('Cierra pronto');
      expect(remainingText()).toBe('(quedan 5 horas)');
    });

    it('uses the singular for the last full hour and says less than an hour below it', () => {
      render({}, new Date(Date.UTC(2026, 11, 1, 22, 44, 59)));
      expect(remainingText()).toBe('(queda 1 hora)');

      render({}, new Date(Date.UTC(2026, 11, 1, 23, 30, 0)));
      expect(remainingText()).toBe('(queda menos de 1 hora)');
    });

    it('flags an OPEN goal past its deadline as closing, without a countdown', () => {
      const native = render({ remainingSeconds: 0 }, new Date(Date.UTC(2026, 11, 2, 0, 30, 0)));

      expect(badgeLabels()).toContain('Cierre en proceso');
      expect(badgeLabels()).not.toContain('Cierra pronto');
      expect(native.querySelector('.deadline')?.textContent).not.toContain('queda');
      expect(remainingText()).toBeUndefined();
    });

    it('moves to the next state when the clock ticks, without a new goal', () => {
      render({}, new Date(Date.UTC(2026, 11, 1, 23, 0, 0)));
      expect(badgeLabels()).toContain('Cierra pronto');

      fixture.componentRef.setInput('now', new Date(Date.UTC(2026, 11, 2, 0, 0, 0)));
      fixture.detectChanges();
      expect(badgeLabels()).toContain('Cierre en proceso');
    });

    it.each(['DRAFT', 'SETTLING', 'FUNDED', 'FAILED', 'CANCELLED'] as const)(
      'shows no closing badge on a %s goal past its deadline',
      status => {
        render({ status }, new Date(Date.UTC(2026, 11, 2, 0, 30, 0)));

        expect(badgeLabels()).not.toContain('Cierre en proceso');
        expect(badgeLabels()).not.toContain('Cierra pronto');
      },
    );
  });

  describe('goal over its target (issue #11155)', () => {
    it('shows no over-target badge when the target is reached exactly', () => {
      render({ confirmedAmount: 1000, progressPercent: 100 });

      expect(badgeLabels()).not.toContain('Objetivo superado');
    });

    it('flags it and shows the real percentage on the label and the progress bar', () => {
      const native = render({ targetAmount: 200, confirmedAmount: 500, progressPercent: 100 });
      const progress = native.querySelector('[role="progressbar"]');

      expect(badgeLabels()).toContain('Objetivo superado');
      expect(native.querySelector('.percent')?.textContent?.trim()).toBe('250%');
      expect(progress?.getAttribute('aria-valuetext')).toBe('250%');
    });
  });

  it('renders generic-progress with accessible label and valueText (Finding 14)', () => {
    const root = fixture.nativeElement as HTMLElement;
    const progressEl = root.querySelector('[role="progressbar"]');
    expect(progressEl).toBeTruthy();
    expect(progressEl?.getAttribute('aria-label')).toBe('Progreso de la meta');
    expect(progressEl?.getAttribute('aria-valuetext')).toBe('40%');
  });
});
