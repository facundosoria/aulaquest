import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { vi } from 'vitest';

import { provideSystemSettingsTesting } from '../../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { MotorExperienceBreakdown } from '../../data-access/attempt-feedback.models';
import { BreakdownRow, ResultBreakdown } from '../../data-access/attempt-feedback.rules';
import { ResultBreakdownComponent } from '../result-breakdown/result-breakdown.component';
import { ResultSummaryComponent } from './result-summary.component';

@Component({
  standalone: true,
  imports: [ResultSummaryComponent, ResultBreakdownComponent],
  template: `
    <app-result-summary
      [breakdown]="breakdown"
      verdict="PASSED"
      [experience]="80"
      [maxExperience]="100"
      [experienceBreakdown]="experienceBreakdown"
      [selectedCriterionId]="selectedId()"
      [activeCriterionId]="selectedId()"
      [criteriaInteractive]="true"
      (criterionSelected)="toggle($event)"
    />
    <app-result-breakdown
      [breakdown]="breakdown"
      [selectedRowId]="selectedId()"
      [activeRowId]="selectedId()"
      [selectionControlled]="true"
      (rowToggled)="selectedId.set($event)"
    />
  `,
})
class ResultXpLinkHostComponent {
  readonly selectedId = signal<string | null>(null);
  readonly breakdown = passed;
  readonly experienceBreakdown: MotorExperienceBreakdown = {
    totalAwarded: 80,
    rows: [
      { rowId: 'criterion-tests', xpAwarded: 40 },
      { rowId: 'criterion-patterns', xpAwarded: 30 },
    ],
    modifiers: [{ type: 'ITEM_XP_BOOST', effect: 'BOOST_XP', multiplier: 2, bonusXp: 10 }],
  };

  toggle(id: string): void {
    this.selectedId.update(selected => (selected === id ? null : id));
  }
}

const row = (patch: Partial<BreakdownRow>): BreakdownRow => ({
  id: 'tests',
  dimension: null,
  label: 'Tests',
  description: null,
  grader: 'automatic',
  measuredBy: null,
  state: 'graded',
  weight: 40,
  configuredWeight: null,
  score: 100,
  contribution: 40,
  minimum: 60,
  belowMinimum: false,
  cappedByCorrectness: false,
  testsPassed: null,
  testsTotal: null,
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
  total: 91.5,
  passingThreshold: 60,
  thresholdInclusive: false,
  minimumsMet: true,
  rows: [
    row({}),
    row({
      id: 'patterns',
      label: 'Patrones',
      weight: 60,
      score: 85.83,
      contribution: 51.5,
      minimum: null,
    }),
  ],
};

describe('ResultSummaryComponent', () => {
  let fixture: ComponentFixture<ResultSummaryComponent>;
  let component: ResultSummaryComponent;
  let host: HTMLElement;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ResultSummaryComponent, ResultXpLinkHostComponent],
      providers: [provideSystemSettingsTesting(), provideSpanishI18n(), provideRouter([])],
    }).compileComponents();
    fixture = TestBed.createComponent(ResultSummaryComponent);
    component = fixture.componentInstance;
    host = fixture.nativeElement as HTMLElement;
    fixture.componentRef.setInput('breakdown', passed);
    fixture.componentRef.setInput('verdict', 'PASSED');
    fixture.componentRef.setInput('score', 91.5);
    fixture.componentRef.setInput('experience', 275);
    fixture.componentRef.setInput('maxExperience', 300);
    fixture.detectChanges();
  });

  it('lists every reason as a row with its figure apart, in tabular digits', () => {
    const rows = Array.from(host.querySelectorAll('ul.checks > li.check'));
    expect(rows.length).toBeGreaterThan(1);
    for (const item of rows) {
      expect(item.querySelector('generic-status-icon')).not.toBeNull();
      expect(item.querySelector('.num')?.textContent?.trim()).not.toBe('');
    }
    expect(rows[0].textContent).toContain('Más de 60 puntos');
    expect(rows[0].querySelector('.num')?.textContent).toContain('91,5');
  });

  it('lists the reward as rows of icon, name and value', () => {
    fixture.componentRef.setInput('coins', 4);
    fixture.detectChanges();
    const rows = Array.from(host.querySelectorAll('.reward-row'));
    expect(rows.length).toBeGreaterThanOrEqual(2);
    for (const item of rows) {
      expect(item.querySelector('generic-item-icon')).not.toBeNull();
      expect(item.querySelector('.reward-name')?.textContent?.trim()).not.toBe('');
      expect(item.querySelector('.reward-value')?.textContent?.trim()).not.toBe('');
    }
    expect(host.querySelector('.coin-note .reward-value')?.textContent).toContain('+4');
  });

  describe('AI usage verdict', () => {
    const line = (): HTMLElement | null =>
      host.querySelector<HTMLElement>('[data-testid="result-ai-usage"]');

    it('shows nothing without a verdict', () => {
      expect(line()).toBeNull();
    });

    const cases = [
      ['none', 'No usaste la IA en este intento'],
      ['good', 'Buen uso de la IA'],
      ['improve', 'Uso de la IA a mejorar'],
    ] as const;
    for (const [verdict, label] of cases) {
      it(`says the ${verdict} verdict with a link to the section`, () => {
        fixture.componentRef.setInput('aiUsageVerdict', verdict);
        fixture.detectChanges();
        expect(line()?.textContent).toContain(label);
        expect(line()?.textContent).toContain('Ver cómo usaste la IA');
      });
    }

    it('asks to jump to the AI usage section from the link', () => {
      fixture.componentRef.setInput('aiUsageVerdict', 'improve');
      fixture.detectChanges();
      const requested = vi.fn();
      component.aiUsageRequested.subscribe(requested);
      line()?.querySelector<HTMLElement>('generic-button button')?.click();
      expect(requested).toHaveBeenCalledTimes(1);
    });
  });

  it('says the verdict, its reasons, the result and the experience earned', () => {
    const text = host.textContent ?? '';
    expect(text).toContain('Superaste los 60 puntos y cumpliste todas las condiciones.');
    expect(text).toContain('Más de 60 puntos');
    expect(text).toContain('Tests: al menos 60');
    expect(text).toContain('91,5');
    expect(text).toContain('+275');
    expect(text).toContain('/ 300');
  });

  it('shows signed XP modifiers, explains a zero-gain boost, and omits zero adjustments', () => {
    fixture.componentRef.setInput('experienceBreakdown', {
      totalAwarded: 99,
      rows: [
        { rowId: 'criterion-tests', xpAwarded: 40 },
        { rowId: 'base', xpAwarded: 75 },
      ],
      modifiers: [
        { type: 'AI_ADJUSTMENT', aiUsageScore: 70, bonusXp: 5 },
        { type: 'CAP', bonusXp: -2 },
        { type: 'ITEM_XP_BOOST', effect: 'BOOST_XP', multiplier: 2, bonusXp: 0 },
        { type: 'AI_ADJUSTMENT', aiUsageScore: 50, bonusXp: 0 },
        { type: 'CAP', bonusXp: 0 },
      ],
    });
    fixture.detectChanges();

    const bonuses = [...host.querySelectorAll('.experience-bonuses li')].map(item =>
      item.textContent?.trim(),
    );
    expect(bonuses.length).toBe(2);
    expect(host.querySelector('.xp-boost-name')?.textContent).toContain('Elixir de Sabiduría');
    expect(host.querySelector('.xp-boost-amount')?.textContent).toContain('0 XP');
    expect(host.textContent).toContain('XP base sin desglose por rúbrica: 75');
  });

  it('keeps the legacy XP summary when the engine breakdown is absent', () => {
    fixture.componentRef.setInput('experienceBreakdown', null);
    fixture.detectChanges();

    expect(host.querySelector('.experience-bonuses')).toBeNull();
    expect(host.textContent).toContain('+275');
    expect(host.textContent).toContain('/ 300');
  });

  it('offers a full-card action to open delivery review in compact mode', () => {
    let requestCount = 0;
    component.reviewRequested.subscribe(() => requestCount++);
    fixture.componentRef.setInput('compact', true);
    fixture.componentRef.setInput('criteriaInteractive', true);
    fixture.detectChanges();

    const action = host.querySelector<HTMLButtonElement>('.compact-review-action');
    expect(action?.getAttribute('aria-label')).toBe('Abrir Revisión de la entrega');
    expect(action?.type).toBe('button');
    expect(host.querySelectorAll('.bar-track button.seg').length).toBe(0);
    expect(host.querySelectorAll('.bar-track span.seg').length).toBe(2);
    expect(host.querySelectorAll('button').length).toBe(1);
    action?.click();
    expect(requestCount).toBe(1);
  });

  it('shows criterion XP before modifiers and a boost only when the item was used', () => {
    fixture.componentRef.setInput('experienceBreakdown', {
      totalAwarded: 80,
      rows: [
        { rowId: 'criterion-tests', xpAwarded: 40 },
        { rowId: 'criterion-patterns', xpAwarded: 30 },
      ],
      modifiers: [{ type: 'ITEM_XP_BOOST', effect: 'BOOST_XP', multiplier: 2, bonusXp: 10 }],
    });
    fixture.componentRef.setInput('experience', 80);
    fixture.componentRef.setInput('maxExperience', 100);
    fixture.componentRef.setInput('courseId', 'course-42');
    fixture.detectChanges();

    expect(component.experienceSegments().map(segment => segment.label)).toEqual([
      'Tests',
      'Patrones',
      'Elixir de Sabiduría (2×)',
    ]);
    expect(component.experienceSegments().map(segment => segment.width)).toEqual([40, 30, 10]);
    expect(component.experienceSegments()[2].color).toBe('var(--accent-gold-fill)');
    expect(component.experienceBaseTotalText()).toBe('70');
    expect(host.querySelector('.xp-journey-track')?.getAttribute('aria-label')).toContain(
      'XP ganada: 80 de 100. XP por criterios antes de los boosts: 70.',
    );
    expect(host.querySelectorAll('.xp-journey-track').length).toBe(1);
    expect(host.querySelector('.bar-track')).toBeNull();
    expect(host.textContent).toContain('XP por criterios antes de los boosts');
    expect(host.textContent).toContain('Elixir de Sabiduría (2×)');
    expect(host.querySelector('.xp-boost-item generic-item-icon')).not.toBeNull();
    expect(host.querySelector('.xp-boost-amount')?.textContent).toContain('+10 XP');
    expect(
      [...host.querySelectorAll('.experience-bonuses li')].some(item =>
        item.textContent?.includes('Boost de experiencia'),
      ),
    ).toBe(false);
    expect(host.querySelector('.xp-boost-market-link')).toBeNull();

    fixture.componentRef.setInput('compact', true);
    fixture.detectChanges();
    expect(host.querySelectorAll('.xp-journey-track').length).toBe(1);
    expect(host.querySelector('.bar-track')).toBeNull();
    expect(host.querySelector('.xp-boost-summary')).toBeNull();
    expect(host.querySelector('.xp-journey-heading')).toBeNull();
    expect(host.querySelector('.xp-journey-labels')).toBeNull();
    expect(host.querySelectorAll('.xp-journey-track button.xp-journey-segment').length).toBe(0);
    expect(host.querySelectorAll('.xp-journey-track span.xp-journey-segment').length).toBe(3);
    expect(host.querySelector('.metric-value.xp')?.textContent).toContain('+80');
    expect(host.querySelector('.metric-value.xp')?.textContent).not.toContain('/ 100');
  });

  it('keeps the awarded XP and each contribution visible in the summary', () => {
    fixture.componentRef.setInput('barOnly', true);
    fixture.componentRef.setInput('criteriaInteractive', true);
    fixture.componentRef.setInput('experience', 84);
    fixture.componentRef.setInput('maxExperience', 100);
    fixture.componentRef.setInput('experienceBreakdown', {
      totalAwarded: 84,
      rows: [{ rowId: 'criterion-tests', xpAwarded: 70 }],
      modifiers: [
        { type: 'DAILY_STREAK_BOOST', bonusXp: 7, streakLength: 5, boostPercent: 10 },
        { type: 'CHALLENGE_STREAK_BOOST', bonusXp: 7, streakLength: 2, boostPercent: 10 },
      ],
    });
    fixture.detectChanges();
    expect(host.querySelector('.xp-journey-heading')).toBeNull();
    let requests = 0;
    component.reviewRequested.subscribe(() => requests++);
    host.querySelector<HTMLButtonElement>('.compact-review-action')?.click();
    expect(requests).toBe(1);
    expect(host.querySelectorAll('.xp-journey-label').length).toBe(3);
    expect(
      component
        .experienceSegments()
        .filter(segment => segment.kind === 'streak-boost')
        .map(segment => segment.color),
    ).toEqual(['var(--category-4)', 'var(--category-4)']);
    expect(host.querySelector('.xp-journey-track button')).toBeNull();
    expect(
      component.experienceSegments().reduce((total, segment) => total + segment.width, 0),
    ).toBe(84);
  });

  it('shows both streak boosts and fixed bonuses without mistaking them for a cap', () => {
    fixture.componentRef.setInput('experienceBreakdown', {
      totalAwarded: 140,
      totalCoinsAwarded: 6,
      rows: [{ rowId: 'criterion-tests', xpAwarded: 100 }],
      modifiers: [
        { type: 'DAILY_STREAK_BOOST', bonusXp: 10, streakLength: 150, boostPercent: 10 },
        { type: 'CHALLENGE_STREAK_BOOST', bonusXp: 10, streakLength: 120, boostPercent: 10 },
        { type: 'DAILY_GOAL', bonusXp: 5, streakLength: 1, bonusCoins: 1 },
        { type: 'DAILY_STREAK', bonusXp: 5, streakLength: 5, bonusCoins: 2 },
        { type: 'CHALLENGE_STREAK', bonusXp: 10, streakLength: 2, bonusCoins: 3 },
      ],
    });
    fixture.componentRef.setInput('experience', 140);
    fixture.componentRef.setInput('maxExperience', 100);
    fixture.detectChanges();
    const segments = component.experienceSegments();
    expect(segments.map(item => item.id)).toEqual([
      'criterion-tests',
      'streak-daily',
      'streak-challenges',
    ]);
    expect(segments[1].label).toContain('150 días');
    expect(segments[2].label).toContain('120 desafíos');
    expect(segments[0].width).toBeCloseTo((100 / 120) * 100);
    expect(component.bonusLabels().length).toBe(3);
    expect(host.textContent).not.toContain('Ajuste por tope del desafío');
    expect(host.querySelectorAll('.xp-streak-boost').length).toBe(2);
    expect(host.querySelector('.xp-journey-track')?.getAttribute('aria-label')).toContain(
      'Racha de desafíos',
    );
    fixture.componentRef.setInput('compact', true);
    fixture.detectChanges();
    expect(host.querySelectorAll('.xp-streak-boost').length).toBe(0);
  });

  it('names XP segments and rubric rows through the criterion dictionary', () => {
    fixture.componentRef.setInput('breakdown', {
      ...passed,
      rows: [row({ id: 'Short-Functions', label: 'Short-Functions', weight: 50, score: 80 })],
    });
    fixture.componentRef.setInput('experienceBreakdown', {
      totalAwarded: 70,
      rows: [
        { rowId: 'criterion-Short-Functions', xpAwarded: 40 },
        { rowId: 'criterion-no_debug_code', xpAwarded: 30 },
        { rowId: 'criterion-deteccion_de_la_palabra_bombazo', xpAwarded: 10 },
      ],
      modifiers: [],
    });
    fixture.detectChanges();

    const segments = component.experienceSegments();
    // First segment matches a rubric row; the others hit the unmatched fallback path.
    expect(segments.map(segment => segment.label)).toEqual([
      'Funciones cortas y simples',
      'Sin código de depuración',
      'Deteccion de la palabra bombazo',
    ]);
  });

  it('leaves unmatched engine rows unlinked instead of assigning XP by position', () => {
    fixture.componentRef.setInput('experienceBreakdown', {
      totalAwarded: 70,
      rows: [
        { rowId: 'engine-row-one', xpAwarded: 40 },
        { rowId: 'engine-row-two', xpAwarded: 30 },
      ],
      modifiers: [],
    });
    fixture.detectChanges();

    const segments = component.experienceSegments();
    expect(segments.map(segment => segment.criterionId)).toEqual([null, null]);
    expect(segments.map(segment => segment.color)).toEqual([
      'var(--accent-primary-fill)',
      'var(--accent-primary-fill)',
    ]);
    fixture.componentRef.setInput('criteriaInteractive', true);
    fixture.detectChanges();
    expect(host.querySelectorAll('.xp-journey-track button').length).toBe(0);
    expect(host.querySelectorAll('.xp-journey-track span.xp-journey-segment').length).toBe(2);
  });

  it('keeps a capped boost visible when a negative adjustment precedes it', () => {
    fixture.componentRef.setInput('experienceBreakdown', {
      totalAwarded: 100,
      rows: [
        { rowId: 'criterion-tests', xpAwarded: 60 },
        { rowId: 'criterion-patterns', xpAwarded: 40 },
      ],
      modifiers: [
        { type: 'AI_ADJUSTMENT', aiUsageScore: 20, bonusXp: -20 },
        { type: 'ITEM_XP_BOOST', effect: 'BOOST_XP', multiplier: 2, bonusXp: 20 },
      ],
    });
    fixture.componentRef.setInput('experience', 100);
    fixture.componentRef.setInput('maxExperience', 100);
    fixture.componentRef.setInput('criteriaInteractive', true);
    fixture.detectChanges();

    const segments = component.experienceSegments();
    expect(segments.map(segment => segment.xp)).toEqual([60, 40, 20]);
    expect(segments[0].width).toBeCloseTo(50);
    expect(segments[1].width).toBeCloseTo(33.33, 1);
    expect(segments[2].width).toBeCloseTo(16.67, 1);
    expect(segments.reduce((total, segment) => total + segment.width, 0)).toBeCloseTo(100);
    expect(
      host.querySelector('.xp-journey-track button[aria-label="Elixir de Sabiduría (2×): +20 XP"]'),
    ).not.toBeNull();
  });

  it('counts the negative adjustment before the item boost without exceeding the XP cap', () => {
    vi.useFakeTimers({ toFake: ['Date', 'setTimeout', 'clearTimeout'] });
    try {
      fixture.componentRef.setInput('experienceBreakdown', {
        totalAwarded: 100,
        rows: [
          { rowId: 'criterion-tests', xpAwarded: 60 },
          { rowId: 'criterion-patterns', xpAwarded: 40 },
        ],
        modifiers: [
          { type: 'AI_ADJUSTMENT', aiUsageScore: 20, bonusXp: -20 },
          { type: 'ITEM_XP_BOOST', effect: 'BOOST_XP', multiplier: 2, bonusXp: 20 },
        ],
      });
      fixture.componentRef.setInput('experience', 100);
      fixture.componentRef.setInput('maxExperience', 100);
      fixture.componentRef.setInput('textAnimationKey', 'capped-boost');
      fixture.componentRef.setInput('textAnimationActive', true);
      fixture.detectChanges();

      const displayedXp = (): number =>
        Number(component.displayedExperienceText()?.replace(',', '.') ?? 0);
      vi.advanceTimersByTime(1680);
      fixture.detectChanges();
      const beforeAdjustment = displayedXp();
      expect(beforeAdjustment).toBeGreaterThan(95);
      expect(beforeAdjustment).toBeLessThanOrEqual(100);

      vi.advanceTimersByTime(120);
      fixture.detectChanges();
      const beforeBoost = displayedXp();
      expect(beforeBoost).toBeLessThan(beforeAdjustment);
      expect(beforeBoost).toBeGreaterThanOrEqual(80);

      vi.advanceTimersByTime(400);
      fixture.detectChanges();
      expect(displayedXp()).toBeGreaterThan(beforeBoost);
      expect(displayedXp()).toBeLessThanOrEqual(100);

      vi.advanceTimersByTime(800);
      fixture.detectChanges();
      expect(displayedXp()).toBe(100);
    } finally {
      vi.useRealTimers();
    }
  });

  it('does not show an item or gold segment when no XP boost was used', () => {
    fixture.componentRef.setInput('experienceBreakdown', {
      totalAwarded: 70,
      rows: [
        { rowId: 'criterion-tests', xpAwarded: 40 },
        { rowId: 'criterion-patterns', xpAwarded: 30 },
      ],
      modifiers: [],
    });
    fixture.detectChanges();

    expect(component.xpBoostItem()).toBeNull();
    expect(component.experienceSegments().map(segment => segment.id)).toEqual([
      'criterion-tests',
      'criterion-patterns',
    ]);
    expect(host.querySelector('.xp-boost-item')).toBeNull();
  });

  it('maps dimension XP rows to the same colors as the correction dimensions', () => {
    fixture.componentRef.setInput('breakdown', {
      ...passed,
      kind: 'dimensions',
      rows: [
        row({ id: 'CORRECTNESS', dimension: 'CORRECTNESS', label: null }),
        row({ id: 'STYLE', dimension: 'STYLE', label: null }),
      ],
    });
    fixture.componentRef.setInput('experienceBreakdown', {
      totalAwarded: 70,
      rows: [
        { rowId: 'dimension-CORRECTNESS', xpAwarded: 56 },
        { rowId: 'dimension-STYLE', xpAwarded: 14 },
      ],
      modifiers: [],
    });
    fixture.detectChanges();

    const segments = component.experienceSegments();
    expect(segments.map(segment => segment.criterionId)).toEqual(['CORRECTNESS', 'STYLE']);
    expect(segments.map(segment => segment.color)).toEqual([
      'var(--accent-primary-fill)',
      'var(--category-1)',
    ]);
  });

  it('keeps the selected rubric row, XP segment and XP header in sync', () => {
    const linkedFixture = TestBed.createComponent(ResultXpLinkHostComponent);
    linkedFixture.detectChanges();
    const linkedHost = linkedFixture.nativeElement as HTMLElement;
    // The table opens ordered by weight, so the row is picked by what it is, not by its place.
    const testsToggle = linkedHost.querySelector<HTMLButtonElement>(
      'tr[data-row-id="tests"] .row-toggle',
    );
    testsToggle?.click();
    linkedFixture.detectChanges();

    expect(testsToggle?.getAttribute('aria-expanded')).toBe('true');
    expect(
      linkedHost
        .querySelector<HTMLButtonElement>('.xp-journey-segment.is-active')
        ?.getAttribute('aria-label'),
    ).toBe('Tests: +40 XP');
    expect(linkedHost.querySelector('.xp-journey-heading')?.textContent).toContain('Tests');
    expect(linkedHost.querySelector('.xp-journey-heading strong')?.textContent).toContain(
      '+40 / 70',
    );
    expect(linkedHost.querySelector('.xp-active-label')?.textContent).toContain(
      'de 70 XP por criterios',
    );
  });

  it('counts the compact result and XP each time the summary is entered', async () => {
    fixture.componentRef.setInput('experienceBreakdown', {
      totalAwarded: 275,
      rows: [{ rowId: 'criterion-tests', xpAwarded: 275 }],
      modifiers: [],
    });
    fixture.componentRef.setInput('compact', true);
    fixture.componentRef.setInput('textAnimationKey', 'attempt-a');
    fixture.componentRef.setInput('textAnimationActive', true);
    fixture.detectChanges();

    const result = (): string =>
      host.querySelector('.metric-value.pass .big')?.textContent?.trim() ?? '';
    const xp = (): string => host.querySelector('.metric-value.xp .mid')?.textContent?.trim() ?? '';
    const initialResult = Number(result().replace(',', '.'));
    const initialXp = Number(xp().replace('+', '').replace(',', '.'));
    expect(initialResult).toBeLessThan(91.5);
    expect(initialXp).toBeLessThan(275);
    expect(host.querySelector('.xp-journey')?.classList.contains('is-counting')).toBe(true);

    await new Promise<void>(resolve => setTimeout(resolve, 128));
    fixture.detectChanges();
    expect(Number(result().replace(',', '.'))).toBeGreaterThan(initialResult);
    expect(Number(xp().replace('+', '').replace(',', '.'))).toBeGreaterThan(initialXp);

    fixture.componentRef.setInput('textAnimationActive', false);
    fixture.detectChanges();
    fixture.componentRef.setInput('textAnimationActive', true);
    fixture.detectChanges();
    expect(result()).toBe('0');
    expect(xp()).toBe('+0');
  });

  it('starts the XP segment animation when the breakdown arrives after the result', () => {
    vi.useFakeTimers({ toFake: ['Date', 'setTimeout', 'clearTimeout'] });
    try {
      fixture.componentRef.setInput('experienceBreakdown', null);
      fixture.componentRef.setInput('textAnimationKey', 'late-breakdown');
      fixture.componentRef.setInput('textAnimationActive', true);
      fixture.detectChanges();
      vi.advanceTimersByTime(900);
      fixture.detectChanges();

      fixture.componentRef.setInput('experienceBreakdown', {
        totalAwarded: 80,
        rows: [{ rowId: 'criterion-tests', xpAwarded: 70 }],
        modifiers: [{ type: 'DAILY_STREAK_BOOST', bonusXp: 10, streakLength: 5, boostPercent: 10 }],
      });
      fixture.componentRef.setInput('experience', 80);
      fixture.detectChanges();

      expect(host.querySelector('.xp-journey')?.classList.contains('is-counting')).toBe(true);
      expect(component.displayedExperienceText()).toBe('0');
      vi.advanceTimersByTime(600);
      fixture.detectChanges();
      expect(Number(component.displayedExperienceText())).toBeGreaterThan(0);
      expect(Number(component.displayedExperienceText())).toBeLessThan(80);
      vi.advanceTimersByTime(2000);
      fixture.detectChanges();
      expect(component.displayedExperienceText()).toBe('80');
      expect(host.querySelector('.xp-journey')?.classList.contains('is-counting')).toBe(false);
    } finally {
      vi.useRealTimers();
    }
  });

  it('counts fixed streak bonuses before the animation ends when the breakdown arrives late', () => {
    vi.useFakeTimers({ toFake: ['Date', 'setTimeout', 'clearTimeout'] });
    try {
      fixture.componentRef.setInput('experience', 95);
      fixture.componentRef.setInput('experienceBreakdown', null);
      fixture.componentRef.setInput('textAnimationKey', 'late-fixed-bonus');
      fixture.componentRef.setInput('textAnimationActive', true);
      fixture.detectChanges();
      vi.advanceTimersByTime(900);
      fixture.detectChanges();
      fixture.componentRef.setInput('experienceBreakdown', {
        totalAwarded: 95,
        rows: [{ rowId: 'criterion-tests', xpAwarded: 70 }],
        modifiers: [
          { type: 'DAILY_STREAK_BOOST', bonusXp: 10, streakLength: 5, boostPercent: 10 },
          { type: 'DAILY_GOAL', bonusXp: 5, streakLength: 1, bonusCoins: 1 },
          { type: 'DAILY_STREAK', bonusXp: 10, streakLength: 5, bonusCoins: 2 },
        ],
      });
      fixture.detectChanges();
      for (let elapsed = 0; elapsed < 2100; elapsed += 100) {
        vi.advanceTimersByTime(100);
        fixture.detectChanges();
        expect(Number(component.displayedExperienceText())).toBeLessThanOrEqual(95);
      }
      expect(Number(component.displayedExperienceText())).toBeGreaterThan(90);
      vi.advanceTimersByTime(300);
      fixture.detectChanges();
      expect(component.displayedExperienceText()).toBe('95');
    } finally {
      vi.useRealTimers();
    }
  });

  it('draws one segment per evaluation as wide as its points, with the pass mark', () => {
    expect(component.segments().map(segment => segment.width)).toEqual([40, 51.5]);
    expect(host.querySelectorAll('.seg').length).toBe(2);
    expect(host.querySelector('.threshold-label')?.textContent).toContain(
      'Para aprobar: más de 60',
    );
  });

  it('checks an inclusive threshold against the scaled academic score, not technical quality', () => {
    fixture.componentRef.setInput('score', 6);
    fixture.componentRef.setInput('maxScore', 10);
    fixture.componentRef.setInput('breakdown', {
      ...passed,
      kind: 'dimensions',
      total: 42,
      thresholdInclusive: true,
    });
    fixture.detectChanges();
    const threshold = component.checks().find(check => check.key === 'threshold');
    expect(threshold?.status).toBe('pass');
    expect(threshold?.value).toBe('60');
    expect(host.querySelector('.threshold-label')?.textContent).toContain('Para aprobar: 60 o más');
    expect(host.textContent).toContain('/ 10');
  });

  it('fails the threshold check when only the technical quality exceeds it', () => {
    fixture.componentRef.setInput('score', 5);
    fixture.componentRef.setInput('maxScore', 10);
    fixture.componentRef.setInput('verdict', 'FAILED');
    fixture.detectChanges();
    const threshold = component.checks().find(check => check.key === 'threshold');
    expect(threshold?.status).toBe('fail');
    expect(threshold?.value).toBe('50');
  });

  it('names the evaluation that decided a failed verdict and gives no XP', () => {
    fixture.componentRef.setInput('verdict', 'FAILED');
    fixture.componentRef.setInput('experience', 0);
    fixture.componentRef.setInput('breakdown', {
      ...passed,
      total: 61,
      minimumsMet: false,
      rows: [row({ score: 50, contribution: 20, belowMinimum: true }), passed.rows[1]],
    });
    fixture.detectChanges();
    const text = host.textContent ?? '';
    expect(text).toContain(
      'Tu resultado supera los 60 puntos, pero Tests quedó por debajo de su mínimo.',
    );
    expect(component.checks().find(check => check.decisive)?.key).toBe('minimum-tests');
    expect(text).toContain('Sin XP');
    expect(component.gateFlag()?.text).toBe('Tests bajo el mínimo');
  });

  it('says the result reached the mark when a strict threshold still fails it', () => {
    fixture.componentRef.setInput('verdict', 'FAILED');
    fixture.componentRef.setInput('score', 60);
    fixture.componentRef.setInput('maxScore', 100);
    fixture.componentRef.setInput('breakdown', passed);
    fixture.detectChanges();

    const text = host.textContent ?? '';
    expect(text).toContain(
      'Tu resultado llegó a los 60 puntos, pero para aprobar hay que superarlos.',
    );
    expect(text).not.toContain('no llegó a los 60 puntos');
  });

  it('still says the result did not reach the mark when it sits below the threshold', () => {
    fixture.componentRef.setInput('verdict', 'FAILED');
    fixture.componentRef.setInput('score', 55);
    fixture.componentRef.setInput('maxScore', 100);
    fixture.componentRef.setInput('breakdown', passed);
    fixture.detectChanges();

    expect(host.textContent).toContain('Tu resultado no llegó a los 60 puntos.');
    expect(host.textContent).not.toContain('pero para aprobar hay que superarlos');
  });

  it('reads the boundary at the rounded score the engine compares, not the raw one', () => {
    fixture.componentRef.setInput('verdict', 'FAILED');
    fixture.componentRef.setInput('score', 59.5);
    fixture.componentRef.setInput('maxScore', 100);
    fixture.componentRef.setInput('breakdown', passed);
    fixture.detectChanges();

    // HALF_UP rounds 59.5 to 60 before the strict comparison, so it never fell short of the mark.
    expect(host.textContent).toContain(
      'Tu resultado llegó a los 60 puntos, pero para aprobar hay que superarlos.',
    );
  });
});
