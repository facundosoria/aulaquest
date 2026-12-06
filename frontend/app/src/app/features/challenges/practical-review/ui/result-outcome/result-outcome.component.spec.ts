import { provideSystemSettingsTesting } from '../../../../../core/config/system-settings/system-settings.testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { describe, expect, it, vi } from 'vitest';

import { By } from '@angular/platform-browser';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { MotorExperienceBreakdown } from '../../data-access/attempt-feedback.models';
import { BreakdownRow, ResultBreakdown } from '../../data-access/attempt-feedback.rules';
import { RectificationPublicationRequest } from '../../data-access/code-review.models';
import { ResultBreakdownComponent } from '../result-breakdown/result-breakdown.component';
import { ResultOutcomeComponent } from './result-outcome.component';

const row = (patch: Partial<BreakdownRow>): BreakdownRow => ({
  id: 'CORRECTNESS',
  dimension: 'CORRECTNESS',
  label: null,
  description: null,
  grader: 'automatic',
  measuredBy: 'SANDBOX',
  state: 'graded',
  weight: 50,
  configuredWeight: null,
  score: 90,
  contribution: 45,
  minimum: 60,
  belowMinimum: false,
  cappedByCorrectness: false,
  testsPassed: 9,
  testsTotal: 10,
  failedCases: [],
  suites: [],
  components: [],
  avgExecutionTimeMs: null,
  avgRamKb: null,
  timedOutCount: null,
  summaries: [],
  feedback: null,
  scoringGuidance: null,
  feedbackLanguage: null,
  findings: [],
  styleChecks: null,
  ...patch,
});

const passed: ResultBreakdown = {
  kind: 'criteria',
  total: 86.5,
  passingThreshold: 60,
  thresholdInclusive: false,
  minimumsMet: true,
  rows: [
    row({}),
    row({
      id: 'STYLE',
      dimension: 'STYLE',
      weight: 50,
      score: 83,
      contribution: 41.5,
      minimum: 70,
    }),
  ],
};

const experience: MotorExperienceBreakdown = {
  totalAwarded: 100,
  rows: [
    { rowId: 'dimension-CORRECTNESS', xpAwarded: 30 },
    { rowId: 'dimension-STYLE', xpAwarded: 30 },
  ],
  modifiers: [
    { type: 'DAILY_STREAK_BOOST', bonusXp: 10, streakLength: 12, boostPercent: 10 },
    { type: 'CHALLENGE_STREAK_BOOST', bonusXp: 15, streakLength: 6, boostPercent: 15 },
    { type: 'ITEM_XP_BOOST', effect: 'XP', multiplier: 1.25, bonusXp: 15 },
  ],
};

const render = (patch: Record<string, unknown> = {}): ComponentFixture<ResultOutcomeComponent> => {
  TestBed.configureTestingModule({
    imports: [ResultOutcomeComponent],
    providers: [provideSystemSettingsTesting(), provideSpanishI18n()],
  });
  const fixture = TestBed.createComponent(ResultOutcomeComponent);
  const inputs: Record<string, unknown> = {
    breakdown: passed,
    verdict: 'PASSED',
    score: 86.5,
    maxScore: 100,
    experience: 100,
    maxExperience: 100,
    experienceBreakdown: experience,
    ...patch,
  };
  for (const [key, value] of Object.entries(inputs)) {
    fixture.componentRef.setInput(key, value);
  }
  fixture.detectChanges();
  return fixture;
};

describe('ResultOutcomeComponent', () => {
  it('explains life-loss and recovery penalties by their reported cause', () => {
    const fixture = render({
      experienceBreakdown: {
        totalAwarded: 60,
        rows: [],
        modifiers: [
          { type: 'LIFE_LOSS_PENALTY', bonusXp: -40, penaltyPercent: 15 },
          { type: 'RECOVERY_PENALTY', bonusXp: -10, penaltyPercent: 5 },
        ],
      },
    });
    const labels = fixture.componentInstance.adjustmentLines().map(item => item.label);
    expect(labels[0]).toContain('reintentos: vida perdida en un intento anterior');
    expect(labels[0]).toContain('15');
    expect(labels[1]).toContain('recuperaciones');
    const icons = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll(
        '[data-testid="adjustment-list"] .adjustment-icon',
      ),
    ).map(icon => icon.getAttribute('data-icon'));
    expect(icons).toEqual(['heart-empty', 'arrow-down']);
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('#outcome-boosts-panel generic-card'),
    ).not.toBeNull();
  });
  it('no longer explains the grade with the old adjustment callout', () => {
    const fixture = render({ rectified: true, score: 70, breakdown: { ...passed, total: 70 } });
    expect(fixture.componentInstance.originalCriteriaTotal()).toBe(86.5);
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain(
      'Puntaje original de los criterios',
    );
  });
  it('states the verdict and the reward of a passed attempt', () => {
    const component = render().componentInstance;

    expect(component.verdictLabel()).toBe('Aprobaste el desafío.');
    expect(component.resultText()).toBe('86,5');
    expect(component.experienceText()).toBe('+100');
    expect(component.criteriaSummary()).toBe('2 de 2 sobre el mínimo');
    expect(component.criteriaSubtotal()).toBe('60 XP');
  });

  it('draws one segment per criterion and one per boost, with the backend split', () => {
    const component = render().componentInstance;

    expect(component.segments().map(segment => segment.id)).toEqual([
      'CORRECTNESS',
      'STYLE',
      'item-xp-boost',
      'daily-streak',
      'challenge-streak',
    ]);
    expect(component.segments().filter(segment => segment.striped)).toHaveLength(3);
    expect(component.boostsSummary()).toBe('3 activos');
    expect(component.boostSubtotal()).toBe('+40 XP');
    expect(component.rewardFormula()).toBe('60 XP de criterios + 40 XP de ítems = 100 XP');
  });

  it('fills outcome-bar proportionally to maxExperience and communicates it in aria-label', () => {
    const fixture = render({
      experience: 190,
      maxExperience: 250,
      experienceBreakdown: {
        totalAwarded: 190,
        rows: [
          { rowId: 'dimension-CORRECTNESS', xpAwarded: 100 },
          { rowId: 'dimension-STYLE', xpAwarded: 90 },
        ],
        modifiers: [],
      },
    });
    const host = fixture.nativeElement as HTMLElement;
    const fill = host.querySelector<HTMLElement>('app-xp-bar.outcome-bar .bar-fill');
    const bar = host.querySelector<HTMLElement>('app-xp-bar.outcome-bar .bar');

    expect(fill?.style.width).toBe('76%');
    expect(bar?.getAttribute('aria-label')).toContain('190 de 250 XP');
  });

  it('omits the stacked bar and mini bars when the attempt failed', () => {
    const failed: ResultBreakdown = {
      ...passed,
      total: 45,
      minimumsMet: false,
      rows: [row({ score: 50, contribution: 25, belowMinimum: true })],
    };
    const fixture = render({ breakdown: failed, verdict: 'FAILED', score: 45 });
    const component = fixture.componentInstance;
    const host = fixture.nativeElement as HTMLElement;

    expect(component.verdictLabel()).toBe('No aprobaste el desafío.');
    expect(component.segments()).toEqual([]);
    expect(host.querySelector('app-xp-bar')).toBeNull();
    expect(host.querySelector('.mini-bars')).toBeNull();
    expect(component.criteriaSubtotal()).toBe('45 / 100 pts');
  });

  it.each([
    ['ALREADY_APPROVED', 'ya habías aprobado este desafío'],
    ['IDE_TUTORIAL', 'Este desafío es el tutorial del IDE'],
  ])('explains a reward the Motor suppressed with %s', (reason, text) => {
    const fixture = render({ experience: 0, rewardsSuppressionReason: reason });

    const reward = fixture.debugElement.query(By.css('.metric-reward'))
      .nativeElement as HTMLElement;

    expect(reward.textContent).toContain(text);
  });

  it('says plainly that no XP was earned when the Motor gives no reason', () => {
    const fixture = render({ experience: 0, rewardsSuppressionReason: null });

    expect(fixture.componentInstance.noExperienceKey()).toBe(
      'practicalReview.resultSummary.noExperience',
    );
  });

  it('shows the XP the backend did not report as unknown, never as zero', () => {
    const component = render({
      experienceBreakdown: { totalAwarded: 100, rows: [], modifiers: [] },
      experience: 100,
    }).componentInstance;

    expect(component.criteriaSubtotal()).toBeNull();
    expect(component.boostsSummary()).toBe('Sin modificadores');
    expect(component.segments()).toEqual([]);
  });

  it('handles 3/0 (3 criteria, 0 boosts) without barGroups and with exact formula', () => {
    const threeRows: ResultBreakdown = {
      ...passed,
      rows: [
        row({ id: 'c1', dimension: null, label: 'C1', weight: 40 }),
        row({ id: 'c2', dimension: null, label: 'C2', weight: 35 }),
        row({ id: 'c3', dimension: null, label: 'C3', weight: 25 }),
      ],
    };
    const fixture = render({
      breakdown: threeRows,
      experience: 60,
      maxExperience: 200,
      experienceBreakdown: {
        totalAwarded: 60,
        rows: [
          { rowId: 'criterion-c1', xpAwarded: 25 },
          { rowId: 'criterion-c2', xpAwarded: 20 },
          { rowId: 'criterion-c3', xpAwarded: 15 },
        ],
        modifiers: [],
      },
    });
    const component = fixture.componentInstance;

    expect(component.segments()).toHaveLength(3);
    expect(component.barGroups().map(g => `${g.label}:${g.xpText}`)).toEqual(['Criterios:60']);
    expect(component.boostsSummary()).toBe('Sin modificadores');
    expect(component.rewardFormula()).toBe('60 XP de criterios = 60 XP');
    const segments = (fixture.nativeElement as HTMLElement).querySelectorAll('.segment');
    expect(segments).toHaveLength(3);
    // 25 of 60 XP, as a share of a thousand.
    expect(Number((segments[0] as HTMLElement).style.flexGrow)).toBeCloseTo((25 / 60) * 1000, 3);
  });

  it('handles 8/3 (8 criteria, 3 boosts) with aligned barGroups', () => {
    const eightRows: ResultBreakdown = {
      ...passed,
      rows: Array.from({ length: 8 }, (_, i) =>
        row({ id: `c${i + 1}`, dimension: null, label: `C${i + 1}`, weight: 12.5 }),
      ),
    };
    const component = render({
      breakdown: eightRows,
      experience: 100,
      experienceBreakdown: {
        totalAwarded: 100,
        rows: [12, 9, 9, 6, 6, 6, 6, 6].map((xpAwarded, i) => ({
          rowId: `criterion-c${i + 1}`,
          xpAwarded,
        })),
        modifiers: experience.modifiers,
      },
    }).componentInstance;

    expect(component.segments()).toHaveLength(11);
    expect(component.barGroups().map(g => `${g.label}:${g.xpText}`)).toEqual([
      'Criterios:60',
      'Boosts:+40',
    ]);
    expect(component.rewardFormula()).toBe('60 XP de criterios + 40 XP de ítems = 100 XP');
  });

  it('handles 15/6 (15 criteria + 6 boosts) without dropping segments or overflowing', () => {
    const fifteenRows: ResultBreakdown = {
      ...passed,
      rows: Array.from({ length: 15 }, (_, i) =>
        row({ id: `c${i + 1}`, dimension: null, label: `C${i + 1}`, weight: 6.6 }),
      ),
    };
    const fixture = render({
      breakdown: fifteenRows,
      experience: 140,
      maxExperience: 300,
      experienceBreakdown: {
        totalAwarded: 140,
        rows: Array.from({ length: 15 }, (_, i) => ({
          rowId: `criterion-c${i + 1}`,
          xpAwarded: i < 10 ? 5 : 4,
        })),
        modifiers: [
          ...experience.modifiers,
          { type: 'DAILY_GOAL', bonusXp: 10, streakLength: 3, bonusCoins: 2 },
          { type: 'DAILY_STREAK', bonusXp: 10, streakLength: 5, bonusCoins: 3 },
          { type: 'CHALLENGE_STREAK', bonusXp: 10, streakLength: 4, bonusCoins: 2 },
        ],
      },
    });
    const component = fixture.componentInstance;

    expect(component.boosts()).toHaveLength(6);
    expect(component.segments()).toHaveLength(21);
    expect((fixture.nativeElement as HTMLElement).querySelectorAll('.segment')).toHaveLength(21);
    expect(component.rewardFormula()).toBe('70 XP de criterios + 70 XP de ítems = 140 XP');
  });

  it('treats missing row XP as incomplete even if remaining rows sum to totalAwarded', () => {
    const threeRows: ResultBreakdown = {
      ...passed,
      rows: [
        row({ id: 'c1', dimension: null, label: 'C1', weight: 40 }),
        row({ id: 'c2', dimension: null, label: 'C2', weight: 35 }),
        row({ id: 'c3', dimension: null, label: 'C3', weight: 25 }),
      ],
    };
    const fixture = render({
      breakdown: threeRows,
      experience: 60,
      experienceBreakdown: {
        totalAwarded: 60,
        rows: [
          { rowId: 'criterion-c1', xpAwarded: 35 },
          { rowId: 'criterion-c2', xpAwarded: 25 },
        ],
        modifiers: [],
      },
    });
    const component = fixture.componentInstance;

    expect(component.criteriaSubtotal()).toBeNull();
    expect(component.exactBarMatch()).toBe(false);
    expect(component.segments()).toEqual([]);
    expect(component.rewardFormula()).toBeNull();
    expect(component.rewardDiscrepancy()).toContain('60 XP');
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('[data-testid="reward-discrepancy"]'),
    ).not.toBeNull();
  });

  it('handles FAILED with 1 criterion below minimum and locks boosts as non-collapsible', () => {
    const failedOne: ResultBreakdown = {
      ...passed,
      total: 65,
      minimumsMet: false,
      rows: [
        row({ id: 'c1', dimension: null, label: 'C1', belowMinimum: true, score: 40 }),
        row({ id: 'c2', dimension: null, label: 'C2', belowMinimum: false, score: 80 }),
        row({ id: 'c3', dimension: null, label: 'C3', belowMinimum: false, score: 85 }),
      ],
    };
    const fixture = render({
      breakdown: failedOne,
      verdict: 'FAILED',
      score: 65,
      experience: 0,
      experienceBreakdown: { totalAwarded: 0, rows: [], modifiers: [] },
    });
    const component = fixture.componentInstance;
    const host = fixture.nativeElement as HTMLElement;

    expect(component.criteriaSummary()).toBe('1 de 3 bajo el mínimo');
    expect(host.querySelector('.mini-bars')).toBeNull();
    expect(host.querySelector('.metric-muted')?.textContent?.trim()).toBe('Sin XP');
    expect(component.boostsLocked()).toBe(true);
    expect(component.boostsSummary()).toBe('No aplican al desaprobar');
    expect(component.boostSubtotal()).toBe('—');
    expect(host.querySelector('.boost-lock')).not.toBeNull();
  });

  it('handles FAILED with all criteria below minimum and preserves real backend XP', () => {
    const failedAll: ResultBreakdown = {
      ...passed,
      total: 45,
      minimumsMet: false,
      rows: [
        row({ id: 'c1', dimension: null, label: 'C1', belowMinimum: true, score: 50 }),
        row({ id: 'c2', dimension: null, label: 'C2', belowMinimum: true, score: 45 }),
        row({ id: 'c3', dimension: null, label: 'C3', belowMinimum: true, score: 30 }),
      ],
    };
    const component = render({
      breakdown: failedAll,
      verdict: 'FAILED',
      score: 45,
      experience: 20,
      experienceBreakdown: {
        totalAwarded: 20,
        rows: [
          { rowId: 'criterion-c1', xpAwarded: 10 },
          { rowId: 'criterion-c2', xpAwarded: 6 },
          { rowId: 'criterion-c3', xpAwarded: 4 },
        ],
        modifiers: [{ type: 'ITEM_XP_BOOST', effect: 'BOOST_XP', multiplier: 2, bonusXp: 0 }],
      },
    }).componentInstance;

    expect(component.criteriaSummary()).toBe('3 de 3 bajo el mínimo');
    expect(component.experienceText()).toBe('+20');
    expect(component.boostsSummary()).toBe('Ítems no aplicados al desaprobar');
    expect(component.boostSubtotal()).toBe('—');
  });

  it('handles signed modifiers (AI_ADJUSTMENT, CAP) in the bar and formula when totals match', () => {
    const fixture = render({
      experience: 75,
      experienceBreakdown: {
        totalAwarded: 75,
        rows: [
          { rowId: 'dimension-CORRECTNESS', xpAwarded: 30 },
          { rowId: 'dimension-STYLE', xpAwarded: 30 },
        ],
        modifiers: [
          { type: 'ITEM_XP_BOOST', effect: 'XP', multiplier: 1.5, bonusXp: 30 },
          { type: 'AI_ADJUSTMENT', aiUsageScore: 40, bonusXp: -10 },
          { type: 'CAP', bonusXp: -5 },
        ],
      },
    });
    const component = fixture.componentInstance;

    expect(component.exactBarMatch()).toBe(true);
    expect(component.segments()).toHaveLength(3);
    expect(component.barGroups().map(g => `${g.label}:${g.xpText}`)).toEqual([
      'Criterios:60',
      'Boosts:+30',
      'Penalizaciones:−15',
    ]);
    expect(component.rewardFormula()).toBe(
      '60 XP de criterios + 30 XP de ítems − 15 XP de ajustes = 75 XP',
    );
    expect(component.rewardDiscrepancy()).toBeNull();
    expect(component.adjustmentLines().map(a => a.xp)).toEqual([-10, -5]);
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('[data-testid="reward-discrepancy"]'),
    ).toBeNull();
  });

  it('hides the bar and formula on unexplained breakdown disagreement', () => {
    const component = render({
      experience: 85,
      experienceBreakdown: {
        totalAwarded: 85,
        rows: [
          { rowId: 'dimension-CORRECTNESS', xpAwarded: 30 },
          { rowId: 'dimension-STYLE', xpAwarded: 30 },
        ],
        modifiers: [{ type: 'ITEM_XP_BOOST', effect: 'XP', multiplier: 2, bonusXp: 40 }],
      },
    }).componentInstance;

    expect(component.exactBarMatch()).toBe(false);
    expect(component.segments()).toEqual([]);
    expect(component.rewardFormula()).toBeNull();
    expect(component.rewardDiscrepancy()).toContain('85 XP');
  });

  it('handles decimal backend XP with float precision and includes 0 XP criteria segments', () => {
    const decimalXps = [29.38, 52.44, 44.21, 10.65, 0, 7.21, 10.47, 4.37, 0, 31.27];
    const tenRows: ResultBreakdown = {
      ...passed,
      rows: decimalXps.map((_, i) =>
        row({ id: `c${i + 1}`, dimension: null, label: `C${i + 1}`, weight: 10 }),
      ),
    };
    const fixture = render({
      breakdown: tenRows,
      experience: 190,
      experienceBreakdown: {
        totalAwarded: 190,
        rows: decimalXps.map((xpAwarded, i) => ({
          rowId: `criterion-c${i + 1}`,
          xpAwarded,
        })),
        modifiers: [],
      },
    });
    const component = fixture.componentInstance;

    expect(component.exactBarMatch()).toBe(true);
    expect(component.rewardDiscrepancy()).toBeNull();
    expect(component.segments()).toHaveLength(10);
    expect(component.segments()[4].xpText).toBe('0');
    expect(component.segments()[0].xpText).toBe('29,38');
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('[data-testid="reward-discrepancy"]')).toBeNull();
    expect(host.querySelectorAll('.segment')).toHaveLength(10);
    expect(host.textContent).toContain('0 XP');
  });

  it('starts criteria closed and opens and closes a selected row without reopening it', () => {
    const fixture = render();
    const host = fixture.nativeElement as HTMLElement;
    const toggles = host.querySelectorAll<HTMLButtonElement>('app-result-breakdown .row-toggle');
    expect(toggles[0].getAttribute('aria-expanded')).toBe('false');
    expect(toggles[1].getAttribute('aria-expanded')).toBe('false');
    toggles[1].click();
    fixture.detectChanges();
    expect(toggles[1].getAttribute('aria-expanded')).toBe('true');
    toggles[1].click();
    fixture.detectChanges();
    expect(toggles[1].getAttribute('aria-expanded')).toBe('false');
    expect(toggles[0].getAttribute('aria-expanded')).toBe('false');
  });

  it('keeps legend chips purely informative and navigates via bar-active to focus criterion row', () => {
    const fixture = render({ animationActive: false, animationKey: 'attempt-1' });
    const component = fixture.componentInstance;
    component.criteriaOpen.set(false);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const originalScroll = HTMLElement.prototype.scrollIntoView;
    const rowScrollSpy = vi.fn();
    HTMLElement.prototype.scrollIntoView = rowScrollSpy;
    try {
      // Hovering over legend chips is purely informative: no active segment, no bar-active, no scroll.
      const legendChip = host.querySelector('ul.legend .chip');
      expect(legendChip?.tagName).toBe('LI');
      legendChip?.dispatchEvent(new Event('mouseenter'));
      fixture.detectChanges();
      expect(host.querySelector('.segment.is-active')).toBeNull();
      expect(host.querySelector('[data-testid="bar-active"]')).toBeNull();
      expect(rowScrollSpy).not.toHaveBeenCalled();

      const segments = Array.from(host.querySelectorAll<HTMLButtonElement>('button.segment'));
      expect(segments).toHaveLength(5);
      const styleSegment = segments[1];
      expect(styleSegment.getAttribute('aria-label')).toContain('Estilo');

      // Hovering a segment activates it and shows bar-active; mouseleave clears it.
      styleSegment.dispatchEvent(new Event('mouseenter'));
      fixture.detectChanges();
      expect(styleSegment.classList.contains('is-active')).toBe(true);
      const hoveredActive = host.querySelector<HTMLButtonElement>(
        '[data-testid="bar-active"] button.bar-active-trigger',
      );
      expect(hoveredActive?.textContent).toContain('30 XP');

      const interaction = host.querySelector('.bar-interaction')!;
      interaction.dispatchEvent(new Event('mouseleave'));
      fixture.detectChanges();
      expect(styleSegment.classList.contains('is-active')).toBe(false);
      expect(host.querySelector('[data-testid="bar-active"]')).toBeNull();

      // Clicking a segment opens the table, marks STYLE and focuses the table.
      styleSegment.click();
      fixture.detectChanges();
      expect(component.criteriaOpen()).toBe(true);
      expect(component.markedCriterionId()).toBe('STYLE');
      expect(rowScrollSpy).toHaveBeenCalledTimes(1);

      const directRow = host.querySelector<HTMLTableRowElement>('tr[data-row-id="STYLE"]');
      expect(directRow).not.toBeNull();
      expect(directRow!.classList.contains('is-linked')).toBe(true);
      expect(directRow!.classList.contains('is-open')).toBe(true);
      expect(document.activeElement).toBe(directRow!.querySelector('.row-toggle'));

      // Clicking a boost segment directly opens Boosts and focuses the boost entry.
      component.boostsOpen.set(false);
      fixture.detectChanges();
      segments[2].click();
      fixture.detectChanges();
      expect(component.boostsOpen()).toBe(true);
      expect(rowScrollSpy).toHaveBeenCalledTimes(2);
      const boostEl = host.querySelector<HTMLElement>('.boost[data-boost-id="item-xp-boost"]');
      expect(boostEl).not.toBeNull();
      expect(document.activeElement).toBe(boostEl);

      // Keyboard focus reveals the same informative bar-active button as a second access.
      component.criteriaOpen.set(false);
      fixture.detectChanges();
      styleSegment.dispatchEvent(new Event('focus'));
      fixture.detectChanges();
      const focusedActive = host.querySelector<HTMLButtonElement>(
        '[data-testid="bar-active"] button.bar-active-trigger',
      );
      expect(focusedActive).not.toBeNull();
      expect(focusedActive?.getAttribute('aria-label')).toContain('Estilo');

      focusedActive!.click();
      fixture.detectChanges();

      expect(component.criteriaOpen()).toBe(true);
      expect(component.markedCriterionId()).toBe('STYLE');
      expect(rowScrollSpy).toHaveBeenCalledTimes(3);

      const styleRow = host.querySelector<HTMLTableRowElement>('tr[data-row-id="STYLE"]');
      expect(styleRow).not.toBeNull();
      expect(styleRow!.classList.contains('is-linked')).toBe(true);
      expect(styleRow!.classList.contains('is-open')).toBe(true);
      expect(document.activeElement).toBe(styleRow!.querySelector('.row-toggle'));
    } finally {
      HTMLElement.prototype.scrollIntoView = originalScroll;
    }
  });

  it('navigates via bar-active to focus boost entry and resets active bar state on tab or attempt change', () => {
    const fixture = render({ animationActive: true, animationKey: 'attempt-1' });
    const component = fixture.componentInstance;
    component.boostsOpen.set(false);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    const boostSegment = host.querySelectorAll<HTMLButtonElement>('button.segment.is-boost')[0];
    expect(boostSegment).toBeDefined();

    boostSegment.dispatchEvent(new Event('focus'));
    fixture.detectChanges();
    const activeButton = host.querySelector<HTMLButtonElement>(
      '[data-testid="bar-active"] button.bar-active-trigger',
    );
    expect(activeButton?.textContent).toContain('+15 XP');

    activeButton!.click();
    fixture.detectChanges();

    expect(component.boostsOpen()).toBe(true);
    expect(component.activeBoostId()).toBe('item-xp-boost');
    const linkedBoost = host.querySelector<HTMLLIElement>('li.boost.is-linked');
    expect(linkedBoost).not.toBeNull();
    expect(document.activeElement).toBe(linkedBoost);

    // Switching tab or attempt clears active hover/focus & linked state cleanly.
    fixture.componentRef.setInput('animationActive', false);
    fixture.detectChanges();
    expect(host.querySelector('[data-testid="bar-active"]')).toBeNull();

    fixture.componentRef.setInput('animationActive', true);
    fixture.componentRef.setInput('animationKey', 'attempt-2');
    fixture.detectChanges();
    expect(component.activeBoostId()).toBeNull();
    expect(component.selectedCriterionId()).toBeNull();
  });

  it('omits verdict-detail and permanent breakdown hint, placing criteria help outside the disclosure button', () => {
    const fixture = render();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.verdict-detail')).toBeNull();
    expect(host.querySelector('app-result-breakdown .panel-head')).toBeNull();

    const helpHint = host.querySelector('.outcome-section app-help-hint');
    expect(helpHint).not.toBeNull();
    expect(helpHint?.closest('button')).toBeNull();
    expect(host.querySelector('.section-toggle')).not.toBeNull();
    expect(fixture.componentInstance.criteriaHelpSteps()).toHaveLength(2);
  });

  it('shows coin-only modifiers in the boosts detail without creating an XP bar segment', () => {
    const fixture = render({
      experience: 60,
      coins: 25,
      experienceBreakdown: {
        totalAwarded: 60,
        totalCoinsAwarded: 25,
        rows: [
          { rowId: 'dimension-CORRECTNESS', xpAwarded: 40 },
          { rowId: 'dimension-STYLE', xpAwarded: 20 },
        ],
        modifiers: [
          {
            type: 'ITEM_COINS_BOOST',
            effect: 'COINS_BOOST',
            multiplier: 2,
            bonusXp: 0,
            bonusCoins: 10,
          },
          {
            type: 'DAILY_GOAL',
            bonusXp: 0,
            streakLength: 3,
            bonusCoins: 15,
          },
        ],
      },
    });
    const component = fixture.componentInstance;
    const host = fixture.nativeElement as HTMLElement;

    expect(component.boosts()).toHaveLength(2);
    expect(component.segments().filter(segment => segment.striped)).toHaveLength(0);
    expect(host.querySelectorAll('button.segment.is-boost')).toHaveLength(0);
    expect(component.boostSubtotal()).toBeNull();
    const boostsText = host.querySelector('.boost-list')?.textContent ?? '';
    expect(boostsText).toContain('Boost de monedas');
    expect(boostsText).toContain('+10 monedas');
    expect(boostsText).toContain('Meta diaria');
    expect(boostsText).toContain('+15 monedas');
  });

  it('shows both XP and coins when a single modifier grants both without duplicating entries or bar segments', () => {
    const fixture = render({
      experience: 95,
      coins: 30,
      experienceBreakdown: {
        totalAwarded: 95,
        totalCoinsAwarded: 30,
        rows: [
          { rowId: 'dimension-CORRECTNESS', xpAwarded: 40 },
          { rowId: 'dimension-STYLE', xpAwarded: 20 },
        ],
        modifiers: [
          {
            type: 'ITEM_COINS_BOOST',
            effect: 'COINS_BOOST',
            multiplier: 2,
            bonusXp: 15,
            bonusCoins: 10,
          },
          {
            type: 'DAILY_GOAL',
            bonusXp: 20,
            streakLength: 3,
            bonusCoins: 20,
          },
        ],
      },
    });
    const component = fixture.componentInstance;
    const host = fixture.nativeElement as HTMLElement;

    expect(component.boosts()).toHaveLength(2);
    expect(component.exactBarMatch()).toBe(true);
    expect(component.segments().filter(segment => segment.striped)).toHaveLength(2);
    expect(host.querySelectorAll('button.segment.is-boost')).toHaveLength(2);
    expect(component.boostSubtotal()).toBe('+35 XP');

    const boostItems = host.querySelectorAll<HTMLLIElement>('.boost-list li.boost');
    expect(boostItems).toHaveLength(2);
    expect(boostItems[0].textContent).toContain('Boost de monedas');
    expect(boostItems[0].textContent).toContain('+15 XP');
    expect(boostItems[0].textContent).toContain('+10 monedas');
    expect(boostItems[1].textContent).toContain('Meta diaria');
    expect(boostItems[1].textContent).toContain('+20 XP');
    expect(boostItems[1].textContent).toContain('+20 monedas');
  });

  it('presents missing awardedExperience and totalAwarded as pending, distinct from confirmed zero Sin XP', () => {
    const fixture = render({
      verdict: 'PASSED',
      experience: null,
      experienceBreakdown: null,
    });
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.metric-reward .metric-pending')?.textContent?.trim()).toBe(
      'Pendiente',
    );
    expect(host.querySelector('.metric-reward')?.textContent).not.toContain('Sin XP');

    fixture.componentRef.setInput('verdict', 'FAILED');
    fixture.componentRef.setInput('experience', 0);
    fixture.componentRef.setInput('experienceBreakdown', {
      totalAwarded: 0,
      rows: [],
      modifiers: [],
    });
    fixture.detectChanges();

    expect(host.querySelector('.metric-reward .metric-muted')?.textContent?.trim()).toBe('Sin XP');
    expect(host.querySelector('.metric-reward .metric-pending')).toBeNull();
  });

  it('titles the modifiers section Modificadores and renders RETRY_PENALTY with −3 XP and coins boost', () => {
    const fixture = render({
      experience: 264,
      maxExperience: 267,
      coins: 2010,
      experienceBreakdown: {
        totalAwarded: 264,
        totalCoinsAwarded: 2010,
        rows: [
          { rowId: 'dimension-STYLE', xpAwarded: 53.4 },
          { rowId: 'dimension-CORRECTNESS', xpAwarded: 213.6 },
        ],
        modifiers: [
          {
            type: 'RETRY_PENALTY',
            bonusXp: -3,
            occurrences: 1,
            penaltyPercent: 1,
            capped: false,
          },
          {
            type: 'ITEM_COINS_BOOST',
            effect: 'BOOST_COINS',
            multiplier: 3,
            bonusXp: 0,
            bonusCoins: 1340,
          },
        ],
      },
    });
    const component = fixture.componentInstance;
    const host = fixture.nativeElement as HTMLElement;

    expect(component.exactBarMatch()).toBe(true);
    expect(component.rewardDiscrepancy()).toBeNull();
    expect(host.querySelector('app-xp-bar.outcome-bar')).not.toBeNull();
    expect(host.querySelector('[data-testid="reward-discrepancy"]')).toBeNull();

    const sectionTitles = Array.from(host.querySelectorAll('.section-title')).map(el =>
      el.textContent?.trim(),
    );
    expect(sectionTitles).toContain('Modificadores');
    expect(component.boostsSummary()).toBe('2 activos');
    expect(component.boostSubtotal()).toBe('−3 XP');

    const subtotalEl = host.querySelector('.row-subtotal.is-danger');
    expect(subtotalEl?.textContent?.trim()).toBe('−3 XP');

    const adjustmentItem = host.querySelector('[data-testid="adjustment-list"] li.boost');
    expect(adjustmentItem?.textContent).toContain(
      'Penalización por reintentos (1 reintento · −1 %)',
    );
    const adjustmentXp = adjustmentItem?.querySelector('.boost-xp.is-danger');
    expect(adjustmentXp?.textContent?.trim()).toBe('−3 XP');

    const coinsBoostText = host.querySelector('.boost-list')?.textContent ?? '';
    expect(coinsBoostText).toContain('Boost de monedas');
    expect(coinsBoostText).toContain('+1.340 monedas');
  });

  it('takes the penalty segment of the bar to the list of modifiers', () => {
    const fixture = render({
      experience: 264,
      maxExperience: 267,
      experienceBreakdown: {
        totalAwarded: 264,
        rows: [
          { rowId: 'dimension-CORRECTNESS', xpAwarded: 200 },
          { rowId: 'dimension-STYLE', xpAwarded: 67 },
        ],
        modifiers: [
          { type: 'RETRY_PENALTY', bonusXp: -3, occurrences: 1, penaltyPercent: 1, capped: false },
        ],
      },
    });
    const host = fixture.nativeElement as HTMLElement;
    const list = host.querySelector<HTMLElement>('[data-testid="adjustment-list"]');
    expect(list).not.toBeNull();
    const focus = vi.spyOn(list!, 'focus');

    fixture.componentInstance.onSegmentActivated({ id: '__penalty', kind: 'adjustments' });
    fixture.detectChanges();

    expect(focus).toHaveBeenCalled();
  });

  it('shows a zero-effect ITEM_XP_BOOST on PASSED with consumed detail, no +0 XP badge, and counts it as active', () => {
    const fixture = render({
      experience: 267,
      maxExperience: 267,
      experienceBreakdown: {
        totalAwarded: 267,
        rows: [
          { rowId: 'dimension-CORRECTNESS', xpAwarded: 200 },
          { rowId: 'dimension-STYLE', xpAwarded: 67 },
        ],
        modifiers: [{ type: 'ITEM_XP_BOOST', effect: 'BOOST_XP', multiplier: 6.7, bonusXp: 0 }],
      },
    });
    const component = fixture.componentInstance;
    const host = fixture.nativeElement as HTMLElement;

    expect(component.exactBarMatch()).toBe(true);
    expect(component.segments().filter(segment => segment.striped)).toHaveLength(0);
    expect(component.boostsSummary()).toBe('1 activo');
    expect(component.boostSubtotal()).toBeNull();
    expect(component.rewardFormula()).toBe('267 XP de criterios = 267 XP');

    const item = host.querySelector('.boost-list li.boost');
    expect(item?.textContent).toContain('Potenciador de XP');
    expect(item?.textContent).toContain('x6,7');
    expect(item?.textContent).toContain(
      'No sumó XP: ya alcanzaste el XP máximo del desafío. El ítem se consumió igual.',
    );
    expect(item?.querySelector('.boost-rewards')).toBeNull();
    expect(item?.textContent).not.toContain('+0 XP');
  });

  it('uses originalContribution with contribution fallback for the original total when rows were rectified', () => {
    const fixture = render({
      rectified: true,
      score: 91.5,
      breakdown: {
        ...passed,
        total: 91.5,
        rows: [
          row({
            id: 'c1',
            dimension: null,
            label: 'C1',
            weight: 50,
            score: 100,
            contribution: 50,
            originalScore: 90,
            originalContribution: 45,
          }),
          row({
            id: 'c2',
            dimension: null,
            label: 'C2',
            weight: 50,
            score: 83,
            contribution: 41.5,
          }),
        ],
      },
    });

    expect(fixture.componentInstance.originalCriteriaTotal()).toBe(86.5);
    expect(fixture.componentInstance.breakdownFooterTotal()).toBeNull();

    const child = fixture.debugElement.query(By.directive(ResultBreakdownComponent))
      .componentInstance as ResultBreakdownComponent;
    expect(child.totalText()).toBe('91,5');
  });

  it('keeps original 55 as the original total and current 85 in breakdown footer for rectified criterion rows', () => {
    const fixture = render({
      rectified: true,
      score: 85,
      breakdown: {
        ...passed,
        total: 85,
        rows: [
          row({
            id: 'c1',
            dimension: null,
            label: 'C1',
            weight: 50,
            score: 100,
            contribution: 50,
            originalScore: 40,
            originalContribution: 20,
          }),
          row({
            id: 'c2',
            dimension: null,
            label: 'C2',
            weight: 50,
            score: 70,
            contribution: 35,
          }),
        ],
      },
    });

    expect(fixture.componentInstance.originalCriteriaTotal()).toBe(55);
    const child = fixture.debugElement.query(By.directive(ResultBreakdownComponent))
      .componentInstance as ResultBreakdownComponent;
    expect(child.totalText()).toBe('85');
  });

  it('forwards rectification and publication inputs/outputs to ResultBreakdownComponent', () => {
    const scoreAck = { seq: 1, reason: 'Ok', scores: { c1: 90 } };
    const feedbackAck = { seq: 2, feedback: { c1: 'Bien' } };
    const fixture = render({
      expectedRevision: 3,
      rectificationBusy: true,
      feedbackBusy: true,
      criteriaEditingDisabled: true,
      editableFeedbackIds: ['c1'],
      rectificationReset: 2,
      acknowledgedScores: scoreAck,
      acknowledgedFeedback: feedbackAck,
    });
    const component = fixture.componentInstance;
    const child = fixture.debugElement.query(By.directive(ResultBreakdownComponent))
      .componentInstance as ResultBreakdownComponent;

    expect(child.expectedRevision()).toBe(3);
    expect(child.rectificationBusy()).toBe(true);
    expect(child.feedbackBusy()).toBe(true);
    expect(child.criteriaEditingDisabled()).toBe(true);
    expect(child.editableFeedbackIds()).toEqual(['c1']);
    expect(child.rectificationReset()).toBe(2);
    expect(child.acknowledgedScores()).toEqual(scoreAck);
    expect(child.acknowledgedFeedback()).toEqual(feedbackAck);

    const published: RectificationPublicationRequest[] = [];
    const publishSub = component.publicationRequested.subscribe(request => published.push(request));
    const request: RectificationPublicationRequest = {
      adjustment: {
        reason: 'Motivo',
        expectedRevision: 3,
        criteria: [{ criterionId: 'c1', score: 90 }],
      },
      criterionFeedback: { c1: 'Explicación' },
    };
    child.publicationRequested.emit(request);
    expect(published).toEqual([request]);
    publishSub.unsubscribe();
  });

  it('has a single entry row to fix the grade, in place of the old "Podés editar" banner', () => {
    const fixture = render({
      teacherPreview: true,
      canCorrectGrade: true,
      editableFeedbackIds: ['c1'],
    });
    const host = fixture.nativeElement as HTMLElement;

    expect(host.querySelector('.criteria-edit-banner')).toBeNull();
    expect(host.textContent).not.toContain(
      'Podés editar puntajes y explicaciones antes de publicar.',
    );
    expect(host.querySelectorAll('.grade-correction').length).toBe(1);
    const row = host.querySelector('.grade-correction');
    const sections = host.querySelector('.sections');
    expect(row?.compareDocumentPosition(sections as Node)).toBe(Node.DOCUMENT_POSITION_FOLLOWING);
  });

  it('enters the editing from the row, unfolds Criterios and takes the row away while editing', () => {
    const fixture = render({ teacherPreview: true, canCorrectGrade: true });
    const component = fixture.componentInstance;
    const host = fixture.nativeElement as HTMLElement;
    const child = fixture.debugElement.query(By.directive(ResultBreakdownComponent))
      .componentInstance as ResultBreakdownComponent;
    component.criteriaOpen.set(false);
    fixture.detectChanges();

    Array.from(host.querySelectorAll('.grade-correction button'))
      .find(element => element.textContent?.trim() === 'Revisar corrección')
      ?.dispatchEvent(new MouseEvent('click', { bubbles: true }));
    fixture.detectChanges();
    fixture.detectChanges();

    expect(component.criteriaOpen()).toBe(true);
    expect(child.isEditingSession()).toBe(true);
    expect(host.querySelector('.grade-correction')).toBeNull();
    expect(host.querySelector('app-result-breakdown .editing-banner')?.textContent).toContain(
      'Estás editando las notas.',
    );

    child.cancelEditingSession();
    fixture.detectChanges();
    expect(host.querySelector('.grade-correction')).not.toBeNull();
  });

  it('emits editableChange with whether the teacher can start editing', () => {
    const fixture = render({
      teacherPreview: false,
    });
    const component = fixture.componentInstance;
    const emitted: boolean[] = [];
    const sub = component.editableChange.subscribe(v => emitted.push(v));

    fixture.componentRef.setInput('teacherPreview', true);
    fixture.detectChanges();
    expect(emitted.at(-1)).toBe(true);

    fixture.componentRef.setInput('teacherPreview', false);
    fixture.detectChanges();
    expect(emitted.at(-1)).toBe(false);

    sub.unsubscribe();
  });
  describe('grade correction', () => {
    const correction = {
      original: 70,
      final: 75,
      reason: 'La rúbrica era más estricta que el enunciado.',
      confirmedAt: '2026-10-09T12:00:00Z',
    };
    const text = (fixture: ComponentFixture<ResultOutcomeComponent>): string =>
      (fixture.nativeElement as HTMLElement).textContent?.replace(/\s+/g, ' ') ?? '';
    const button = (
      fixture: ComponentFixture<ResultOutcomeComponent>,
      label: string,
    ): HTMLButtonElement | undefined =>
      Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('button')).find(
        element => element.textContent?.trim() === label,
      );

    it('offers to fix the grade to the teacher while the automatic grade is in force', () => {
      const fixture = render({ canCorrectGrade: true, teacherPreview: true });

      expect(text(fixture)).toContain('La nota 86,5 la puso la corrección automática.');
      expect(button(fixture, 'Revisar corrección')).toBeDefined();
    });

    it('does not offer it to the student', () => {
      const student = render({ canCorrectGrade: false, teacherPreview: false });
      expect(button(student, 'Revisar corrección')).toBeUndefined();
    });

    it('says the grade was already fixed over a rubric rectification or a fixed grade', () => {
      const rectified = render({ canCorrectGrade: true, teacherPreview: true, rectified: true });
      expect(text(rectified)).toContain(
        'ya fue corregida por el profesor. Podés volver a cambiarla.',
      );
      expect(text(rectified)).not.toContain('la puso la corrección automática');
      expect(button(rectified, 'Revisar corrección')).toBeDefined();
    });

    it('says the same over a global grade the professor fixed', () => {
      const fixed = render({
        canCorrectGrade: true,
        teacherPreview: true,
        gradeCorrection: correction,
      });
      expect(text(fixed)).toContain('ya fue corregida por el profesor. Podés volver a cambiarla.');
      expect(button(fixed, 'Revisar corrección')).toBeDefined();
    });

    it('"Revisar corrección" opens Criterios and focuses the first editable in-cell Logro slider, opening only the first row detail', () => {
      const fixture = render({ canCorrectGrade: true, teacherPreview: true });
      const host = fixture.nativeElement as HTMLElement;
      const child = fixture.debugElement.query(By.directive(ResultBreakdownComponent))
        .componentInstance as ResultBreakdownComponent;
      const scrolls: ScrollIntoViewOptions[] = [];
      const original = HTMLElement.prototype.scrollIntoView;
      HTMLElement.prototype.scrollIntoView = function (
        options?: boolean | ScrollIntoViewOptions,
      ): void {
        scrolls.push(options as ScrollIntoViewOptions);
      };
      try {
        fixture.componentInstance.criteriaOpen.set(false);
        fixture.detectChanges();

        button(fixture, 'Revisar corrección')?.click();
        fixture.detectChanges();
        fixture.detectChanges();
      } finally {
        HTMLElement.prototype.scrollIntoView = original;
      }

      expect(child.isEditingSession()).toBe(true);
      expect(fixture.componentInstance.criteriaOpen()).toBe(true);
      expect(host.querySelectorAll('app-result-breakdown .detail-row').length).toBe(1);
      expect(host.querySelectorAll('app-result-breakdown tbody tr.row input').length).toBe(0);
      expect(
        host.querySelectorAll('app-result-breakdown tbody tr.row app-rubric-weight-slider').length,
      ).toBe(0);
      const firstBar = host.querySelector<HTMLElement>(
        'app-result-breakdown .mini.is-editable[role="slider"]',
      );
      expect(firstBar).not.toBeNull();
      expect(document.activeElement).toBe(firstBar);
      expect(scrolls.some(options => options?.block === 'start')).toBe(true);
      expect(host.querySelector('app-result-breakdown .final-grade input')).not.toBe(
        document.activeElement,
      );
    });

    it('focuses the first rubric, never Nota final, when a prior direct adjustment is in force', () => {
      const fixture = render({
        canCorrectGrade: true,
        teacherPreview: true,
        rectified: true,
        score: 75,
        gradeCorrection: correction,
      });
      const host = fixture.nativeElement as HTMLElement;

      button(fixture, 'Revisar corrección')?.click();
      fixture.detectChanges();
      fixture.detectChanges();

      const miniBars = host.querySelectorAll<HTMLElement>(
        'app-result-breakdown .mini.is-editable[role="slider"]',
      );
      expect(miniBars.length).toBeGreaterThan(0);
      expect(
        Array.from(miniBars).every(
          bar => bar.getAttribute('aria-disabled') !== 'true' && bar.hasAttribute('tabindex'),
        ),
      ).toBe(true);
      const finalInput = host.querySelector<HTMLInputElement>(
        'app-result-breakdown .final-grade input',
      );
      expect(finalInput).not.toBeNull();
      expect(document.activeElement).not.toBe(finalInput);
      const active = document.activeElement as HTMLElement | null;
      expect(active).toBe(miniBars[0]);
    });

    it('shows the badge, the original grade struck through and the subtitle, and no strip', () => {
      const fixture = render({
        canCorrectGrade: true,
        teacherPreview: true,
        rectified: true,
        score: 75,
        gradeCorrection: correction,
      });
      const host = fixture.nativeElement as HTMLElement;

      expect(host.querySelector('.metric-was')?.getAttribute('aria-label')).toBe('antes 70');
      expect(text(fixture)).toContain('Corregida por el profesor');
      expect(text(fixture)).toContain('así los evaluó la IA');
      expect(host.querySelector('app-grade-correction-strip')).toBeNull();
      expect(text(fixture)).not.toContain(correction.reason);
      expect(text(fixture)).not.toContain('Puntaje original de los criterios');
      expect(text(fixture)).not.toContain('la puso la corrección automática');
    });

    it('offers the minimal final grade editor when the attempt has no criteria to edit', () => {
      const requests: unknown[] = [];
      const fixture = render({ canCorrectGrade: true, teacherPreview: true, breakdown: null });
      fixture.componentInstance.publicationRequested.subscribe(request => requests.push(request));
      expect(button(fixture, 'Revisar corrección')).toBeDefined();

      button(fixture, 'Revisar corrección')?.click();
      fixture.detectChanges();
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      const input = host.querySelector<HTMLInputElement>('.minimal-grade input');
      expect(input).not.toBeNull();
      expect(document.activeElement).toBe(input);
      expect(host.querySelector('app-result-breakdown')).toBeNull();
      expect(
        host.querySelector<HTMLButtonElement>('.minimal-actions generic-button:last-child button')
          ?.disabled,
      ).toBe(true);

      fixture.componentInstance.minimalText.set('150');
      fixture.detectChanges();
      expect(fixture.componentInstance.minimalError()).not.toBe('');

      fixture.componentInstance.minimalText.set('82,5');
      fixture.detectChanges();
      fixture.componentInstance.requestMinimalPublish();
      expect(fixture.componentInstance.minimalPublishOpen()).toBe(true);

      fixture.componentInstance.publishMinimal({ reason: 'No lo vio', minimumsWaived: false });
      fixture.detectChanges();
      expect(requests).toEqual([
        {
          adjustment: null,
          globalGrade: { quality: 82.5, reason: 'No lo vio' },
          criterionFeedback: {},
        },
      ]);
      // Preserved if publication fails; resets once rectificationReset increments on success.
      expect(fixture.componentInstance.minimalOpen()).toBe(true);
      expect(fixture.componentInstance.minimalText()).toBe('82,5');

      fixture.componentRef.setInput('rectificationBusy', true);
      fixture.detectChanges();
      expect(
        host.querySelector<HTMLButtonElement>('.minimal-actions generic-button:first-child button')
          ?.disabled,
      ).toBe(true);
      expect(
        host.querySelector<HTMLButtonElement>('.minimal-actions generic-button:last-child button')
          ?.disabled,
      ).toBe(true);

      fixture.componentRef.setInput('rectificationBusy', false);
      fixture.componentRef.setInput('rectificationReset', 1);
      fixture.detectChanges();
      expect(fixture.componentInstance.minimalOpen()).toBe(false);
      expect(fixture.componentInstance.minimalText()).toBe('');
    });

    it('opens the minimal editor when criteriaEditingDisabled is true', () => {
      const fixture = render({
        canCorrectGrade: true,
        teacherPreview: true,
        criteriaEditingDisabled: true,
      });
      button(fixture, 'Revisar corrección')?.click();
      fixture.detectChanges();

      expect(fixture.componentInstance.minimalOpen()).toBe(true);
      expect(
        (fixture.nativeElement as HTMLElement).querySelector('.minimal-grade input'),
      ).not.toBeNull();
    });

    it('cancels the minimal editor without publishing', () => {
      const fixture = render({ canCorrectGrade: true, teacherPreview: true, breakdown: null });
      button(fixture, 'Revisar corrección')?.click();
      fixture.detectChanges();

      fixture.componentInstance.minimalText.set('90');
      fixture.componentInstance.cancelMinimal();
      fixture.detectChanges();

      expect(fixture.componentInstance.minimalOpen()).toBe(false);
      expect(fixture.componentInstance.minimalText()).toBe('');
    });

    it('says in the criteria that Motor is processing a rectification', () => {
      const fixture = render({ rectificationPending: true });
      const line = (fixture.nativeElement as HTMLElement).querySelector('.rectification-pending');
      expect(line?.getAttribute('aria-live')).toBe('polite');
      expect(line?.textContent).toContain('Rectificación en proceso');
    });
  });
});
