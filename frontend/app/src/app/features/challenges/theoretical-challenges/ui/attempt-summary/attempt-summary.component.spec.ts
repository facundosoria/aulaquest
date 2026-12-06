import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n, spanishI18n } from '../../../../../core/i18n/i18n-testing';
import {
  AttemptFacts,
  AttemptSettlementDetails,
  AttemptSettlementSettled,
  AttemptSettlementStep,
} from '../../data-access/attempt-settlement.service';
import { AttemptItemsView } from '../../data-access/attempt-summary';
import { AttemptResult, AttemptResultStatus } from '../../data-access/student-attempt.models';
import { ChallengeProgress } from '../../data-access/student-attempt.service';

import { AttemptSummaryComponent } from './attempt-summary.component';

const i18n = spanishI18n();

const result = (
  status: AttemptResultStatus,
  overrides: Partial<AttemptResult> = {},
): AttemptResult => ({
  attemptId: 'a-1',
  status,
  submitted: status !== 'OPEN' && status !== 'DEADLINE_PASSED',
  correction: 'IMMEDIATE',
  grade: null,
  submittedAt: null,
  items: [],
  manuallyAdjusted: false,
  ...overrides,
});

/** 3 of 4 questions right: grade 75. */
const GRADED = result('GRADED', {
  grade: 75,
  submittedAt: '2026-10-27T09:58:00Z',
  items: [
    { itemVersionId: 40, pointsObtained: 0, pointsPossible: 25 },
    { itemVersionId: 10, pointsObtained: 25, pointsPossible: 25 },
    { itemVersionId: 30, pointsObtained: 25, pointsPossible: 25 },
    { itemVersionId: 20, pointsObtained: 25, pointsPossible: 25 },
  ],
});

const facts = (overrides: Partial<AttemptFacts> = {}): AttemptFacts => ({
  attemptNumber: 2,
  submittedAt: '2026-10-27T09:58:00Z',
  durationSeconds: 754,
  courseId: null,
  ...overrides,
});

const details = (overrides: Partial<AttemptSettlementDetails> = {}): AttemptSettlementDetails => ({
  facts: facts(),
  lifeOutcome: 'unchanged',
  livesNow: 3,
  maxLives: 3,
  ...overrides,
});

const PASSED: AttemptSettlementStep = {
  kind: 'settled',
  coins: 50,
  lives: 0,
  xp: 12,
  adjusted: false,
  passed: true,
  verdict: 'passed',
  ...details(),
};

const NO_ITEMS: AttemptItemsView = { consumed: [], pending: false };

describe('AttemptSummaryComponent', () => {
  let fixture: ComponentFixture<AttemptSummaryComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n()],
    });
  });

  const render = (
    value: AttemptResult,
    reward: AttemptSettlementStep | null = null,
    items: AttemptItemsView | null = NO_ITEMS,
    inputs: Record<string, unknown> = {},
  ): HTMLElement => {
    fixture = TestBed.createComponent(AttemptSummaryComponent);
    fixture.componentRef.setInput('result', value);
    fixture.componentRef.setInput('reward', reward);
    fixture.componentRef.setInput('items', items);
    for (const [name, input] of Object.entries(inputs)) fixture.componentRef.setInput(name, input);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };

  const text = (host: HTMLElement | Element | null): string =>
    host?.textContent?.replace(/\s+/g, ' ').trim() ?? '';

  const kpi = (host: HTMLElement, key: string): string =>
    text(host.querySelector(`[data-kpi="${key}"]`));

  describe('the verdict', () => {
    it('opens with the small label "Resultado" and the sentence of a passed attempt', () => {
      const host = render(GRADED, PASSED);

      expect(text(host.querySelector('.summary-eyebrow'))).toBe('Resultado');
      expect(text(host.querySelector('.summary-verdict'))).toBe('Aprobaste el desafío.');
      const status = host.querySelector('.summary-status');
      expect(status?.classList.contains('is-failed')).toBe(false);
      expect(status?.querySelector('generic-status-icon')).not.toBeNull();
    });

    it('says "No aprobaste el desafío." with the red symbol for a failed attempt', () => {
      const host = render(GRADED, {
        kind: 'nothing',
        verdict: 'failed',
        ...details({ lifeOutcome: 'unknown' }),
      });

      expect(text(host.querySelector('.summary-verdict'))).toBe('No aprobaste el desafío.');
      expect(host.querySelector('.summary-status')?.classList.contains('is-failed')).toBe(true);
    });

    it('draws no symbol and no sentence while Motor gives no verdict', () => {
      const host = render(GRADED, { ...PASSED, passed: false, verdict: 'unknown' });

      expect(host.querySelector('.summary-status')).toBeNull();
      expect(host.querySelector('.summary-verdict')).toBeNull();
      expect(text(host.querySelector('.summary-eyebrow'))).toBe('Resultado');
    });

    it('keeps the verdict when Accounting timed out after Motor answered', () => {
      const host = render(GRADED, { kind: 'timeout', facts: facts(), verdict: 'passed' });

      expect(text(host.querySelector('.summary-verdict'))).toBe('Aprobaste el desafío.');
    });

    it('titles the card with one h2 and skips no level', () => {
      const headings = [...render(GRADED, PASSED).querySelectorAll('h1, h2, h3, h4, h5, h6')];

      expect(headings.map(heading => heading.tagName)).toEqual(['H2']);
    });
  });

  describe('the four figures', () => {
    it('writes a whole grade with no decimals and a fractional one with the ones it has', () => {
      expect(kpi(render({ ...GRADED, grade: 100 }), 'score')).toContain('100 / 100');
      expect(kpi(render({ ...GRADED, grade: 87.5 }), 'score')).toContain('87,5 / 100');
      expect(kpi(render({ ...GRADED, grade: 87.25 }), 'score')).toContain('87,25 / 100');
    });

    it('shows the grade over the top of its scale, as a grade and not as points', () => {
      const host = render(GRADED, PASSED);

      expect(kpi(host, 'score')).toContain('Nota del intento');
      expect(kpi(host, 'score')).toContain('75 ');
      expect(kpi(host, 'score')).toContain('/ 100');
      expect(kpi(host, 'score')).toContain('Aprobado');
      expect(kpi(host, 'score')).not.toContain('pts');
    });

    it('says "Desaprobado" under the grade of a failed attempt', () => {
      const host = render(GRADED, { kind: 'nothing', verdict: 'failed', ...details() });

      expect(kpi(host, 'score')).toContain('Desaprobado');
    });

    it('shows the time in minutes with the seconds under it, like the practical review', () => {
      const host = render(GRADED, PASSED);

      expect(kpi(host, 'time')).toContain('Tiempo');
      expect(kpi(host, 'time')).toContain('12');
      expect(kpi(host, 'time')).toContain('min');
      expect(kpi(host, 'time')).toContain('34 s');
    });

    it('shows hours and minutes as the figure when it took an hour or more', () => {
      const host = render(GRADED, { ...PASSED, facts: facts({ durationSeconds: 27120 }) });

      expect(kpi(host, 'time')).toContain('7:32');
      expect(kpi(host, 'time')).toContain('h');
    });

    it('shows the seconds alone, once, when it took under a minute', () => {
      const host = render(GRADED, { ...PASSED, facts: facts({ durationSeconds: 18 }) });

      expect(kpi(host, 'time')).toContain('18');
      expect(kpi(host, 'time').match(/18/g)).toHaveLength(1);
    });

    it('puts the time the attempt allowed under the time it took', () => {
      const host = render(GRADED, { ...PASSED, facts: facts({ limitSeconds: 1200 }) });

      expect(kpi(host, 'time')).toContain('34 s · de 20 min');
    });

    it('shows no time limit on its own when Motor did not say how long it took', () => {
      const host = render(GRADED, {
        ...PASSED,
        facts: facts({ durationSeconds: null, limitSeconds: 1200 }),
      });

      expect(kpi(host, 'time')).not.toContain('20 min');
    });

    it('shows the attempt number with how many are left when the page knows them', () => {
      const progress: ChallengeProgress = { attemptsUsed: 2, attemptsLeft: 1 };
      const host = render(GRADED, PASSED, NO_ITEMS, { progress });

      expect(kpi(host, 'attempt')).toContain('2');
      expect(kpi(host, 'attempt')).toContain('de 3');
      expect(kpi(host, 'attempt')).toContain('Te quedan 1');
    });

    it('says there are none left when the attempts ran out', () => {
      const progress: ChallengeProgress = { attemptsUsed: 3, attemptsLeft: 0 };

      expect(kpi(render(GRADED, PASSED, NO_ITEMS, { progress }), 'attempt')).toContain(
        'Sin intentos restantes',
      );
    });

    it('shows only the number when the remaining attempts are unknown', () => {
      const host = render(GRADED, PASSED);

      expect(kpi(host, 'attempt')).toContain('2');
      expect(kpi(host, 'attempt')).not.toContain('Te quedan');
      expect(kpi(host, 'attempt')).not.toContain(' de ');
    });

    it("numbers the attempt with the page's when Motor did not say it", () => {
      const host = render(GRADED, { ...PASSED, facts: facts({ attemptNumber: null }) }, NO_ITEMS, {
        knownAttemptNumber: 4,
      });

      expect(kpi(host, 'attempt')).toContain('4');
    });

    it('tolerates a null attempt number (recovery and LLM attempts)', () => {
      const host = render(GRADED, { ...PASSED, facts: facts({ attemptNumber: null }) });

      expect(kpi(host, 'attempt')).toContain('—');
    });

    it('shows the delivery date big and its hour under it', () => {
      const host = render(GRADED, PASSED);

      expect(kpi(host, 'delivered')).toContain('Entrega');
      expect(kpi(host, 'delivered')).not.toContain('—');
      expect(kpi(host, 'delivered')).toMatch(/\d{1,2}:\d{2} h/);
    });

    it("dates the delivery with the result's time, which carries its zone, over Motor's", () => {
      // Motor's zoneless time would read as the browser's local time: three hours off in UTC.
      const withZone = render(
        { ...GRADED, submittedAt: '2026-10-27T12:58:00Z' },
        { ...PASSED, facts: facts({ submittedAt: '2026-10-27T09:58:00' }) },
      );
      const zoned = kpi(withZone, 'delivered');
      const fromMotor = kpi(
        render(
          { ...GRADED, submittedAt: null },
          { ...PASSED, facts: facts({ submittedAt: '2026-10-27T12:58:00Z' }) },
        ),
        'delivered',
      );

      expect(zoned).toBe(fromMotor);
    });

    it('keeps the grade and the delivery of the result when the settlement timed out', () => {
      const host = render(GRADED, { kind: 'timeout' });

      expect(kpi(host, 'score')).toContain('75 ');
      expect(kpi(host, 'delivered')).not.toContain('—');
      expect(host.querySelector('.summary-verdict')).toBeNull();
    });

    it('names the grade as adjusted by the professor when the result says so', () => {
      expect(text(render({ ...GRADED, manuallyAdjusted: true }))).toContain(
        'Nota ajustada por el profesor',
      );
      expect(text(render(GRADED))).not.toContain('Nota ajustada por el profesor');
    });

    it('does not list the questions: that detail is in "Ver revisión"', () => {
      const host = render(GRADED, PASSED);

      expect(host.querySelector('ol')).toBeNull();
      expect(text(host)).not.toContain('preguntas correctas');
    });
  });

  describe('the grade scale of 10 (HU71)', () => {
    it('shows the grade divided by 10', () => {
      const host = render({ ...GRADED, gradeScale: 10 });

      expect(kpi(host, 'score')).toContain('7,5 ');
      expect(kpi(host, 'score')).toContain('/ 10');
    });

    it('rounds 87,55 up to 8,76', () => {
      expect(kpi(render({ ...GRADED, grade: 87.55, gradeScale: 10 }), 'score')).toContain('8,76');
    });

    it('stays on 100 when the result carries no scale', () => {
      expect(kpi(render({ ...GRADED, gradeScale: undefined }), 'score')).toContain('/ 100');
    });
  });

  describe('the rewards strip', () => {
    const earned = (host: HTMLElement): string => text(host.querySelector('.summary-earned'));

    it('shows no strip when there is no settlement step (a test attempt)', () => {
      const host = render(GRADED, null);

      expect(host.querySelector('.summary-earned')).toBeNull();
      expect(kpi(host, 'score')).toContain('Nota del intento');
    });

    it('shows the XP and the coins the attempt gave', () => {
      const host = render(GRADED, PASSED);

      expect(host.querySelector('.earned-xp')?.textContent).toContain('+12 XP');
      expect(host.querySelector('.earned-coins')?.textContent).toContain('+50');
      expect(host.querySelector('.earned-coins')?.textContent).toContain('monedas');
      expect(earned(host)).toContain('Recompensas');
    });

    describe('daily goal and streak bonuses', () => {
      const withBonus = (
        modifiers: NonNullable<AttemptSettlementSettled['experienceBreakdown']>['modifiers'],
        overrides: Partial<AttemptSettlementSettled> = {},
      ): AttemptSettlementStep => ({
        ...PASSED,
        xp: 251,
        coins: 237,
        experienceBreakdown: { totalAwarded: 251, rows: [], modifiers },
        ...overrides,
      });
      const DAILY_GOAL = {
        type: 'DAILY_GOAL',
        bonusXp: 1,
        streakLength: 1,
        bonusCoins: 137,
      } as const;
      const bonusOf = (host: HTMLElement, cell: string): string =>
        text(host.querySelector(`${cell} .earned-bonus`));

      it('shows the bonus apart from what the challenge gave, with its tag', () => {
        const host = render(GRADED, withBonus([DAILY_GOAL]));

        expect(text(host.querySelector('.earned-xp > .earned-value'))).toBe('+250 XP');
        expect(bonusOf(host, '.earned-xp')).toBe('+1 XP Bono');
        expect(text(host.querySelector('.earned-coins > .earned-value'))).toBe('+100');
        expect(bonusOf(host, '.earned-coins')).toBe('+137 Bono');
      });

      it('adds up every daily goal and streak bonus, and leaves the streak boosts out', () => {
        const host = render(
          GRADED,
          withBonus([
            DAILY_GOAL,
            { type: 'CHALLENGE_STREAK', bonusXp: 4, streakLength: 3, bonusCoins: 10 },
            { type: 'DAILY_STREAK_BOOST', bonusXp: 20, streakLength: 2, boostPercent: 10 },
          ]),
        );

        expect(text(host.querySelector('.earned-xp > .earned-value'))).toBe('+246 XP');
        expect(bonusOf(host, '.earned-xp')).toBe('+5 XP Bono');
        expect(text(host.querySelector('.earned-coins > .earned-value'))).toBe('+90');
        expect(bonusOf(host, '.earned-coins')).toBe('+147 Bono');
      });

      it('shows the amounts whole without a breakdown, or with a bonus that does not fit', () => {
        const steps: AttemptSettlementStep[] = [
          { ...PASSED, xp: 251, coins: 237 },
          withBonus([{ ...DAILY_GOAL, bonusXp: 251, bonusCoins: 300 }]),
        ];
        for (const step of steps) {
          const host = render(GRADED, step);

          expect(text(host.querySelector('.earned-xp > .earned-value'))).toBe('+251 XP');
          expect(text(host.querySelector('.earned-coins > .earned-value'))).toBe('+237');
          expect(host.querySelector('.earned-bonus')).toBeNull();
        }
      });
    });

    it('says in words that no XP or coins were gained, dimmed', () => {
      const host = render(GRADED, { ...PASSED, xp: 0, coins: 0 });

      expect(text(host.querySelector('.earned-xp'))).toBe('Sin XP');
      expect(text(host.querySelector('.earned-coins'))).toBe('Sin monedas');
      expect(host.querySelector('.earned-xp')?.classList.contains('is-empty')).toBe(true);
    });

    it('does not claim "no XP" while Motor has not reported it', () => {
      const host = render(GRADED, { ...PASSED, xp: undefined });

      expect(text(host.querySelector('.earned-xp'))).toBe(
        i18n.t('attemptResult.reward.notConfirmed'),
      );
    });

    it('says the coins are unavailable when the ledger could not be read', () => {
      const host = render(GRADED, { ...PASSED, coins: null, coinsUnavailable: true });

      expect(text(host.querySelector('.earned-coins'))).toBe(
        i18n.t('attemptResult.reward.coins.unavailable'),
      );
    });

    it('says the coins are being confirmed while Accounting has not answered', () => {
      const host = render(GRADED, { ...PASSED, coins: null, coinsStatus: 'PENDING' });

      expect(text(host.querySelector('.earned-coins'))).toBe(
        i18n.t('attemptResult.reward.confirming'),
      );
    });

    it('shows the lives after the attempt and that none were lost, as the practical review does', () => {
      const host = render(GRADED, PASSED);

      expect(host.querySelector('.summary-earned.has-lives')).not.toBeNull();
      expect(text(host.querySelector('.earned-lives'))).toContain('3 / 3');
      expect(text(host.querySelector('.earned-lives'))).toContain('No perdiste vidas');
    });

    it('says a life was lost, or that a shield saved it', () => {
      const lost = render(GRADED, {
        ...PASSED,
        verdict: 'failed',
        lifeOutcome: 'lost',
        livesNow: 2,
      });
      expect(text(lost.querySelector('.earned-lives'))).toContain('2 / 3');
      expect(text(lost.querySelector('.earned-lives'))).toContain('Perdiste 1 vida');

      const shielded = render(GRADED, { ...PASSED, verdict: 'failed', lifeOutcome: 'shielded' });
      expect(text(shielded.querySelector('.earned-lives'))).toContain('el escudo la protegió');
    });

    it('says the lives cannot be verified when Accounting could not confirm them', () => {
      const host = render(GRADED, { ...PASSED, livesStatus: 'UNKNOWN' });

      expect(text(host.querySelector('.earned-lives'))).toContain(
        i18n.t('attemptResult.reward.notVerifiable'),
      );
    });

    it('draws no lives while the settlement knows nothing about them', () => {
      const host = render(GRADED, { kind: 'timeout' });

      expect(host.querySelector('.earned-lives')).toBeNull();
      expect(host.querySelector('.summary-earned.has-lives')).toBeNull();
    });

    it('says the student entered without items when the attempt consumed none', () => {
      const host = render(GRADED, PASSED);

      expect(text(host.querySelector('.earned-items'))).toBe('Entraste sin ítems en este intento.');
      expect(host.querySelector('.earned-chip')).toBeNull();
    });

    it('lists the consumed items it is given as chips', () => {
      const host = render(GRADED, PASSED, {
        consumed: [
          {
            id: 'i-1',
            effect: 'BOOST_XP',
            name: 'Elixir de XP',
            art: { kind: 'xp-boost', tier: 1 },
            remainingUses: 0,
            maxCharges: 1,
          },
        ],
        pending: false,
      });

      expect(text(host.querySelector('.earned-items'))).toContain('Ítems consumidos');
      expect(text(host.querySelector('.earned-chip'))).toBe('Elixir de XP');
      expect(host.querySelector('.summary-earned.has-items')).not.toBeNull();
    });

    it('lists the items of the economic breakdown when Accounting confirmed it', () => {
      const host = render(
        GRADED,
        {
          ...PASSED,
          itemsStatus: 'CONFIRMED',
          breakdownItems: [
            {
              itemInstanceId: 'i-9',
              itemName: 'Escudo',
              itemType: 'SHIELD',
              netChargesSpent: 1,
            } as never,
          ],
        },
        null,
      );

      expect(text(host.querySelector('.earned-chip'))).toBe('Escudo');
    });

    it('says the items cannot be read when their summary failed', () => {
      const host = render(GRADED, PASSED, null);

      expect(text(host.querySelector('.earned-items'))).toBe(
        i18n.t('attemptResult.reward.items.unavailable'),
      );
    });

    it('says the student entered without items when Motor lists none', () => {
      const host = render(GRADED, PASSED, NO_ITEMS);

      expect(text(host.querySelector('.earned-items'))).toBe('Entraste sin ítems en este intento.');
    });

    it('says the items are not verifiable, not entered, when Accounting cannot tell them', () => {
      const host = render(GRADED, { ...PASSED, itemsStatus: 'UNKNOWN' }, NO_ITEMS);

      expect(text(host.querySelector('.earned-items'))).toBe(
        i18n.t('attemptResult.reward.notVerifiable'),
      );
    });

    it('says the items are still being read while their summary loads', () => {
      const host = render(GRADED, PASSED, null, { itemsLoading: true });

      expect(text(host.querySelector('.earned-items'))).toBe(
        i18n.t('attemptResult.reward.items.loading'),
      );
    });

    it('says there is no news yet when an item is still pending', () => {
      const host = render(GRADED, PASSED, { consumed: [], pending: true });

      expect(text(host.querySelector('.earned-items'))).toBe(
        i18n.t('attemptResult.reward.items.noNews'),
      );
    });

    it('shows the processing state instead of the strip while the rewards are calculated', () => {
      const host = render(GRADED, { kind: 'settling' });

      expect(host.querySelector('.summary-earned')).toBeNull();
      expect(text(host)).toContain(i18n.t('attemptResult.reward.settling'));
    });
  });

  describe('without a grade', () => {
    it('draws no card while a professor corrects it, and keeps "Ver revisión"', () => {
      const host = render(
        result('UNDER_REVIEW', {
          correction: 'DEFERRED',
          items: [{ itemVersionId: 10, pointsObtained: null, pointsPossible: 25 }],
        }),
        { kind: 'pending-manual' },
      );

      expect(host.querySelector('generic-card')).toBeNull();
      expect(text(host)).not.toContain('Nota del intento');
      expect(text(host)).toContain(i18n.t('practicalReview.tabs.openTechnical'));
    });

    it('leaves "Ver mis respuestas" out where the page shows the answers on a tab', () => {
      const host = render(
        result('UNDER_REVIEW', {
          correction: 'DEFERRED',
          items: [{ itemVersionId: 10, pointsObtained: null, pointsPossible: 25 }],
        }),
        { kind: 'pending-manual' },
      );
      fixture.componentRef.setInput('canViewAnswers', false);
      fixture.detectChanges();

      expect(text(host)).not.toContain(i18n.t('theoretical.attempt.result.viewAnswers'));
    });
  });

  describe('actions', () => {
    it('asks for "Ver revisión" under the card', () => {
      const host = render(GRADED, PASSED);
      let asked = 0;
      fixture.componentInstance.viewAnswers.subscribe(() => asked++);

      host.querySelector<HTMLElement>('.actions generic-button button')?.click();

      expect(asked).toBe(1);
      expect(text(host.querySelector('.actions'))).toBe('Ver revisión');
      expect(host.querySelector('generic-card .actions')).toBeNull();
    });

    it('takes the actions to the bottom edge, to the right, when the page leaves more room', () => {
      render(GRADED, PASSED);

      const styles = Array.from(document.querySelectorAll('style'))
        .map(style => style.textContent ?? '')
        .join('');
      expect(styles).toMatch(/\.actions[^{,]*\{[^}]*margin-block-start:\s*auto/);
      expect(styles).toMatch(/\.actions[^{,]*\{[^}]*justify-content:\s*flex-end/);
    });

    it('has no other way back: the page header owns it', () => {
      const host = render(GRADED, PASSED);

      expect(host.querySelectorAll('.actions generic-button')).toHaveLength(1);
      expect(text(host)).not.toContain('Volver');
    });

    it('offers no "Ver revisión" when the attempt has no questions to show', () => {
      const host = render({ ...GRADED, items: [] }, PASSED);

      expect(text(host)).not.toContain(i18n.t('practicalReview.tabs.openTechnical'));
    });

    it('offers "Ver revisión" for a graded attempt whose correction is withheld', () => {
      const host = render({ ...GRADED, items: [] }, PASSED, NO_ITEMS, { questionCount: 2 });

      expect(text(host)).toContain(i18n.t('practicalReview.tabs.openTechnical'));
    });

    it('offers no "Ver revisión" on a challenge that shows the grade alone', () => {
      const host = render({ ...GRADED, items: [] }, PASSED, NO_ITEMS, {
        questionCount: 2,
        answersVisible: false,
      });

      expect(text(host)).not.toContain(i18n.t('practicalReview.tabs.openTechnical'));
    });

    it('offers no "Ver revisión" on a practice quiz', () => {
      const host = render(GRADED, PASSED, NO_ITEMS, { canViewAnswers: false });

      expect(text(host)).not.toContain(i18n.t('practicalReview.tabs.openTechnical'));
    });

    it('projects what the page adds next to the actions', () => {
      @Component({
        imports: [AttemptSummaryComponent],
        template: `
          <app-attempt-summary [result]="result()">
            <span class="extra">x</span>
          </app-attempt-summary>
        `,
      })
      class HostComponent {
        readonly result = signal(GRADED);
      }

      const host = TestBed.createComponent(HostComponent);
      host.detectChanges();

      expect((host.nativeElement as HTMLElement).querySelector('.actions .extra')).not.toBeNull();
    });
  });
});
