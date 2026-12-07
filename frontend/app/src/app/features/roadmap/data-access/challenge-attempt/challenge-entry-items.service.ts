import { HttpContext } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, catchError, defer, forkJoin, map, of, switchMap, timeout } from 'rxjs';

import { SKIP_ERROR_TOAST } from '../../../../core/http/http-context-tokens';
import { HttpGenericService } from '../../../../core/http/http-generic.service';
import { AccountingApiService } from '../../../accounting/data-access/accounting-http/accounting-api.service';
import type { BackendInventoryItem } from '../../../accounting/data-access/accounting-http/backend-accounting.dto';
import type { BagRow } from '../../../accounting/data-access/equip-layout';
import { type ItemArt, itemArt } from '../../../accounting/data-access/item-art';
import {
  type ChallengeItemRules,
  type ItemSelection,
  itemSelection,
} from '../../../accounting/data-access/item-use';
import type { AttemptStatus } from '../../../challenges/data-access/my-attempts.models';
import {
  type ChallengeItemPolicy,
  ChallengeIntroService,
} from '../../../courses/data-access/challenge-intro.service';
import type { AttemptNodeType } from './challenge-attempt.models';

/** Longest wait for the inventory before an attempt; past it the attempt opens as before. */
export const ENTRY_ITEMS_TIMEOUT_MS = 4500;

/**
 * Longest wait for the Motor's item policy. Policy and intro are read one after the other (the
 * intro only when the policy fails), so both waits fit in the entry wait and never drop the
 * inventory.
 *
 * <p>Measured against aulaquest with a real {@code node_id}, which is the only shape the entry
 * question ever sends: the policy endpoint resolves the node's eligibility, so a warm answer takes
 * ~500 ms and a cold one 800-1600 ms. The previous 1000 ms cut roughly one cold answer in two,
 * and a cut policy silently falls back to the node's rules alone: the modal then lists equipped
 * items the Motor goes on to leave out (el equipo del módulo #534). 2500 ms keeps the coldest observed answer with
 * room to spare while the warm path is still answered in ~500 ms, and {@code ITEM_POLICY} +
 * {@code INTRO} still fit inside {@link ENTRY_ITEMS_TIMEOUT_MS} (4500).
 */
export const ITEM_POLICY_TIMEOUT_MS = 2500;

/** Longest wait for the challenge intro, read only when the item policy could not be. */
const INTRO_TIMEOUT_MS = 1500;

/** Statuses of an attempt the Motor resumes instead of opening a new one. */
const OPEN_STATUSES: readonly AttemptStatus[] = ['STARTED', 'PROVISIONING'];

/**
 * Own attempts read to find an open one; a student has very few open at a time. It is the largest page Motor
 * accepts for the own attempts (`MAX_OWN_ATTEMPTS_PAGE_SIZE`): a larger size answers 400.
 */
const OPEN_ATTEMPTS_PAGE_SIZE = 48;

/** Row of the backpack a challenge of this node takes items from, besides the exercises row. */
export type EntryRow = Extract<BagRow, 'PRACTICAL' | 'THEORETICAL'>;

/**
 * The backpack row a challenge of this node uses, as the reservation tells them apart: a
 * theoretical challenge takes the Teóricos row and every other challenge the Prácticos one.
 * @param nodeType type of the challenge node
 */
export function entryRowOf(nodeType: AttemptNodeType): EntryRow {
  return nodeType === 'theoretical-challenge' ? 'THEORETICAL' : 'PRACTICAL';
}

/** One equipped unit the challenge would reserve, as the entry confirmation names it. */
export interface EntryItem {
  itemInstanceId: string;
  itemName: string;
  itemEffect: string | null;
  /** Sprite of the item, as the inventory draws it. */
  art: ItemArt;
}

/**
 * What the entry question names: the units the challenge would reserve, and the equipped ones its
 * rules leave out, which stay equipped and are not spent.
 */
export interface EntryItems {
  items: EntryItem[];
  blocked: EntryItem[];
  /**
   * Equipped units the challenge leaves out only because they sit in another row: moved to the
   * row it uses, they would go in (issue #2436).
   */
  otherRow: EntryItem[];
  /**
   * Whether the challenge takes some item at all, as far as the front can tell: false when it
   * takes none (its intro) or its node allows no effect, so equipping is not the way in.
   */
  acceptsItems: boolean;
  /**
   * True when the lists follow the Motor's item policy, the same rules the reservation applies;
   * false when the front only knew part of them, so the challenge may still take fewer items.
   */
  exact: boolean;
}

/** What the caller already knows about the challenge's item rules. */
export interface EntryItemsOptions {
  /** Roadmap node the attempt opens from, so the item policy applies its decisions. */
  nodeId?: string;
  /** Whether the node is an exam, where the exercises-only row does not go in. */
  exam?: boolean;
  /** Effects the node allows; absent when it does not restrict them. */
  nodeEffects?: readonly string[];
  /** Whether the challenge takes items, when the caller already read its intro. */
  itemsAllowed?: boolean;
}

/** The fields of `GET /engine-challenge/attempts/me` read to find an open attempt. */
interface OwnAttemptsPage {
  content?: { challengeId: string; courseId: string }[];
}

/**
 * Reads, before an attempt is created, which equipped items the challenge would reserve, so the
 * student confirms entering with them instead of spending them unnoticed. The Motor reserves them
 * when it creates the attempt, with Accounting's own rules (`itemSelection`).
 */
@Injectable({ providedIn: 'root' })
export class ChallengeEntryItemsService {
  private readonly accounting = inject(AccountingApiService);
  private readonly http = inject(HttpGenericService);
  private readonly intro = inject(ChallengeIntroService);

  /**
   * Equipped units a challenge of this node would reserve, and the ones its rules leave out; null
   * when the inventory could not be read: an error or a slow answer never holds the attempt back,
   * but the student is not told they enter without items when the Motor may still reserve some.
   * The rules come from the node (its allowed effects) and from the challenge intro (whether it
   * takes items at all); an intro that cannot be read only leaves its part unknown.
   * @param courseId course-cohort the attempt belongs to
   * @param challengeId challenge of the node
   * @param nodeType type of the challenge node
   * @param options what the caller already knows: exam, the node's effects, the intro's answer
   */
  forChallenge(
    courseId: string,
    challengeId: string,
    nodeType: AttemptNodeType,
    options: EntryItemsOptions = {},
  ): Observable<EntryItems | null> {
    const content = entryRowOf(nodeType);
    return forkJoin({
      inventory: this.accounting.getMyItems(courseId),
      policy: this.itemPolicy(courseId, challengeId, options.nodeId),
    }).pipe(
      switchMap(({ inventory, policy }) => {
        const units = inventory.items ?? [];
        return policy
          ? of(exactEntry(units, content, policy))
          : this.approximateEntry(courseId, challengeId, units, content, options);
      }),
      timeout({ first: ENTRY_ITEMS_TIMEOUT_MS }),
      catchError(() => of(null)),
    );
  }

  /**
   * The entry as the front could tell it before the item policy existed: the intro's answer and
   * the node's effects, without the version's effects and cap.
   */
  private approximateEntry(
    courseId: string,
    challengeId: string,
    units: BackendInventoryItem[],
    content: EntryRow,
    options: EntryItemsOptions,
  ): Observable<EntryItems> {
    const exam = options.exam === true;
    const known: ChallengeItemRules = { allowedEffects: options.nodeEffects ?? null };
    // The units are read once with what is known. The intro only says whether the challenge
    // takes items at all, so it matters only when some unit would go in, from its row or once
    // moved; a screen that already shows it passes its answer, so it is never read twice.
    const selection = itemSelection(units, content, exam, known);
    const itemsAllowed$ =
      options.itemsAllowed !== undefined
        ? of(options.itemsAllowed)
        : selection.items.length > 0 || selection.otherRow.length > 0
          ? this.itemsAllowed(courseId, challengeId)
          : of(null);
    return itemsAllowed$.pipe(
      map(itemsAllowed => {
        const rules = { ...known, itemsAllowed };
        // Only a challenge that takes no items changes the lists: every unit is left out.
        const final =
          itemsAllowed === false ? itemSelection(units, content, exam, rules) : selection;
        return entryOf(final, rules, false);
      }),
    );
  }

  /**
   * The Motor's item policy for the next attempt; null when it cannot be read (a Motor without
   * the endpoint, an error or a slow answer), so the entry falls back to what the front knows.
   */
  private itemPolicy(
    courseId: string,
    challengeId: string,
    nodeId: string | undefined,
  ): Observable<ChallengeItemPolicy | null> {
    return defer(() => this.intro.itemPolicy(courseId, challengeId, nodeId)).pipe(
      timeout({ first: ITEM_POLICY_TIMEOUT_MS }),
      map(policy => (typeof policy?.itemsAllowed === 'boolean' ? policy : null)),
      catchError(() => of(null)),
    );
  }

  /**
   * Whether the challenge takes items at all, from its intro; null when it cannot be told, so a
   * failed read never blocks an item the challenge may take.
   */
  private itemsAllowed(courseId: string, challengeId: string): Observable<boolean | null> {
    // A courtesy read: a failure leaves the rule unknown (the intro read raises no toast).
    return this.intro.read(courseId, challengeId).pipe(
      timeout({ first: INTRO_TIMEOUT_MS }),
      map(intro => (typeof intro?.itemsAllowed === 'boolean' ? intro.itemsAllowed : null)),
      catchError(() => of(null)),
    );
  }

  /**
   * Whether the student already has an open attempt of the challenge, which the Motor resumes
   * with the items it reserved the first time: there is nothing to confirm then. When it cannot
   * be told, the answer is no and the student is asked as usual.
   * @param courseId course-cohort the attempt belongs to
   * @param challengeId challenge of the node
   */
  hasOpenAttempt(courseId: string, challengeId: string): Observable<boolean> {
    const page = (status: AttemptStatus): Observable<boolean> =>
      this.http
        .get<OwnAttemptsPage>(
          `/engine-challenge/attempts/me?page=0&size=${OPEN_ATTEMPTS_PAGE_SIZE}&status=${status}`,
          // A courtesy read: a failure is answered as "no open attempt", without a toast.
          { context: new HttpContext().set(SKIP_ERROR_TOAST, true) },
        )
        .pipe(
          map(
            response =>
              response.content?.some(
                attempt => attempt.challengeId === challengeId && attempt.courseId === courseId,
              ) ?? false,
          ),
          // One status that cannot be read does not hide what the other one says.
          catchError(() => of(false)),
        );
    return forkJoin(OPEN_STATUSES.map(page)).pipe(
      timeout({ first: ENTRY_ITEMS_TIMEOUT_MS }),
      map(found => found.some(Boolean)),
      catchError(() => of(false)),
    );
  }
}

/**
 * The entry with the Motor's item policy: the same rules it sends to Accounting, so the lists are
 * exactly what the reservation takes. An empty effect list with items allowed means every effect,
 * and the exam flag is the Motor's, not the node's guess.
 */
function exactEntry(
  units: BackendInventoryItem[],
  content: EntryRow,
  policy: ChallengeItemPolicy,
): EntryItems {
  const effects = policy.allowedItemEffects ?? [];
  const rules: ChallengeItemRules = {
    itemsAllowed: policy.itemsAllowed,
    allowedEffects: policy.itemsAllowed && effects.length === 0 ? null : effects,
    maxItems: policy.maxItemsPerAttempt ?? null,
  };
  return entryOf(itemSelection(units, content, policy.exam === true, rules), rules, true);
}

/** The entry question's lists from the selection the rules made. */
function entryOf(
  selection: ItemSelection<BackendInventoryItem>,
  rules: ChallengeItemRules,
  exact: boolean,
): EntryItems {
  return {
    items: selection.items.map(toEntryItem),
    blocked: selection.blocked.map(toEntryItem),
    otherRow: selection.otherRow.map(toEntryItem),
    acceptsItems:
      rules.itemsAllowed !== false && rules.allowedEffects?.length !== 0 && rules.maxItems !== 0,
    exact,
  };
}

function toEntryItem(item: BackendInventoryItem): EntryItem {
  return {
    itemInstanceId: item.itemInstanceId,
    itemName: item.itemName,
    itemEffect: item.itemEffect ?? null,
    art: itemArt(item.itemType, item.maxCharges, {
      shape: item.iconShape,
      variant: item.iconVariant,
    }),
  };
}
