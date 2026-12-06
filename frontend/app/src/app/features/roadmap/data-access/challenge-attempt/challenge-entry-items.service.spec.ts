import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { NEVER, firstValueFrom, of, throwError } from 'rxjs';

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { HttpGenericService } from '../../../../core/http';
import { AccountingApiService } from '../../../accounting/data-access/accounting-http/accounting-api.service';
import type { BackendInventoryItem } from '../../../accounting/data-access/accounting-http/backend-accounting.dto';
import {
  ChallengeEntryItemsService,
  ENTRY_ITEMS_TIMEOUT_MS,
  ITEM_POLICY_TIMEOUT_MS,
} from './challenge-entry-items.service';

/**
 * The scope of an item that only goes in `row`: a unit without a scope is a general item, as
 * Accounting reads it, which a theoretical challenge would list as equipped in another row.
 */
const SCOPE_OF_ROW = {
  PRACTICAL: 'PRACTICAL_ONLY',
  THEORETICAL: 'THEORETICAL_ONLY',
  ALL_CHALLENGES: 'ALL',
} as const;

function unit(
  id: string,
  row: BackendInventoryItem['equippedRow'],
  status: BackendInventoryItem['status'] = 'EQUIPPED',
): BackendInventoryItem {
  return {
    itemInstanceId: id,
    itemName: `Item ${id}`,
    itemType: 'SHIELD',
    usableInExams: true,
    itemEffect: `EFFECT_${id}`,
    equippedRow: row,
    applicableChallengeScope: row ? SCOPE_OF_ROW[row] : 'ALL',
    status,
    createdDatetime: '2026-10-19T10:00:00Z',
    remainingUses: 1,
  };
}

/** A unit with its own effect and purchase date, to follow Accounting's selection order. */
function bought(
  id: string,
  effect: string | null,
  createdDatetime: string,
  row: BackendInventoryItem['equippedRow'] = 'THEORETICAL',
): BackendInventoryItem {
  return { ...unit(id, row), itemEffect: effect ?? undefined, createdDatetime };
}

describe('ChallengeEntryItemsService', () => {
  let getMyItems: ReturnType<typeof vi.fn>;
  let service: ChallengeEntryItemsService;

  beforeEach(() => {
    getMyItems = vi.fn();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        HttpGenericService,
        { provide: AccountingApiService, useValue: { getMyItems } },
      ],
    });
    service = TestBed.inject(ChallengeEntryItemsService);
  });

  afterEach(() => vi.useRealTimers());

  const INTRO_URL = '/api/engine-challenge/courses/c-1/challenges/chal-1/intro';
  const POLICY_PATH = '/engine-challenge/courses/c-1/challenges/chal-1/item-policy';

  const http = (): HttpTestingController => TestBed.inject(HttpTestingController);

  /** A Motor without the item-policy endpoint: the entry falls back to what the front knows. */
  function noPolicy(): void {
    http()
      .expectOne(req => req.url.includes(POLICY_PATH))
      .flush(null, { status: 404, statusText: 'Not Found' });
  }

  /** Answers the item policy the entry check reads next to the inventory. */
  function answerPolicy(policy: object): void {
    http()
      .expectOne(req => req.url.includes(POLICY_PATH))
      .flush(policy);
  }

  /** Answers the intro read the fallback makes when the policy cannot be read. */
  function answerIntro(itemsAllowed: boolean | null): void {
    noPolicy();
    http()
      .expectOne(req => req.url.endsWith(INTRO_URL) || req.url.endsWith(INTRO_URL.slice(4)))
      .flush({ itemsAllowed });
  }

  const policy = (overrides: object = {}): object => ({
    itemsAllowed: true,
    allowedItemEffects: [],
    maxItemsPerAttempt: null,
    exam: false,
    ...overrides,
  });

  const entryOf = (id: string, effect = `EFFECT_${id}`): object => ({
    itemInstanceId: id,
    itemName: `Item ${id}`,
    itemEffect: effect,
    art: { kind: 'shield', tier: 1 },
  });

  const ids = (entries: readonly { itemInstanceId: string }[] | undefined): string[] =>
    (entries ?? []).map(entry => entry.itemInstanceId);

  describe('items equipped in another row (issue #2436)', () => {
    /** A general shield in Prácticos and a practical-only one, the case of the report. */
    const inPractical = (): BackendInventoryItem[] => [
      { ...unit('g', 'PRACTICAL'), applicableChallengeScope: 'ALL' },
      { ...unit('p', 'PRACTICAL'), applicableChallengeScope: 'PRACTICAL_ONLY' },
    ];

    it('names the general item a theoretical challenge leaves out only by its row', async () => {
      getMyItems.mockReturnValue(of({ items: inPractical() }));

      const entry = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'theoretical-challenge'));
      answerPolicy(policy());

      const answer = await entry;
      expect(ids(answer?.items)).toEqual([]);
      // The practical-only one has no other row: moving it would not get it in.
      expect(answer?.otherRow).toEqual([entryOf('g')]);
    });

    it('does not name it when the challenge takes no items, so moving it would not help', async () => {
      getMyItems.mockReturnValue(of({ items: inPractical() }));

      const entry = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'theoretical-challenge'));
      answerPolicy(policy({ itemsAllowed: false }));

      expect((await entry)?.otherRow).toEqual([]);
    });

    it('does not name it when the challenge does not allow its effect', async () => {
      getMyItems.mockReturnValue(of({ items: inPractical() }));

      const entry = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'theoretical-challenge'));
      answerPolicy(policy({ allowedItemEffects: ['BOOST_XP'] }));

      expect((await entry)?.otherRow).toEqual([]);
    });

    it('does not name it when the cap is already full with the units of the right row', async () => {
      getMyItems.mockReturnValue(of({ items: [...inPractical(), unit('t', 'THEORETICAL')] }));

      const entry = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'theoretical-challenge'));
      answerPolicy(policy({ maxItemsPerAttempt: 1 }));

      const answer = await entry;
      expect(ids(answer?.items)).toEqual(['t']);
      // Moved to Teóricos it would still be left out: the challenge takes one item.
      expect(answer?.otherRow).toEqual([]);
    });

    it('reads the intro without the policy, since the item would go in once moved', async () => {
      getMyItems.mockReturnValue(of({ items: inPractical() }));

      const entry = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'theoretical-challenge'));
      answerIntro(false);

      expect((await entry)?.otherRow).toEqual([]);
    });

    it('takes the item in from its own row: a practical challenge reserves it', async () => {
      getMyItems.mockReturnValue(of({ items: inPractical() }));

      const entry = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'practical-challenge'));
      answerPolicy(policy());

      const answer = await entry;
      expect(ids(answer?.items)).toEqual(['g', 'p']);
      expect(answer?.otherRow).toEqual([]);
    });
  });

  describe('without the item policy (approximated)', () => {
    it('names the units the challenge type would reserve, by the backpack row they are in', async () => {
      getMyItems.mockReturnValue(
        of({
          items: [unit('p', 'PRACTICAL'), unit('t', 'THEORETICAL'), unit('a', null, 'AVAILABLE')],
        }),
      );

      const entry = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'theoretical-challenge'));
      answerIntro(true);

      expect(getMyItems).toHaveBeenCalledWith('c-1');
      expect(await entry).toEqual({
        items: [entryOf('t')],
        blocked: [],
        otherRow: [],
        acceptsItems: true,
        exact: false,
      });
    });

    it('draws each unit with the icon the professor chose in Mercado', async () => {
      getMyItems.mockReturnValue(
        of({ items: [{ ...unit('t', 'THEORETICAL'), iconShape: 3, iconVariant: 'amber' }] }),
      );

      const entry = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'theoretical-challenge'));
      answerIntro(true);

      expect((await entry)?.items[0]?.art).toEqual({ kind: 'shield', tier: 3, variant: 'amber' });
    });

    it('marks every equipped unit as blocked when the challenge takes no items', async () => {
      getMyItems.mockReturnValue(
        of({
          items: [
            unit('t', 'THEORETICAL'),
            { ...unit('x', 'ALL_CHALLENGES'), usableInExams: false },
          ],
        }),
      );

      const entry = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'theoretical-challenge'));
      answerIntro(false);

      expect(await entry).toEqual({
        items: [],
        blocked: [entryOf('t'), entryOf('x')],
        otherRow: [],
        acceptsItems: false,
        exact: false,
      });
    });

    it('blocks the units whose effect the node does not allow, with the Motor names of the effects', async () => {
      getMyItems.mockReturnValue(
        of({
          items: [
            { ...unit('s', 'THEORETICAL'), itemEffect: 'ABSORB_FAILURE' },
            { ...unit('x', 'THEORETICAL'), itemEffect: 'BOOST_XP' },
            { ...unit('c', 'ALL_CHALLENGES'), usableInExams: false, itemEffect: 'BOOST_COINS' },
          ],
        }),
      );

      // The node names the shield effect as the Motor does; the inventory calls it ABSORB_FAILURE.
      const entry = firstValueFrom(
        service.forChallenge('c-1', 'chal-1', 'theoretical-challenge', { nodeEffects: ['SHIELD'] }),
      );
      answerIntro(true);

      expect(await entry).toEqual({
        items: [entryOf('s', 'ABSORB_FAILURE')],
        blocked: [entryOf('x', 'BOOST_XP'), entryOf('c', 'BOOST_COINS')],
        otherRow: [],
        acceptsItems: true,
        exact: false,
      });
    });

    it('lists both units of one effect named by two aliases, as Accounting reserves both', async () => {
      getMyItems.mockReturnValue(
        of({
          items: [
            { ...unit('a', 'THEORETICAL'), itemEffect: 'XP_MULTIPLIER' },
            { ...unit('b', 'THEORETICAL'), itemEffect: 'BOOST_XP' },
          ],
        }),
      );

      const entry = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'theoretical-challenge'));
      answerIntro(true);

      // Accounting's ChallengeItemSelector keeps one unit per exact effect code.
      expect((await entry)?.items).toHaveLength(2);
    });

    it('does not read the intro again when the screen already knows whether it takes items', async () => {
      getMyItems.mockReturnValue(of({ items: [unit('t', 'THEORETICAL')] }));

      const entry = firstValueFrom(
        service.forChallenge('c-1', 'chal-1', 'theoretical-challenge', { itemsAllowed: false }),
      );
      noPolicy();

      expect(await entry).toEqual({
        items: [],
        blocked: [entryOf('t')],
        otherRow: [],
        acceptsItems: false,
        exact: false,
      });
      http().expectNone(req => req.url.endsWith(INTRO_URL.slice(4)));
    });

    it('does not block a unit only because its row leaves it out, nor read the intro for it', async () => {
      getMyItems.mockReturnValue(of({ items: [unit('p', 'PRACTICAL')] }));

      const entry = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'theoretical-challenge'));
      noPolicy();

      // No equipped unit would go in, so whether the challenge takes items does not matter.
      expect(await entry).toEqual({
        items: [],
        blocked: [],
        otherRow: [],
        acceptsItems: true,
        exact: false,
      });
      http().expectNone(req => req.url.includes('/intro'));
    });

    it('tells that the challenge takes no item when its node allows none, without the intro', async () => {
      getMyItems.mockReturnValue(of({ items: [unit('t', 'THEORETICAL')] }));

      const entry = firstValueFrom(
        service.forChallenge('c-1', 'chal-1', 'theoretical-challenge', { nodeEffects: [] }),
      );
      noPolicy();

      expect((await entry)?.acceptsItems).toBe(false);
      // No unit would go in whatever the intro says, so it is not read.
      http().expectNone(req => req.url.includes('/intro'));
    });

    it('keeps the items when the intro cannot be read, without blocking any', async () => {
      getMyItems.mockReturnValue(of({ items: [unit('t', 'THEORETICAL')] }));

      const entry = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'theoretical-challenge'));
      noPolicy();
      http()
        .expectOne(req => req.url.includes('/intro'))
        .flush('down', { status: 503, statusText: 'Unavailable' });

      expect(await entry).toEqual({
        items: [entryOf('t')],
        blocked: [],
        otherRow: [],
        acceptsItems: true,
        exact: false,
      });
    });

    it('keeps the items when both the policy and the intro are slow, so the inventory is not lost', async () => {
      vi.useFakeTimers();
      getMyItems.mockReturnValue(of({ items: [unit('t', 'THEORETICAL')] }));

      const entry = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'theoretical-challenge'));
      vi.advanceTimersByTime(ENTRY_ITEMS_TIMEOUT_MS - 1);

      await expect(entry).resolves.toEqual({
        items: [entryOf('t')],
        blocked: [],
        otherRow: [],
        acceptsItems: true,
        exact: false,
      });
    });

    it('falls back when the policy answers a server error', async () => {
      getMyItems.mockReturnValue(of({ items: [unit('t', 'THEORETICAL')] }));

      const entry = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'theoretical-challenge'));
      http()
        .expectOne(req => req.url.includes(POLICY_PATH))
        .flush('down', { status: 503, statusText: 'Unavailable' });
      http()
        .expectOne(req => req.url.includes('/intro'))
        .flush({ itemsAllowed: true });

      expect((await entry)?.exact).toBe(false);
    });

    it('falls back when the policy answer has no items_allowed', async () => {
      getMyItems.mockReturnValue(of({ items: [unit('t', 'THEORETICAL')] }));

      const entry = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'theoretical-challenge'));
      answerPolicy({});
      http()
        .expectOne(req => req.url.includes('/intro'))
        .flush({ itemsAllowed: true });

      expect(await entry).toEqual({
        items: [entryOf('t')],
        blocked: [],
        otherRow: [],
        acceptsItems: true,
        exact: false,
      });
    });

    it('falls back when the policy is slower than its own wait', async () => {
      vi.useFakeTimers();
      getMyItems.mockReturnValue(of({ items: [unit('t', 'THEORETICAL')] }));

      const entry = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'theoretical-challenge'));
      vi.advanceTimersByTime(ITEM_POLICY_TIMEOUT_MS);
      http()
        .expectOne(req => req.url.includes('/intro'))
        .flush({ itemsAllowed: false });

      await expect(entry).resolves.toEqual({
        items: [],
        blocked: [entryOf('t')],
        otherRow: [],
        acceptsItems: false,
        exact: false,
      });
    });
  });

  describe('with the item policy (exact)', () => {
    it('reads the policy of the node the attempt opens from', async () => {
      getMyItems.mockReturnValue(of({ items: [] }));

      const entry = firstValueFrom(
        service.forChallenge('c-1', 'chal-1', 'theoretical-challenge', { nodeId: 'node 7' }),
      );
      const request = http().expectOne(req => req.url.includes(POLICY_PATH));
      request.flush(policy());

      expect(request.request.url).toContain('?node_id=node%207');
      expect((await entry)?.exact).toBe(true);
    });

    it('reads the policy without a node when the attempt opens without one', async () => {
      getMyItems.mockReturnValue(of({ items: [] }));

      const entry = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'theoretical-challenge'));
      const request = http().expectOne(req => req.url.includes(POLICY_PATH));
      request.flush(policy());

      expect(request.request.url).not.toContain('node_id');
      await entry;
    });

    it('lists every applying unit when the policy allows every effect and has no cap', async () => {
      getMyItems.mockReturnValue(
        of({
          items: [
            unit('t', 'THEORETICAL'),
            { ...unit('x', 'ALL_CHALLENGES'), usableInExams: false },
            unit('p', 'PRACTICAL'),
          ],
        }),
      );

      const entry = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'theoretical-challenge'));
      answerPolicy(policy());

      expect(await entry).toEqual({
        items: [entryOf('t'), entryOf('x')],
        blocked: [],
        otherRow: [],
        acceptsItems: true,
        exact: true,
      });
    });

    it('never reads the intro when the policy answers', async () => {
      getMyItems.mockReturnValue(of({ items: [unit('t', 'THEORETICAL')] }));

      const entry = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'theoretical-challenge'));
      answerPolicy(policy());
      await entry;

      http().expectNone(req => req.url.includes('/intro'));
    });

    it('blocks every equipped unit when the policy takes no items', async () => {
      getMyItems.mockReturnValue(
        of({
          items: [
            unit('t', 'THEORETICAL'),
            { ...unit('x', 'ALL_CHALLENGES'), usableInExams: false },
          ],
        }),
      );

      const entry = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'theoretical-challenge'));
      answerPolicy(policy({ itemsAllowed: false }));

      expect(await entry).toEqual({
        items: [],
        blocked: [entryOf('t'), entryOf('x')],
        otherRow: [],
        acceptsItems: false,
        exact: true,
      });
    });

    it('keeps only the effects the policy allows, with Accounting codes', async () => {
      getMyItems.mockReturnValue(
        of({
          items: [
            { ...unit('s', 'THEORETICAL'), itemEffect: 'ABSORB_FAILURE' },
            { ...unit('c', 'THEORETICAL'), itemEffect: 'COIN_MULTIPLIER' },
            { ...unit('x', 'THEORETICAL'), itemEffect: 'XP_MULTIPLIER' },
          ],
        }),
      );

      const entry = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'theoretical-challenge'));
      answerPolicy(policy({ allowedItemEffects: ['COIN_MULTIPLIER'] }));

      const result = await entry;
      expect(ids(result?.items)).toEqual(['c']);
      expect(ids(result?.blocked)).toEqual(['s', 'x']);
    });

    it('reads a policy effect by any of its aliases', async () => {
      getMyItems.mockReturnValue(
        of({ items: [{ ...unit('s', 'THEORETICAL'), itemEffect: 'SHIELD' }] }),
      );

      const entry = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'theoretical-challenge'));
      answerPolicy(policy({ allowedItemEffects: ['ABSORB_FAILURE'] }));

      expect(ids((await entry)?.items)).toEqual(['s']);
    });

    it('takes a unit without effect only when the policy does not list effects', async () => {
      getMyItems.mockReturnValue(of({ items: [bought('n', null, '2026-10-01T00:00:00Z')] }));

      const open = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'theoretical-challenge'));
      answerPolicy(policy());
      expect(ids((await open)?.items)).toEqual(['n']);

      const listed = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'theoretical-challenge'));
      answerPolicy(policy({ allowedItemEffects: ['COIN_MULTIPLIER'] }));
      expect(ids((await listed)?.blocked)).toEqual(['n']);
    });

    it('cuts the list at the cap, keeping the oldest units as Accounting does', async () => {
      getMyItems.mockReturnValue(
        of({
          items: [
            bought('new', 'COIN_MULTIPLIER', '2026-10-03T00:00:00Z'),
            bought('old', 'ABSORB_FAILURE', '2026-10-01T00:00:00Z'),
            bought('mid', 'XP_MULTIPLIER', '2026-10-02T00:00:00Z'),
          ],
        }),
      );

      const entry = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'theoretical-challenge'));
      answerPolicy(policy({ maxItemsPerAttempt: 2 }));

      const result = await entry;
      expect(ids(result?.items)).toEqual(['old', 'mid']);
      expect(ids(result?.blocked)).toEqual(['new']);
      expect(result?.acceptsItems).toBe(true);
    });

    it('takes a single unit with a cap of one', async () => {
      getMyItems.mockReturnValue(
        of({
          items: [
            bought('b', 'COIN_MULTIPLIER', '2026-10-02T00:00:00Z'),
            bought('a', 'ABSORB_FAILURE', '2026-10-01T00:00:00Z'),
          ],
        }),
      );

      const entry = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'theoretical-challenge'));
      answerPolicy(policy({ maxItemsPerAttempt: 1 }));

      expect(ids((await entry)?.items)).toEqual(['a']);
    });

    it('lists everything when the cap is larger than the equipped units', async () => {
      getMyItems.mockReturnValue(
        of({
          items: [
            bought('a', 'ABSORB_FAILURE', '2026-10-01T00:00:00Z'),
            bought('b', 'COIN_MULTIPLIER', '2026-10-02T00:00:00Z'),
          ],
        }),
      );

      const entry = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'theoretical-challenge'));
      answerPolicy(policy({ maxItemsPerAttempt: 5 }));

      const result = await entry;
      expect(ids(result?.items)).toEqual(['a', 'b']);
      expect(result?.blocked).toEqual([]);
    });

    it('counts effects for the cap: a spare unit of the same effect is neither listed nor blocked', async () => {
      getMyItems.mockReturnValue(
        of({
          items: [
            bought('first', 'ABSORB_FAILURE', '2026-10-01T00:00:00Z'),
            bought('spare', 'ABSORB_FAILURE', '2026-10-02T00:00:00Z'),
            bought('coin', 'COIN_MULTIPLIER', '2026-10-03T00:00:00Z'),
          ],
        }),
      );

      const entry = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'theoretical-challenge'));
      answerPolicy(policy({ maxItemsPerAttempt: 2 }));

      const result = await entry;
      expect(ids(result?.items)).toEqual(['first', 'coin']);
      expect(result?.blocked).toEqual([]);
    });

    it('applies the cap after the effect filter', async () => {
      getMyItems.mockReturnValue(
        of({
          items: [
            bought('shield', 'ABSORB_FAILURE', '2026-10-01T00:00:00Z'),
            bought('coin', 'COIN_MULTIPLIER', '2026-10-02T00:00:00Z'),
            bought('xp', 'XP_MULTIPLIER', '2026-10-03T00:00:00Z'),
          ],
        }),
      );

      const entry = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'theoretical-challenge'));
      answerPolicy(
        policy({ allowedItemEffects: ['COIN_MULTIPLIER', 'XP_MULTIPLIER'], maxItemsPerAttempt: 1 }),
      );

      const result = await entry;
      expect(ids(result?.items)).toEqual(['coin']);
      expect(ids(result?.blocked)).toEqual(['shield', 'xp']);
    });

    it('tells the challenge takes no item with a cap of zero', async () => {
      getMyItems.mockReturnValue(
        of({ items: [bought('a', 'ABSORB_FAILURE', '2026-10-01T00:00:00Z')] }),
      );

      const entry = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'theoretical-challenge'));
      answerPolicy(policy({ maxItemsPerAttempt: 0 }));

      const result = await entry;
      expect(result?.items).toEqual([]);
      expect(ids(result?.blocked)).toEqual(['a']);
      expect(result?.acceptsItems).toBe(false);
    });

    it('leaves a unit without an E out when the Motor says the attempt is an exam', async () => {
      getMyItems.mockReturnValue(
        of({
          items: [
            unit('t', 'THEORETICAL'),
            { ...unit('x', 'ALL_CHALLENGES'), usableInExams: false },
          ],
        }),
      );

      // The caller did not know it was an exam; the Motor's answer wins.
      const entry = firstValueFrom(
        service.forChallenge('c-1', 'chal-1', 'theoretical-challenge', { exam: false }),
      );
      answerPolicy(policy({ exam: true }));

      expect(ids((await entry)?.items)).toEqual(['t']);
    });

    it('keeps a unit without an E when the Motor says it is not an exam', async () => {
      getMyItems.mockReturnValue(
        of({ items: [{ ...unit('x', 'ALL_CHALLENGES'), usableInExams: false }] }),
      );

      const entry = firstValueFrom(
        service.forChallenge('c-1', 'chal-1', 'theoretical-challenge', { exam: true }),
      );
      answerPolicy(policy({ exam: false }));

      expect(ids((await entry)?.items)).toEqual(['x']);
    });

    it('ignores the node effects the caller passed: the policy already applies them', async () => {
      getMyItems.mockReturnValue(
        of({ items: [{ ...unit('c', 'THEORETICAL'), itemEffect: 'COIN_MULTIPLIER' }] }),
      );

      const entry = firstValueFrom(
        service.forChallenge('c-1', 'chal-1', 'theoretical-challenge', { nodeEffects: ['SHIELD'] }),
      );
      answerPolicy(policy());

      expect(ids((await entry)?.items)).toEqual(['c']);
    });

    it('uses the practical row for a practical challenge', async () => {
      getMyItems.mockReturnValue(of({ items: [unit('p', 'PRACTICAL'), unit('t', 'THEORETICAL')] }));

      const entry = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'practical-challenge'));
      answerPolicy(policy());

      expect(ids((await entry)?.items)).toEqual(['p']);
    });

    it('says it could not read the items when Accounting fails, even with a policy', async () => {
      getMyItems.mockReturnValue(throwError(() => new Error('down')));

      const entry = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'theoretical-challenge'));

      await expect(entry).resolves.toBeNull();
    });
  });

  it('says it could not read the items when Accounting fails, without holding the attempt', async () => {
    getMyItems.mockReturnValue(throwError(() => new Error('down')));

    await expect(
      firstValueFrom(service.forChallenge('c-1', 'chal-1', 'practical-challenge')),
    ).resolves.toBeNull();
  });

  it('says it could not read the items when Accounting is too slow', async () => {
    vi.useFakeTimers();
    getMyItems.mockReturnValue(NEVER);

    const items = firstValueFrom(service.forChallenge('c-1', 'chal-1', 'practical-challenge'));
    vi.advanceTimersByTime(ENTRY_ITEMS_TIMEOUT_MS);

    await expect(items).resolves.toBeNull();
  });

  describe('an attempt already open', () => {
    // The app's case converter turns the Motor's snake_case into these keys.
    const page = (challengeId: string, courseId = 'c-1'): object => ({
      content: [{ challengeId, courseId }],
    });

    function answer(
      controller: HttpTestingController,
      started: object,
      provisioning: object,
    ): void {
      controller
        .expectOne(
          req =>
            req.url.includes('attempts/me') &&
            req.url.includes('status=STARTED') &&
            req.url.includes('size=48'),
        )
        .flush(started);
      controller
        .expectOne(
          req =>
            req.url.includes('attempts/me') &&
            req.url.includes('status=PROVISIONING') &&
            req.url.includes('size=48'),
        )
        .flush(provisioning);
    }

    it('is found among the own open attempts of the same course', async () => {
      const open = firstValueFrom(service.hasOpenAttempt('c-1', 'chal-1'));

      answer(http(), { content: [] }, page('chal-1'));

      await expect(open).resolves.toBe(true);
    });

    it('is not one of another challenge or course', async () => {
      const open = firstValueFrom(service.hasOpenAttempt('c-1', 'chal-1'));

      answer(http(), page('chal-2'), page('chal-1', 'c-2'));

      await expect(open).resolves.toBe(false);
    });

    it('is taken as none when the Motor fails, so the student is asked as usual', async () => {
      const controller = http();
      const open = firstValueFrom(service.hasOpenAttempt('c-1', 'chal-1'));

      controller
        .expectOne(req => req.url.includes('status=STARTED'))
        .flush(null, { status: 500, statusText: 'Server Error' });
      controller.expectOne(req => req.url.includes('status=PROVISIONING')).flush({ content: [] });

      await expect(open).resolves.toBe(false);
    });
  });
});
