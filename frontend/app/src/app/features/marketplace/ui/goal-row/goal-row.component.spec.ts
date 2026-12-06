import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';

import { describe, expect, it } from 'vitest';

import { GenericBadge } from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { GoalSummary } from '../../data-access/course-goals-manage.models';
import { GoalRowComponent } from './goal-row.component';

/** A month before the goal closes: far from any closing warning. */
const NOW = new Date(Date.UTC(2026, 10, 1, 12, 0, 0));

const GOAL: GoalSummary = {
  goalId: 42,
  title: 'Comprar proyector',
  status: 'OPEN',
  benefitType: 'ITEM',
  contributionMode: 'FREE',
  targetAmount: 12500,
  confirmedAmount: 3750,
  progressPercent: 30,
  contributorsCount: 4,
  closesAt: '2026-12-01T23:59:59',
  remainingSeconds: 7200,
};

describe('GoalRowComponent', () => {
  let fixture: ComponentFixture<GoalRowComponent>;

  async function render(goal: Partial<GoalSummary> = {}, readOnly = false): Promise<HTMLElement> {
    await TestBed.configureTestingModule({
      imports: [GoalRowComponent],
      providers: [provideRouter([]), provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(GoalRowComponent);
    fixture.componentRef.setInput('courseId', 'C1');
    fixture.componentRef.setInput('goal', { ...GOAL, ...goal });
    fixture.componentRef.setInput('readOnly', readOnly);
    fixture.componentRef.setInput('now', NOW);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function squash(text: string | null | undefined): string {
    return (text ?? '').replace(/\s+/g, ' ').trim();
  }

  function badges(root: HTMLElement): string[] {
    return Array.from(root.querySelectorAll('generic-badge')).map(b => squash(b.textContent));
  }

  function actionNames(root: HTMLElement): (string | null)[] {
    return Array.from(root.querySelectorAll('.actions [aria-label]')).map(a =>
      a.getAttribute('aria-label'),
    );
  }

  it('shows the status, benefit and modality chips', async () => {
    const root = await render({ benefitType: 'EXTERNAL', contributionMode: 'FIXED' });

    expect(badges(root)).toEqual(['Abierta', 'Beneficio externo', 'Cuota fija']);
  });

  it('renders reward item benefit with icon, name, summary and description in row', async () => {
    const root = await render({
      benefitType: 'ITEM',
      rewardItem: {
        customName: 'Escudo protector',
        customDescription: 'Protege contra fallas',
        itemType: 'SHIELD',
        configuration: { charges: 2, applicableChallenges: 'ALL' },
      },
    });
    expect(root.querySelector('.goal-benefit-row app-market-benefit')).toBeTruthy();
    expect(root.querySelector('.goal-benefit-row .name')?.textContent).toBe('Escudo protector');
    expect(root.querySelector('.goal-benefit-row .summary')?.textContent).toContain('Cargas: 2');
    expect(root.querySelector('.goal-benefit-row .description')?.textContent).toBe(
      'Protege contra fallas',
    );
    expect(root.querySelectorAll('app-item-art')).toHaveLength(1);
    expect(root.querySelector('.art app-item-art')).toBeTruthy();
    expect(root.querySelector('.goal-benefit-row app-item-art')).toBeNull();
  });

  it('renders external benefit with badge and description in row', async () => {
    const root = await render({
      benefitType: 'EXTERNAL',
      externalBenefit: {
        title: 'Punto extra en parcial',
        description: 'Válido para el recuperatorio',
      },
    });
    expect(root.querySelector('.goal-benefit-row app-market-benefit')).toBeTruthy();
    expect(root.querySelector('.goal-benefit-row .name')?.textContent).toBe(
      'Punto extra en parcial',
    );
    expect(root.querySelector('.goal-benefit-row .badge-row')?.textContent).toContain(
      'Beneficio externo',
    );
    expect(root.querySelector('.goal-benefit-row generic-item-icon[kind="trophy"]')).toBeNull();
  });

  it('makes the status stand out as the only solid chip, all of them compact', async () => {
    await render({ closesAt: '2026-11-01T14:00:00' });

    const chips = fixture.debugElement
      .queryAll(By.directive(GenericBadge))
      .map(badge => badge.componentInstance as GenericBadge);
    expect(chips.map(chip => chip.appearance())).toEqual(['solid', 'soft', 'outline', 'outline']);
    expect(chips.every(chip => chip.size() === 'sm')).toBe(true);
  });

  // The goal statuses dimmed are local to the row, so a failed and a funded goal are covered too.
  it.each([
    ['CANCELLED', true],
    ['FAILED', true],
    ['OPEN', false],
    ['FUNDED', false],
  ] as const)('dims the art of a %s goal: %s', async (status, dimmed) => {
    const root = await render({ status });

    expect(root.querySelector('article')?.classList.contains('is-inactive')).toBe(dimmed);
  });

  it('flags a goal that closes soon or passed its target, like the card', async () => {
    const root = await render({
      closesAt: '2026-11-01T14:00:00',
      targetAmount: 200,
      confirmedAmount: 500,
      progressPercent: 100,
    });

    expect(badges(root)).toEqual(expect.arrayContaining(['Cierra pronto', 'Objetivo superado']));
    expect(squash(root.querySelector('.amounts')?.textContent)).toBe('500 / 200 (250%)');
  });

  it('shows the full title on hover, since a long one is cut', async () => {
    const title = 'M'.repeat(150);
    const root = await render({ title });

    const heading = root.querySelector('h2');
    expect(heading?.textContent?.trim()).toBe(title);
    expect(heading?.getAttribute('title')).toBe(title);
  });

  it('shows the progress with grouped thousands, the contributors and the closing date', async () => {
    const root = await render();
    const closesAt = TestBed.inject(RegionalFormatService).dateTime('2026-12-01T23:59:59Z');

    expect(squash(root.querySelector('.amounts')?.textContent)).toBe('3.750 / 12.500 (30%)');
    expect(root.querySelector('[role="progressbar"]')?.getAttribute('aria-valuetext')).toBe('30%');
    expect(squash(root.querySelector('.contributors')?.textContent)).toBe('4 aportantes');
    expect(root.querySelector('.closing .date')?.textContent?.trim()).toBe(closesAt);
    expect(root.querySelector('.closing .remaining')?.textContent?.trim()).toBe('quedan 30 días');
  });

  it('counts a single contributor in singular', async () => {
    const root = await render({ contributorsCount: 1 });

    expect(squash(root.querySelector('.contributors')?.textContent)).toBe('1 aportante');
  });

  it.each([
    ['ITEM', 'tone-primary'],
    ['EXTERNAL', 'tone-gold'],
  ] as const)('draws a %s benefit with its own art', async (benefitType, toneClass) => {
    const root = await render({ benefitType });

    expect(root.querySelector('.art generic-item-icon')).not.toBeNull();
    expect(root.querySelector('article')?.classList).toContain(toneClass);
  });

  it.each([
    [
      'DRAFT',
      [
        'Ver detalle: Comprar proyector',
        'Publicar meta: Comprar proyector',
        'Editar: Comprar proyector',
        'Descartar borrador: Comprar proyector',
      ],
    ],
    [
      'OPEN',
      [
        'Ver detalle: Comprar proyector',
        'Editar: Comprar proyector',
        'Cancelar meta: Comprar proyector',
      ],
    ],
    ['FUNDED', ['Ver detalle: Comprar proyector']],
  ] as const)('offers the actions of a %s goal, named after it', async (status, names) => {
    const root = await render({ status });

    expect(actionNames(root)).toEqual(names);
  });

  it('only lets a read-only professor open the detail', async () => {
    const root = await render({ status: 'DRAFT' }, true);

    expect(actionNames(root)).toEqual(['Ver detalle: Comprar proyector']);
  });

  it('links the detail and the editor of the goal', async () => {
    const root = await render();

    expect(root.querySelector('a[aria-label^="Ver detalle"]')?.getAttribute('href')).toBe(
      '/courses/C1/market/goals/42',
    );
    expect(root.querySelector('a[aria-label^="Editar"]')?.getAttribute('href')).toBe(
      '/courses/C1/market/goals/42/edit',
    );
  });

  it('reports publish, discard and cancel with the goal id', async () => {
    const root = await render({ status: 'DRAFT' });
    const emitted: string[] = [];
    fixture.componentInstance.publish.subscribe(id => emitted.push(`publish ${id}`));
    fixture.componentInstance.discard.subscribe(id => emitted.push(`discard ${id}`));
    fixture.componentInstance.cancelGoal.subscribe(id => emitted.push(`cancel ${id}`));

    root.querySelector<HTMLElement>('button[aria-label^="Publicar meta"]')?.click();
    root.querySelector<HTMLElement>('button[aria-label^="Descartar borrador"]')?.click();
    fixture.componentRef.setInput('goal', { ...GOAL, status: 'OPEN' });
    fixture.detectChanges();
    root.querySelector<HTMLElement>('button[aria-label^="Cancelar meta"]')?.click();

    expect(emitted).toEqual(['publish 42', 'discard 42', 'cancel 42']);
  });

  it('holds the mutations while one is in flight', async () => {
    const root = await render({ status: 'DRAFT' });
    fixture.componentRef.setInput('busy', true);
    fixture.detectChanges();

    const publish = root.querySelector<HTMLButtonElement>('button[aria-label^="Publicar meta"]');
    expect(publish?.disabled).toBe(true);
  });
});
