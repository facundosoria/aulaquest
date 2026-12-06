import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n, spanishI18n } from '../../../../../core/i18n/i18n-testing';
import {
  AttemptSettlementDetails,
  AttemptSettlementStep,
} from '../../data-access/attempt-settlement.service';
import { MotorExperienceBreakdown } from '../../../practical-review/data-access/attempt-feedback.models';
import { AttemptItemsView, ConsumedItem } from '../../data-access/attempt-summary';

import { AttemptRewardComponent } from './attempt-reward.component';

const i18n = spanishI18n();

/** The summary data that goes with every settled or unchanged answer. */
const details = (overrides: Partial<AttemptSettlementDetails> = {}): AttemptSettlementDetails => ({
  facts: { attemptNumber: 1, submittedAt: null, durationSeconds: null, courseId: null },
  lifeOutcome: 'unchanged',
  livesNow: 3,
  maxLives: 3,
  ...overrides,
});

/** A passed attempt that earned coins and XP. */
const passed = (overrides: Partial<AttemptSettlementDetails> = {}): AttemptSettlementStep => ({
  kind: 'settled',
  coins: 50,
  lives: 0,
  xp: 12,
  adjusted: false,
  passed: true,
  verdict: 'passed',
  ...details(overrides),
});

const consumed = (overrides: Partial<ConsumedItem> = {}): ConsumedItem => ({
  id: 'i-1',
  effect: 'BOOST_XP',
  name: 'Elixir de XP',
  art: { kind: 'xp-boost', tier: 1 },
  remainingUses: 0,
  maxCharges: 1,
  ...overrides,
});

const itemsOf = (list: ConsumedItem[], pending = false): AttemptItemsView => ({
  consumed: list,
  pending,
});

describe('AttemptRewardComponent', () => {
  let fixture: ComponentFixture<AttemptRewardComponent>;

  const show = (
    step: AttemptSettlementStep | null,
    items: AttemptItemsView | null = itemsOf([]),
  ): HTMLElement => {
    fixture.componentRef.setInput('step', step);
    fixture.componentRef.setInput('items', items);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };

  const region = (): HTMLElement | null =>
    (fixture.nativeElement as HTMLElement).querySelector('section');

  const text = (host: HTMLElement): string => host.textContent?.replace(/\s+/g, ' ').trim() ?? '';

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(AttemptRewardComponent);
  });

  it('renders nothing without a step', () => {
    show(null);

    expect(region()).toBeNull();
  });

  it('shows the recorded coin multiplier and fractional bonus without adding XP', () => {
    const host = show({
      ...passed(),
      experienceBreakdown: {
        totalAwarded: 12,
        rows: [{ rowId: 'base', xpAwarded: 12 }],
        modifiers: [
          {
            type: 'ITEM_COINS_BOOST',
            effect: 'BOOST_COINS',
            multiplier: 1.35,
            bonusXp: 0,
            bonusCoins: 3.5,
          },
        ],
      },
    } as AttemptSettlementStep);
    expect(text(host)).toContain('1,35');
    expect(text(host)).toContain('3,5');
  });

  it('announces the correction politely and marks it busy while it runs', () => {
    show({ kind: 'correcting' });

    expect(region()?.getAttribute('aria-live')).toBe('polite');
    expect(region()?.getAttribute('aria-busy')).toBe('true');
    expect(region()?.textContent).toContain(i18n.t('attemptResult.reward.correcting'));
  });

  it('marks the region busy while the movements are awaited and idle once it answers', () => {
    show({ kind: 'settling' });
    expect(region()?.getAttribute('aria-busy')).toBe('true');
    expect(region()?.textContent).toContain(i18n.t('attemptResult.reward.settling'));

    show({ kind: 'timeout' });
    expect(region()?.getAttribute('aria-busy')).toBe('false');
    expect(region()?.textContent).toContain(i18n.t('attemptResult.reward.timeout'));
  });

  it('says nothing could be confirmed when Accounting has no such account', () => {
    show({ kind: 'timeout', reason: 'unconfirmed' });

    expect(region()?.textContent).toContain(i18n.t('attemptResult.reward.unconfirmed'));
    expect(region()?.textContent).not.toContain(i18n.t('attemptResult.reward.timeout'));
  });

  describe('a late answer', () => {
    const notConfirmed = i18n.t('attemptResult.reward.notConfirmed');

    it('keeps the breakdown and marks only the coins when Motor answered', () => {
      const el = show(
        {
          kind: 'timeout',
          facts: details().facts,
          verdict: 'passed',
          lifeOutcome: 'unchanged',
          livesNow: 3,
          maxLives: 5,
          xp: 12,
        },
        itemsOf([consumed()]),
      );

      // The status line first, naming only the coins (the life is known), then the same lines as a
      // settled answer.
      expect(text(el)).toContain(i18n.t('attemptResult.reward.timeoutCoins'));
      expect(text(el)).not.toContain(i18n.t('attemptResult.reward.timeout'));
      expect(el.querySelector('.lives .res-num')?.textContent?.trim()).toBe('3/5');
      expect(el.querySelector('.lives-hint')?.textContent?.trim()).toBe(
        i18n.t('attemptResult.reward.lives.unchanged'),
      );
      expect(el.querySelector('.coins dt')?.textContent?.trim()).toBe(
        i18n.t('attemptResult.reward.coinsLabel'),
      );
      expect(el.querySelector('.coins .hint')?.textContent?.trim()).toBe(notConfirmed);
      expect(el.querySelector('.amount-coins')).toBeNull();
      expect(el.querySelector('.amount-xp')?.textContent?.trim()).toBe('+12');
      expect(el.querySelector('.items-col')?.textContent).toContain('Elixir de XP');
      expect(el.querySelector('.note')).toBeNull();
    });

    it('says the result is final for an attempt from before lives tracking, and shows its coins', () => {
      const el = show({
        kind: 'timeout',
        reason: 'unverified',
        coins: 40,
        facts: details().facts,
        verdict: 'failed',
        lifeOutcome: 'unknown',
        livesNow: 2,
        maxLives: 3,
        xp: 10,
      });

      // Final, not waiting: the status names the attempt's age, never "it will arrive".
      expect(text(el)).toContain(i18n.t('attemptResult.reward.unverified'));
      expect(text(el)).not.toContain(i18n.t('attemptResult.reward.timeout'));
      // The coins the ledgers confirmed still show as an amount, with the XP.
      expect(el.querySelector('.amount-coins')?.textContent?.trim()).toBe('+40');
      expect(el.querySelector('.coins .hint')).toBeNull();
      expect(el.querySelector('.amount-xp')?.textContent?.trim()).toBe('+10');
      expect(el.querySelector('.lives-hint')?.textContent?.trim()).toBe(
        i18n.t('attemptResult.reward.lives.unknown'),
      );
    });

    it('says no XP was earned when Motor gave none, and the life it knows', () => {
      const el = show({
        kind: 'timeout',
        facts: details().facts,
        verdict: 'failed',
        lifeOutcome: 'lost',
        livesNow: 2,
        maxLives: 3,
        xp: 0,
      });

      expect(el.querySelector('.xp .hint')?.textContent?.trim()).toBe(
        i18n.t('attemptResult.reward.xp.none'),
      );
      expect(el.querySelector('.lives-hint')?.textContent?.trim()).toBe(
        i18n.t('attemptResult.reward.lives.lost'),
      );
    });

    it('marks the coins and the XP, and says the life is unknown, when Motor did not answer', () => {
      const el = show({ kind: 'timeout' });

      expect(el.querySelector('.coins .hint')?.textContent?.trim()).toBe(notConfirmed);
      expect(el.querySelector('.xp .hint')?.textContent?.trim()).toBe(notConfirmed);
      expect(el.querySelector('.lives .res-num')).toBeNull();
      expect(el.querySelector('.lives-hint')?.textContent?.trim()).toBe(
        i18n.t('attemptResult.reward.lives.unknown'),
      );
    });

    it('says the XP is not confirmed, never "no XP", when Motor did not report it', () => {
      const settled = show({
        kind: 'settled',
        coins: 50,
        lives: 0,
        adjusted: false,
        passed: true,
        verdict: 'passed',
        ...details(),
      });
      expect(settled.querySelector('.xp .hint')?.textContent?.trim()).toBe(notConfirmed);
      expect(settled.querySelector('.amount-xp')).toBeNull();

      const unchanged = show({ kind: 'nothing', verdict: 'unknown', ...details() });
      expect(unchanged.querySelector('.xp .hint')?.textContent?.trim()).toBe(notConfirmed);

      const late = show({ kind: 'timeout', facts: details().facts, verdict: 'unknown' });
      expect(late.querySelector('.xp .hint')?.textContent?.trim()).toBe(notConfirmed);
    });

    it('keeps the breakdown when nothing can be confirmed either', () => {
      const el = show({ kind: 'timeout', reason: 'unconfirmed', verdict: 'passed', xp: 0 });

      expect(text(el)).toContain(i18n.t('attemptResult.reward.unconfirmed'));
      // A 404 will not heal by waiting: the coins could not be confirmed, not "not yet".
      expect(el.querySelector('.coins .hint')?.textContent?.trim()).toBe(
        i18n.t('attemptResult.reward.coins.unconfirmed'),
      );
    });

    it('names only the coins when the account is missing but the life is known', () => {
      const el = show({
        kind: 'timeout',
        reason: 'unconfirmed',
        facts: details().facts,
        verdict: 'failed',
        lifeOutcome: 'lost',
        xp: 0,
      });

      expect(text(el)).toContain(i18n.t('attemptResult.reward.unconfirmedCoins'));
      expect(text(el)).not.toContain(i18n.t('attemptResult.reward.unconfirmed'));
      expect(el.querySelector('.lives-hint')?.textContent?.trim()).toBe(
        i18n.t('attemptResult.reward.lives.lost'),
      );
      expect(el.querySelector('.coins .hint')?.textContent?.trim()).toBe(
        i18n.t('attemptResult.reward.coins.unconfirmed'),
      );
    });
  });

  it('says the coins could not be read instead of an amount, and keeps the rest', () => {
    const el = show({
      kind: 'settled',
      coins: 0,
      lives: -1,
      xp: 0,
      adjusted: false,
      passed: false,
      verdict: 'failed',
      ...details({ lifeOutcome: 'lost', coinsUnavailable: true }),
    });

    expect(el.querySelector('.amount-coins')).toBeNull();
    expect(el.querySelector('.coins .hint')?.textContent?.trim()).toBe(
      i18n.t('attemptResult.reward.coins.unavailable'),
    );
    expect(text(el)).toContain(i18n.t('attemptResult.reward.lives.lost'));
  });

  it('says the reward waits for the professor when the correction is manual', () => {
    show({ kind: 'pending-manual' });

    expect(region()?.textContent).toContain(i18n.t('attemptResult.reward.pendingManual'));
    expect(region()?.querySelector('.lines')).toBeNull();
  });

  describe('a passed attempt', () => {
    it('shows only the coins and XP earned with an explicit sign, and the lives unchanged', () => {
      const el = show(passed());

      expect(el.querySelector('.amount-coins')?.textContent?.trim()).toBe('+50');
      expect(el.querySelector('.amount-xp')?.textContent?.trim()).toBe('+12');
      // A gain is the number alone, under its label ("Monedas ganadas", "XP adquirido").
      expect(el.querySelector('.coins .hint')).toBeNull();
      // The XP row adds the title of where it comes from; the number itself carries no hint.
      expect(el.querySelector('.xp dd.hint:not(.breakdown-title)')).toBeNull();
      expect(el.querySelector('.coins .res-k')?.textContent?.trim()).toBe(
        i18n.t('attemptResult.reward.coinsLabel'),
      );
      expect(el.querySelector('.xp .res-k')?.textContent?.trim()).toBe(
        i18n.t('attemptResult.reward.xpLabel'),
      );
      expect(el.querySelector('generic-progress')).not.toBeNull();
      expect(text(el)).toContain(i18n.t('attemptResult.reward.lives.unchanged'));
      expect(text(el)).not.toContain(i18n.t('attemptResult.reward.adjusted'));
    });

    it('writes a lot of lives as the number alone, one heart each would overflow the card', () => {
      const el = show(passed({ livesNow: 4, maxLives: 100 }));

      expect(el.querySelector('.lives generic-progress')).toBeNull();
      expect(el.querySelector('.lives .res-num')?.textContent?.trim()).toBe('4/100');
    });

    it('lists the item that was consumed, with the name of the inventory', () => {
      const el = show(passed(), itemsOf([consumed()]));

      expect(text(el)).toContain('Elixir de XP');
      expect(text(el)).toContain(i18n.t('attemptResult.reward.items.consumed'));
    });

    it('names an item the inventory does not have by its effect', () => {
      const el = show(passed(), itemsOf([consumed({ name: null })]));

      expect(el.querySelector('.item-name')?.textContent?.trim()).toBe(
        i18n.t('challengeItemRecap.itemNames.BOOST_XP'),
      );
    });

    it('tells an item that only lost a charge how many are left', () => {
      const el = show(
        passed(),
        itemsOf([
          consumed({
            effect: 'ABSORB_FAILURE',
            name: 'Escudo de roble',
            remainingUses: 2,
            maxCharges: 3,
          }),
        ]),
      );

      expect(text(el)).toContain(i18n.t('attemptResult.reward.items.charge', { left: 2, max: 3 }));
    });

    it('says the item was used when its charges cannot be told', () => {
      const el = show(passed(), itemsOf([consumed({ remainingUses: null, maxCharges: null })]));

      expect(el.querySelector('.item .hint')?.textContent?.trim()).toBe(
        i18n.t('attemptResult.reward.items.used'),
      );
    });
  });

  describe('a failed attempt', () => {
    // Motor reports 0 XP for a failed attempt: an explicit 0, so the line says no XP was earned.
    const failed = (overrides: Partial<AttemptSettlementDetails> = {}): AttemptSettlementStep => ({
      kind: 'nothing',
      verdict: 'failed',
      xp: 0,
      ...details(overrides),
    });

    it('says in words that no coins and no XP were earned, never a lone 0', () => {
      const el = show(failed({ lifeOutcome: 'unknown' }));

      expect(el.querySelector('.amount-coins')).toBeNull();
      expect(el.querySelector('.amount-xp')).toBeNull();
      expect(el.querySelector('.coins .hint')?.textContent?.trim()).toBe(
        i18n.t('attemptResult.reward.coins.none'),
      );
      expect(el.querySelector('.xp .hint')?.textContent?.trim()).toBe(
        i18n.t('attemptResult.reward.xp.none'),
      );
      // The icon and the label stay, so the line keeps its place.
      expect(el.querySelector('.coins .res-ico')).not.toBeNull();
      expect(el.querySelector('.coins .res-k')?.textContent?.trim()).toBe(
        i18n.t('attemptResult.reward.coinsLabel'),
      );
    });

    it('never shows a negative amount: a lower net says no coins were earned', () => {
      const el = show({
        kind: 'settled',
        coins: -10,
        lives: 0,
        xp: 0,
        adjusted: true,
        passed: false,
        verdict: 'failed',
        ...details({ lifeOutcome: 'unknown' }),
      });

      expect(el.querySelector('.amount-coins')).toBeNull();
      expect(el.querySelector('.coins .hint')?.textContent?.trim()).toBe(
        i18n.t('attemptResult.reward.coins.none'),
      );
      // The rectification that lowered it is told by the adjustment note.
      expect(text(el)).toContain(i18n.t('attemptResult.reward.adjusted'));
    });

    it('announces the life lost, with the debit', () => {
      const el = show({
        kind: 'settled',
        coins: 0,
        lives: -1,
        xp: 0,
        adjusted: false,
        passed: false,
        verdict: 'failed',
        ...details({ lifeOutcome: 'lost', livesNow: 2 }),
      });

      // The hearts show how many are left; the small sentence says one was lost.
      expect(el.querySelector('generic-progress')).not.toBeNull();
      expect(text(el)).toContain(i18n.t('attemptResult.reward.lives.lost'));
    });

    it('falls back to a sentence when the most lives are unknown', () => {
      const el = show(failed({ lifeOutcome: 'unknown', livesNow: 2, maxLives: null }));

      expect(el.querySelector('generic-progress')).toBeNull();
      expect(el.querySelector('.lives .res-num')?.textContent?.trim()).toBe('2');
    });

    it('announces the shield protected the life, and lists the shield', () => {
      const shield = consumed({ effect: 'ABSORB_FAILURE', name: 'Escudo de roble' });
      const el = show(failed({ lifeOutcome: 'shielded' }), itemsOf([shield]));

      // The lives say nothing changed; the shield is the one that says it protected the life.
      expect(el.querySelector('.lives .hint')?.textContent?.trim()).toBe(
        i18n.t('attemptResult.reward.lives.unchanged'),
      );
      expect(el.querySelector('.item .hint')?.textContent?.trim()).toBe(
        i18n.t('attemptResult.reward.lives.shielded'),
      );
      expect(text(el)).toContain('Escudo de roble');
    });

    it('reads the shield from the items when the settlement could not tell the life', () => {
      const shield = consumed({ effect: 'ABSORB_FAILURE', name: 'Escudo de roble' });
      const el = show(failed({ lifeOutcome: 'unknown' }), itemsOf([shield]));

      expect(text(el)).not.toContain(i18n.t('attemptResult.reward.lives.unknown'));
      expect(el.querySelector('.item .hint')?.textContent?.trim()).toBe(
        i18n.t('attemptResult.reward.lives.shielded'),
      );
    });

    it('says the life could not be confirmed and that the student entered without items', () => {
      const el = show(failed({ lifeOutcome: 'unknown' }));

      expect(text(el)).toContain(i18n.t('attemptResult.reward.lives.unknown'));
      expect(text(el)).toContain(i18n.t('attemptResult.reward.items.noneEntered'));
      expect(text(el)).not.toContain(i18n.t('attemptResult.reward.items.unavailable'));
    });

    it('does not guess the items when their summary could not be read', () => {
      const el = show(failed({ lifeOutcome: 'unknown' }), null);

      expect(text(el)).toContain(i18n.t('attemptResult.reward.lives.unknown'));
      expect(text(el)).toContain(i18n.t('attemptResult.reward.items.unavailable'));
    });
  });

  describe('the items column', () => {
    it('says the items are being read while their summary loads', () => {
      fixture.componentRef.setInput('itemsLoading', true);
      const el = show(passed(), null);

      expect(text(el)).toContain(i18n.t('attemptResult.reward.items.loading'));
      expect(text(el)).not.toContain(i18n.t('attemptResult.reward.items.unavailable'));
    });

    it('lists the consumed items and says there is no news while others stay pending', () => {
      const el = show(passed(), itemsOf([consumed()], true));

      expect(text(el)).toContain('Elixir de XP');
      expect(text(el)).toContain(i18n.t('attemptResult.reward.items.noNews'));
      expect(text(el)).not.toContain(i18n.t('attemptResult.reward.items.pending'));
    });

    it('never keeps "still confirming" on a settled attempt: it says there is no news yet', () => {
      const el = show(passed(), itemsOf([], true));

      expect(text(el)).toContain(i18n.t('attemptResult.reward.items.noNews'));
      expect(text(el)).not.toContain(i18n.t('attemptResult.reward.items.pending'));
      expect(text(el)).not.toContain(i18n.t('attemptResult.reward.items.none'));
    });

    it('draws each item with the sprite of the inventory', () => {
      const el = show(
        passed(),
        itemsOf([consumed({ art: { kind: 'shield', tier: 3, variant: 'emerald' } })]),
      );

      expect(el.querySelector('.item generic-item-icon')).not.toBeNull();
    });
  });

  describe('headings', () => {
    const levels = (el: HTMLElement): string[] =>
      [...el.querySelectorAll('h2, h3, h4, h5, h6')].map(heading => heading.tagName);

    it('has a single h3, for the items, inside the result card', () => {
      const el = show(passed(), itemsOf([consumed()]));

      expect(levels(el)).toEqual(['H3']);
      expect(el.querySelector('h3')?.textContent?.trim()).toBe(
        i18n.t('attemptResult.reward.items.heading'),
      );
    });

    it('lists the resources as terms and values, and the items as a list', () => {
      const el = show(passed(), itemsOf([consumed()]));

      const resources = el.querySelector('dl.resources');
      expect(
        [...(resources?.querySelectorAll('dt') ?? [])].map(term => term.textContent?.trim()),
      ).toEqual([
        i18n.t('attemptResult.reward.livesLabel'),
        i18n.t('attemptResult.reward.coinsLabel'),
        i18n.t('attemptResult.reward.xpLabel'),
      ]);
      expect(resources?.querySelectorAll('dd').length).toBeGreaterThanOrEqual(3);
      const items = [...el.querySelectorAll('ul.items > li .item-name')];
      expect(items.map(name => name.textContent?.trim())).toEqual(['Elixir de XP']);
    });

    it('opens with a hidden h2 when it stands without the result card', () => {
      fixture.componentRef.setInput('standalone', true);
      const el = show(passed());

      const first = el.querySelector('h2');
      expect(levels(el)[0]).toBe('H2');
      expect(first?.classList).toContain('tpi-sr-only');
      expect(first?.textContent?.trim()).toBe(i18n.t('attemptResult.reward.title'));
    });
  });

  it('flags the grade change adjustment', () => {
    const el = show({
      kind: 'settled',
      coins: 30,
      lives: 0,
      xp: 0,
      adjusted: true,
      passed: true,
      verdict: 'passed',
      ...details(),
    });

    expect(text(el)).toContain(i18n.t('attemptResult.reward.adjusted'));
  });

  describe('where the XP comes from', () => {
    const withBreakdown = (
      experienceBreakdown: MotorExperienceBreakdown | null | undefined,
      overrides: Partial<AttemptSettlementStep> = {},
    ): AttemptSettlementStep =>
      ({ ...passed(), xp: 139, experienceBreakdown, ...overrides }) as AttemptSettlementStep;

    const lines = (host: HTMLElement): string[] =>
      Array.from(host.querySelectorAll('.xp-line')).map(item =>
        Array.from(item.children)
          .map(child => child.textContent?.trim())
          .filter(Boolean)
          .join(' '),
      );

    const boosted: MotorExperienceBreakdown = {
      totalAwarded: 139,
      rows: [{ rowId: 'base', xpAwarded: 85 }],
      modifiers: [
        { type: 'DAILY_GOAL', bonusXp: 50, streakLength: 3, bonusCoins: 100 },
        { type: 'DAILY_STREAK_BOOST', bonusXp: 4, streakLength: 10, boostPercent: 5 },
      ],
    };

    it('lists the base, the boost and the bonus in order with their sign', () => {
      const el = show(withBreakdown(boosted));

      expect(lines(el)).toEqual([
        i18n.t('attemptResult.reward.xpBase') + ' +85',
        'Racha diaria de 10 días (+5 %) +4',
        'Meta diaria (3): +50 XP, +100 monedas +50',
      ]);
      expect(el.querySelector('ul.xp-lines')?.getAttribute('aria-labelledby')).toBeTruthy();
    });

    it('shows the whole XP as one base part without a breakdown', () => {
      const base = i18n.t('attemptResult.reward.xpBase') + ' +139';
      expect(lines(show(withBreakdown(undefined)))).toEqual([base]);
      expect(lines(show(withBreakdown(null)))).toEqual([base]);
    });

    it('shows the base row alone and a bar with a single part', () => {
      const el = show(withBreakdown({ ...boosted, modifiers: [] }));

      expect(el.querySelectorAll('app-result-summary .xp-journey-segment').length).toBe(1);
      expect(el.querySelector('app-result-summary .xp-journey-label')?.textContent).toContain(
        '+85',
      );
    });

    it('colours the parts by what they are: base, market boost and streak boost', () => {
      const el = show(withBreakdown(boosted));
      const kinds = Array.from(el.querySelectorAll('.xp-bar-part')).map(part =>
        part.getAttribute('data-kind'),
      );

      expect(kinds).toEqual(['base', 'streak-boost', 'streak-bonus']);
    });

    it('fills the bar with one part per line, sharing the total', () => {
      const el = show(withBreakdown(boosted));
      const widths = Array.from(el.querySelectorAll<HTMLElement>('.xp-bar-part')).map(part =>
        Math.round(Number(part.style.getPropertyValue('--xp-width').replace('%', ''))),
      );

      expect(widths).toEqual([61, 3, 36]);
    });

    it('shows nothing extra for a failed attempt', () => {
      const el = show({
        kind: 'nothing',
        verdict: 'failed',
        ...details(),
      });

      expect(lines(el)).toEqual([]);
    });
  });

  describe('economic-breakdown block states', () => {
    it('shows confirmed 0 as 0 for coins and lives, and renders items.summary and account_now', () => {
      const el = show({
        kind: 'settled',
        coins: 0,
        lives: 0,
        xp: 10,
        adjusted: false,
        passed: true,
        verdict: 'passed',
        ...details({ livesNow: 2, maxLives: null }),
        coinsStatus: 'CONFIRMED',
        livesStatus: 'CONFIRMED',
        livesDelta: 0,
        itemsStatus: 'CONFIRMED',
        breakdownItems: [
          {
            itemInstanceId: 'it-1',
            itemName: 'Escudo',
            itemType: 'SHIELD',
            itemEffect: 'ABSORB_FAILURE',
            iconShape: 1,
            iconVariant: 'gold',
            netChargesSpent: 1,
            remainingUsesAfter: 1,
            maxCharges: 2,
          },
        ],
        accountNow: {
          observedAt: '2026-11-12T20:00:00Z',
          currentLives: 2,
          reservedLives: 0,
          maxLives: null,
          totalBalance: 120,
        },
      });

      expect(el.querySelector('.coins .amount-coins')?.textContent?.trim()).toBe('0');
      expect(el.querySelector('.lives .res-num')?.textContent?.trim()).toBe('0');
      expect(text(el)).toContain(i18n.t('attemptResult.reward.accountNowLabel'));
      expect(text(el)).toContain('Escudo');
      expect(text(el)).toContain(i18n.t('attemptResult.reward.items.netSpent', { count: 1 }));
      expect(el.querySelector('generic-progress')).toBeNull();
    });

    it('shows notVerifiable and never 0 when blocks are UNKNOWN', () => {
      const el = show({
        kind: 'settled',
        coins: null,
        lives: null,
        xp: 10,
        adjusted: false,
        passed: true,
        verdict: 'passed',
        ...details(),
        coinsStatus: 'UNKNOWN',
        livesStatus: 'UNKNOWN',
        itemsStatus: 'UNKNOWN',
      });

      const notVerifiable = i18n.t('attemptResult.reward.notVerifiable');
      expect(el.querySelector('.coins .hint')?.textContent?.trim()).toBe(
        i18n.t('attemptResult.reward.coins.unavailable'),
      );
      expect(el.querySelector('.lives .hint')?.textContent?.trim()).toBe(notVerifiable);
      expect(el.querySelector('.items-col .status')?.textContent?.trim()).toBe(notVerifiable);
      expect(el.querySelector('.coins .amount-coins')).toBeNull();
    });

    it('never says "not confirmed" for the UNKNOWN coins of a reversed attempt with confirmed lives', () => {
      const el = show({
        kind: 'settled',
        coins: null,
        lives: 0,
        xp: 10,
        adjusted: true,
        passed: true,
        verdict: 'passed',
        ...details(),
        coinsUnavailable: true,
        coinsStatus: 'UNKNOWN',
        livesStatus: 'CONFIRMED',
        livesDelta: 0,
        itemsStatus: 'CONFIRMED',
      });

      const coins = el.querySelector('.coins .hint')?.textContent?.trim();
      expect(coins).toBe(i18n.t('attemptResult.reward.coins.unavailable'));
      expect(coins).not.toBe(i18n.t('attemptResult.reward.notConfirmed'));
      expect(el.querySelector('.coins .amount-coins')).toBeNull();
    });

    it('shows unavailable, not "not confirmed", for unreadable coins without a block status', () => {
      const el = show({
        kind: 'settled',
        coins: null,
        lives: 0,
        xp: 10,
        adjusted: false,
        passed: true,
        verdict: 'passed',
        ...details(),
        coinsUnavailable: true,
      });

      const coins = el.querySelector('.coins .hint')?.textContent?.trim();
      expect(coins).toBe(i18n.t('attemptResult.reward.coins.unavailable'));
      expect(coins).not.toBe(i18n.t('attemptResult.reward.notConfirmed'));
    });

    it('keeps "not confirmed" for coins that are only missing', () => {
      const el = show({
        kind: 'settled',
        coins: null,
        lives: 0,
        xp: 10,
        adjusted: false,
        passed: true,
        verdict: 'passed',
        ...details(),
      });

      expect(el.querySelector('.coins .hint')?.textContent?.trim()).toBe(
        i18n.t('attemptResult.reward.notConfirmed'),
      );
    });

    it('shows confirming state when blocks are PENDING', () => {
      const el = show({
        kind: 'timeout',
        ...details(),
        coinsStatus: 'PENDING',
        livesStatus: 'PENDING',
        itemsStatus: 'PENDING',
      });

      const confirming = i18n.t('attemptResult.reward.confirming');
      expect(el.querySelector('.coins .hint')?.textContent?.trim()).toBe(confirming);
      expect(el.querySelector('.lives .hint')?.textContent?.trim()).toBe(confirming);
      expect(el.querySelector('.items-col .status')?.textContent?.trim()).toBe(
        i18n.t('attemptResult.reward.items.pending'),
      );
    });

    it('omits breakdownItems with 0 netChargesSpent and shows items.none when none were spent', () => {
      const el = show({
        kind: 'settled',
        coins: 10,
        lives: 0,
        xp: 10,
        adjusted: false,
        passed: true,
        verdict: 'passed',
        ...details({ livesNow: 2, maxLives: 3 }),
        coinsStatus: 'CONFIRMED',
        livesStatus: 'CONFIRMED',
        livesDelta: 0,
        itemsStatus: 'CONFIRMED',
        breakdownItems: [
          {
            itemInstanceId: 'it-unused',
            itemName: 'Amuleto sin uso',
            itemType: 'BOOST_XP',
            itemEffect: 'BOOST_XP',
            iconShape: 2,
            iconVariant: 'blue',
            netChargesSpent: 0,
            remainingUsesAfter: 2,
            maxCharges: 2,
          },
        ],
      });

      expect(text(el)).not.toContain('Amuleto sin uso');
      expect(el.querySelectorAll('li.item').length).toBe(0);
      expect(el.querySelector('.items-col .items-none')?.textContent?.trim()).toBe(
        i18n.t('attemptResult.reward.items.none'),
      );
    });
  });
});
