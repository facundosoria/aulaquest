import {
  computed,
  inject,
  Injectable,
  linkedSignal,
  signal,
  untracked,
  type Signal,
  type WritableSignal,
} from '@angular/core';

import type {
  EditableActivity,
  CatalogRelationType,
  RuleGroup,
} from '../../data-access/roadmap/roadmap.models';
import type { RelationPatch } from '../../data-access/roadmap/roadmap-data.port';
import { RoadmapStore } from '../../data-access/roadmap/roadmap.store';
import type { EditorNode } from '../../domain/graph-editor-projection';
import { needsRuleTree, ruleLeaves } from '../../domain/rule-tree';
import type { RequirementDraft, RequirementDraftNode } from '../../domain/requirement-picker';
import { editedNodeWith } from '../../ui/entity-editor-dialog/editor-mappers';

export type SaveState = 'idle' | 'saving' | 'saved' | 'error';

/** A draft key ignores operand order and an ineffective root mode. */
function draftKey(draft: RequirementDraft): string {
  const node = (operand: RequirementDraftNode): string =>
    operand.kind === 'leaf'
      ? operand.itemId
      : `${operand.op}:${operand.minXpText.trim()}(${operand.operands.map(node).sort().join(',')})`;
  const operands = draft.operands.map(node).sort();
  const xp = Number(draft.minXpText) > 0 ? Number(draft.minXpText) : '';
  return `${operands.length < 2 ? 'AND' : draft.op}:${xp}(${operands.join(',')})`;
}

/** Drafts and persistence for one graph editor instance. */
@Injectable()
export class GraphEditorSession {
  private readonly store = inject(RoadmapStore);
  readonly drafts = signal<ReadonlyMap<string, RequirementDraft>>(new Map());
  readonly stashes = signal<
    ReadonlyMap<string, { readonly draft: RequirementDraft; readonly drafted: boolean }>
  >(new Map());
  readonly saveStates = signal<
    ReadonlyMap<string, { readonly state: SaveState; readonly error: string }>
  >(new Map());
  readonly savingOwner = signal<string | null>(null);
  readonly dataSaving = signal(false);
  readonly edgeSaving = signal(false);
  readonly pendingBusy = signal(false);
  readonly beforeRemoval = signal<{ key: string; draft: RequirementDraft } | null>(null);

  /** Data fields reset when their saved owner changes, not on each selection read. */
  dataFields(
    owner: Signal<EditorNode | null>,
    selectedId: Signal<string | null>,
  ): {
    name: WritableSignal<string>;
    mandatory: WritableSignal<boolean>;
    touched: WritableSignal<boolean>;
    error: WritableSignal<string>;
  } {
    const key = computed(() => {
      const value = owner();
      return value ? `${value.id}|${value.mandatory}|${value.name}` : '';
    });
    return {
      name: linkedSignal({ source: key, computation: () => untracked(() => owner()?.name ?? '') }),
      mandatory: linkedSignal({
        source: key,
        computation: () => untracked(() => owner()?.mandatory ?? true),
      }),
      touched: linkedSignal({ source: selectedId, computation: () => false }),
      error: linkedSignal({ source: selectedId, computation: () => '' }),
    };
  }

  setSaveState(ownerId: string, state: SaveState, error = ''): void {
    const next = new Map(this.saveStates());
    if (state === 'idle') next.delete(ownerId);
    else next.set(ownerId, { state, error });
    this.saveStates.set(next);
  }

  setStash(
    ownerId: string,
    stash: { readonly draft: RequirementDraft; readonly drafted: boolean } | null,
  ): void {
    if (!stash && !this.stashes().has(ownerId)) return;
    const next = new Map(this.stashes());
    if (stash) next.set(ownerId, stash);
    else next.delete(ownerId);
    this.stashes.set(next);
  }

  dropDraft(ownerId: string): void {
    const next = new Map(this.drafts());
    next.delete(ownerId);
    this.drafts.set(next);
    this.setSaveState(ownerId, 'idle');
  }

  commit(ownerId: string, draft: RequirementDraft, saved: RequirementDraft | null): void {
    const next = new Map(this.drafts());
    if (saved && draftKey(saved) === draftKey(draft)) next.delete(ownerId);
    else next.set(ownerId, draft);
    this.drafts.set(next);
    if (draft.operands.length > 0 || Number(draft.minXpText) > 0) this.setStash(ownerId, null);
    if (this.saveStates().get(ownerId)?.state !== 'saving') this.setSaveState(ownerId, 'idle');
  }

  /**
   * The saves below leave a plain failure to the editor (`inlineError`): its tab, footer or
   * relation view says why, so the store adds no toast and `onError` gets the error to word it.
   */
  saveRules(
    ownerId: string,
    rule: RuleGroup,
    onOk: () => void,
    onError: (err: unknown) => void,
  ): void {
    this.savingOwner.set(ownerId);
    this.setSaveState(ownerId, 'saving');
    this.store.saveRules(
      ownerId,
      {
        mode: rule.op,
        prerequisiteIds: ruleLeaves(rule),
        ...(needsRuleTree(rule) ? { rule } : {}),
      },
      () => {
        this.savingOwner.set(null);
        const next = new Map(this.drafts());
        next.delete(ownerId);
        this.drafts.set(next);
        this.setSaveState(ownerId, 'saved');
        onOk();
      },
      (err: unknown) => {
        this.savingOwner.set(null);
        onError(err);
      },
      { inlineError: true },
    );
  }

  /** Saves a connection without changing the confirmed graph until a fresh read succeeds. */
  saveConnectionRule(
    ownerId: string,
    ownerKind: 'node' | 'section',
    rule: RuleGroup,
    onOk: () => void,
    onError: (error: unknown) => void,
  ): void {
    if (this.savingOwner()) return;
    this.savingOwner.set(ownerId);
    this.setSaveState(ownerId, 'saving');
    const failed = (error: unknown): void => {
      this.savingOwner.set(null);
      this.setSaveState(ownerId, 'error');
      if (error !== 'refresh-failed')
        this.store.reloadConfirmed(
          () => undefined,
          () => undefined,
        );
      onError(error);
    };
    const accepted = (): void => {
      this.store.reloadConfirmed(
        () => {
          this.savingOwner.set(null);
          this.setSaveState(ownerId, 'saved');
          onOk();
        },
        () => failed('refresh-failed'),
      );
    };
    const choice = { mode: rule.op, prerequisiteIds: ruleLeaves(rule), rule };
    if (ownerKind === 'section') this.store.saveUnitRules(ownerId, choice, accepted, failed);
    else this.store.saveRules(ownerId, choice, accepted, failed);
  }

  saveData(
    owner: EditorNode,
    activity: EditableActivity,
    name: string,
    isMandatory: boolean,
    onOk: () => void,
    onError: (err: unknown) => void,
  ): void {
    this.dataSaving.set(true);
    this.store.editActivity(
      owner.unitId,
      owner.id,
      editedNodeWith(activity, { name, isMandatory }),
      () => {
        this.dataSaving.set(false);
        onOk();
      },
      (err: unknown) => {
        this.dataSaving.set(false);
        onError(err);
      },
      { inlineError: true },
    );
  }

  addRelation(
    from: string,
    to: string,
    type: CatalogRelationType,
    onOk: () => void,
    onError: (err: unknown) => void,
  ): void {
    this.pendingBusy.set(true);
    this.store.addRelation(
      from,
      to,
      type,
      () => {
        this.pendingBusy.set(false);
        onOk();
      },
      (err: unknown) => {
        this.pendingBusy.set(false);
        onError(err);
      },
      { inlineError: true },
    );
  }

  updateRelation(
    id: string,
    patch: RelationPatch,
    onOk: () => void,
    onError: (err: unknown) => void,
  ): void {
    this.edgeSaving.set(true);
    this.store.updateRelation(
      id,
      patch,
      () => {
        this.edgeSaving.set(false);
        onOk();
      },
      (err: unknown) => {
        this.edgeSaving.set(false);
        onError(err);
      },
      { inlineError: true },
    );
  }

  removeRelation(id: string, onOk: () => void, onError: (err: unknown) => void): void {
    this.edgeSaving.set(true);
    this.store.removeRelation(
      id,
      () => {
        this.edgeSaving.set(false);
        onOk();
      },
      (err: unknown) => {
        this.edgeSaving.set(false);
        onError(err);
      },
      { inlineError: true },
    );
  }
}
