import { InjectionToken, Signal, computed, inject } from '@angular/core';

import {
  patchState,
  signalStoreFeature,
  withComputed,
  withMethods,
  withState,
} from '@ngrx/signals';

import { generateUuidV4 } from '../../../../../../core/utils/secure-random-uuid';

import { GradingProfile } from '../auto-grading.models';

import { validateCards } from './card-validation';
import { MAX_TESTS } from '../totals/grading-totals';

import { slugify, uniqueSlug } from './slug';
import { TestCard, TestCardDraft, TestCardScoring, TestCardVisibility } from './test-card.model';

/**
 * Optional factory of client-only card uids, for deterministic tests. Without a provider the
 * slice uses `crypto.randomUUID()`.
 */
export const TEST_CARD_UID_FACTORY = new InjectionToken<() => string>('TEST_CARD_UID_FACTORY');

/**
 * Default uid factory.
 * @returns a random uid
 */
const randomUid = (): string => generateUuidV4();

/**
 * Editable fields of a card. Editing `id` marks it as edited by hand.
 */
export type TestCardPatch = Partial<Omit<TestCard, 'uid' | 'idEdited'>>;

/**
 * State contract of the test cards slice.
 */
export interface TestCardsState {
  readonly cards: TestCard[];
  readonly retiredIds: string[];
  readonly savedCardIds: string[];
  /** Counts the loads and the saves, so something that depends on the version can tell them apart. */
  readonly revision: number;
}

/**
 * SignalStore feature with the test cards of the auto-grading form ("2. PRUEBAS"). It holds no
 * translated text: callers pass the already translated default and copy names. Compose it with
 * `withFeature(store => withTestCards(store.selectedProfile))`.
 * @param selectedProfile profile whose card types the cards are validated against
 * @returns the store feature
 */
// eslint-disable-next-line @typescript-eslint/explicit-function-return-type -- NgRx infers the feature type
export function withTestCards(selectedProfile: Signal<GradingProfile | null>) {
  return signalStoreFeature(
    withState<TestCardsState>({ cards: [], retiredIds: [], savedCardIds: [], revision: 0 }),
    withComputed(store => ({
      canAddCard: computed(() => store.cards().length < MAX_TESTS),
      cardErrors: computed(() =>
        validateCards(
          store.cards(),
          (selectedProfile()?.cardTypes ?? []).map(cardType => cardType.id),
          store.retiredIds(),
        ),
      ),
    })),
    withMethods(store => {
      const newUid = inject(TEST_CARD_UID_FACTORY, { optional: true }) ?? randomUid;
      const idsExcept = (uid: string | null): string[] =>
        store
          .cards()
          .filter(card => card.uid !== uid)
          .map(card => card.id);

      const allTakenIds = (uid: string | null): string[] => [
        ...idsExcept(uid),
        ...store.retiredIds(),
      ];

      const updateOne = (uid: string, update: (card: TestCard) => TestCard): void => {
        patchState(store, {
          cards: store.cards().map(card => (card.uid === uid ? update(card) : card)),
        });
      };

      const sameId = (a: string, b: string): boolean => a.toLowerCase() === b.toLowerCase();

      /**
       * Keeps `retiredIds` right after a card changed its id: the saved id it left is retired
       * (unless another card still uses it) and a saved id it goes back to is free again.
       * @param uid card whose id changed
       * @param oldId id it had
       * @param newId id it has now
       */
      const reconcileRetiredIds = (uid: string, oldId: string, newId: string): void => {
        if (sameId(oldId, newId)) {
          return;
        }
        const saved = store.savedCardIds();
        let retired = store.retiredIds();
        if (saved.some(id => sameId(id, newId))) {
          retired = retired.filter(id => !sameId(id, newId));
        }
        const usedByAnother = store.cards().some(c => c.uid !== uid && sameId(c.id, oldId));
        if (
          oldId.length > 0 &&
          saved.some(id => sameId(id, oldId)) &&
          !usedByAnother &&
          !retired.some(id => sameId(id, oldId))
        ) {
          retired = [...retired, oldId];
        }
        if (retired !== store.retiredIds()) {
          patchState(store, { retiredIds: retired });
        }
      };

      return {
        /**
         * Replaces every card with the ones read from `grading.yml`, giving each a new uid.
         * @param drafts cards read from the file, in suite order
         * @param retiredIds ids retired in earlier saves that cannot be reused
         */
        loadCards(drafts: readonly TestCardDraft[], retiredIds: readonly string[] = []): void {
          patchState(store, {
            cards: drafts.map(draft => ({ ...draft, uid: newUid() })),
            retiredIds: [...retiredIds],
            savedCardIds: drafts.map(draft => draft.id).filter(id => id.length > 0),
            revision: store.revision() + 1,
          });
        },

        /**
         * Records the ids that were just saved, so removing or renaming one of those cards retires
         * its id like one that came from the file. Takes the ids that were sent, not the ones of
         * the moment the save ends: the teacher may have edited in between.
         * @param cardIds ids of the cards in the version that was saved
         */
        markSaved(cardIds: readonly string[]): void {
          const sent = cardIds.filter(id => id.length > 0);
          const inUse = store.cards().map(card => card.id);
          const retired = store.retiredIds();
          // The form stays editable while the save is in flight: a sent id that no card uses now was
          // renamed or removed on the way, and nothing retired it because it was not saved yet.
          const orphaned = sent.filter(
            id => !inUse.some(used => sameId(used, id)) && !retired.some(r => sameId(r, id)),
          );
          patchState(store, {
            savedCardIds: sent,
            retiredIds: orphaned.length > 0 ? [...retired, ...orphaned] : retired,
            revision: store.revision() + 1,
          });
        },

        /**
         * Appends a card with the default values; refused at 100 cards.
         * @param typeId card type id from the selected profile
         * @param name translated default name, e.g. "Prueba 3"
         */
        addCard(typeId: string, name: string): void {
          if (!store.canAddCard()) {
            return;
          }
          const card: TestCard = {
            uid: newUid(),
            typeId,
            name,
            id: uniqueSlug(slugify(name), allTakenIds(null)),
            idEdited: false,
            points: null,
            scoring: 'proportional',
            visibility: 'tests',
            className: '',
            methods: [],
            collapsed: false,
          };
          patchState(store, { cards: [...store.cards(), card] });
        },

        /**
         * Inserts a copy right after the card, with a new uid and a new unique id that follows
         * the name; refused at 100 cards.
         * @param uid card to copy
         * @param copySuffix translated suffix appended to the name, e.g. " (copia)"
         */
        duplicateCard(uid: string, copySuffix: string): void {
          const cards = store.cards();
          const index = cards.findIndex(card => card.uid === uid);
          if (index < 0 || !store.canAddCard()) {
            return;
          }
          const name = `${cards[index].name}${copySuffix}`;
          const copy: TestCard = {
            ...cards[index],
            uid: newUid(),
            name,
            id: uniqueSlug(slugify(name), allTakenIds(null)),
            idEdited: false,
          };
          patchState(store, {
            cards: [...cards.slice(0, index + 1), copy, ...cards.slice(index + 1)],
          });
        },

        /**
         * Removes a card, without confirmation. When the card was present in the saved version,
         * its id is added to `retiredIds` so it cannot be reused.
         * @param uid card to remove
         */
        removeCard(uid: string): void {
          const card = store.cards().find(c => c.uid === uid);
          if (!card) {
            return;
          }
          const isSaved = store
            .savedCardIds()
            .some(savedId => savedId.toLowerCase() === card.id.toLowerCase());
          const alreadyRetired = store
            .retiredIds()
            .some(retiredId => retiredId.toLowerCase() === card.id.toLowerCase());
          const nextRetired =
            isSaved && !alreadyRetired && card.id.length > 0
              ? [...store.retiredIds(), card.id]
              : store.retiredIds();

          patchState(store, {
            cards: store.cards().filter(c => c.uid !== uid),
            retiredIds: nextRetired,
          });
        },

        /**
         * Collapses or expands a card.
         * @param uid card to toggle
         */
        toggleCollapsed(uid: string): void {
          updateOne(uid, card => ({ ...card, collapsed: !card.collapsed }));
        },

        /**
         * Sets what the student sees of a card's suite; `compileGradingYaml` writes it only when
         * it is not `tests`.
         * @param uid card to update
         * @param visibility chosen visibility
         */
        setVisibility(uid: string, visibility: TestCardVisibility): void {
          updateOne(uid, card => ({ ...card, visibility }));
        },

        /**
         * Overwrites the points of every card at once, in card order (even split).
         * @param points points of each card; a card without a value keeps its points
         */
        setPoints(points: readonly number[]): void {
          patchState(store, {
            cards: store.cards().map((card, index) => ({
              ...card,
              points: points[index] ?? card.points,
            })),
          });
        },

        /**
         * Updates the fields of a card. While the id was not edited by hand it follows the name
         * (as a unique slug); patching a different `id` marks it as edited, so it stops following.
         * @param uid card to update
         * @param patch fields to change
         */
        updateCard(uid: string, patch: TestCardPatch): void {
          const before = store.cards().find(card => card.uid === uid);
          updateOne(uid, card => {
            const next: TestCard = { ...card, ...patch };
            if (patch.id !== undefined && patch.id !== card.id) {
              return { ...next, idEdited: true };
            }
            if (patch.name !== undefined && !card.idEdited) {
              return { ...next, id: uniqueSlug(slugify(patch.name), allTakenIds(uid)) };
            }
            return next;
          });
          const after = store.cards().find(card => card.uid === uid);
          if (before !== undefined && after !== undefined) {
            reconcileRetiredIds(uid, before.id, after.id);
          }
        },

        /**
         * Restores an exact snapshot of cards and retiredIds (used by undo).
         * @param cards cards to restore
         * @param retiredIds retired ids to restore
         */
        restoreSnapshot(cards: readonly TestCard[], retiredIds: readonly string[]): void {
          patchState(store, {
            cards: [...cards],
            retiredIds: [...retiredIds],
          });
        },

        /**
         * Applies bulk changes (scoring and/or visibility) across matching cards.
         * @param uids uids of cards to modify
         * @param patch properties to update
         */
        bulkApply(
          uids: readonly string[],
          patch: { readonly scoring?: TestCardScoring; readonly visibility?: TestCardVisibility },
        ): void {
          const targetUids = new Set(uids);
          patchState(store, {
            cards: store.cards().map(card => {
              if (!targetUids.has(card.uid)) {
                return card;
              }
              return {
                ...card,
                ...(patch.scoring !== undefined ? { scoring: patch.scoring } : {}),
                ...(patch.visibility !== undefined ? { visibility: patch.visibility } : {}),
              };
            }),
          });
        },

        /**
         * Appends multiple new cards up to the 100 card cap. Each card keeps the id of its draft
         * when it is free; an empty, taken or retired id (or one repeated inside the batch) is
         * replaced by a unique one that follows the name.
         * @param drafts new card drafts to append
         */
        batchAddCards(drafts: readonly TestCardDraft[]): void {
          const room = Math.max(0, MAX_TESTS - store.cards().length);
          const accepted = drafts.slice(0, room);
          const taken = allTakenIds(null);
          const newCards: TestCard[] = accepted.map(draft => {
            const id = uniqueSlug(draft.id !== '' ? draft.id : slugify(draft.name), taken);
            taken.push(id);
            return { ...draft, id, uid: newUid() };
          });
          patchState(store, {
            cards: [...store.cards(), ...newCards],
          });
        },

        /**
         * Updates multiple cards by uid in a single state change.
         * @param updates array of uid and patch pairs
         */
        batchUpdateCards(
          updates: readonly { readonly uid: string; readonly patch: TestCardPatch }[],
        ): void {
          const patchMap = new Map(updates.map(u => [u.uid, u.patch]));
          patchState(store, {
            cards: store.cards().map(card => {
              const p = patchMap.get(card.uid);
              if (!p) {
                return card;
              }
              return { ...card, ...p };
            }),
          });
        },
      };
    }),
  );
}
