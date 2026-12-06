import { inject, linkedSignal, signal } from '@angular/core';
import { Observable, of, switchMap, tap } from 'rxjs';

import { I18nPort } from '../../../core/i18n';
import { ToastService } from '../../../core/services/toast.service';
import { ApiFieldErrors } from './catalog-manage.service';
import { ChestManageService } from './chest-manage.service';
import { ChestEditorAction, ChestEditorRecovery, chestEditorFailure } from './chest-manage-display';
import { ChestRequest, ChestResponse } from './chest.models';
import { MarketFieldError, marketProblemOf } from './market-api-error';

/** What the step editor emits when the professor saves, publishes or changes the status. */
export interface ChestEditorSubmit {
  readonly action: ChestEditorAction;
  readonly request: ChestRequest;
  /** Whether the editor holds changes the chest does not have yet. */
  readonly dirty: boolean;
  /** Name of each prize of `request.prizes`, to name the one tpi-market refuses. */
  readonly prizeNames: readonly string[];
}

/** What the editor shows above the step when an action fails. */
export interface ChestEditorSaveError {
  /** The action that failed; `reload` when the chest could not be read again. */
  readonly action: ChestEditorAction | 'reload';
  readonly message: string;
  readonly recovery: ChestEditorRecovery | null;
  /** The changes were saved before the command failed, so only the command is left. */
  readonly saved: boolean;
  /** Prizes tpi-market refused, by name. */
  readonly refusedPrizes: readonly string[];
}

/** What a busy editor is doing. */
export type ChestEditorBusy = ChestEditorAction | 'reload';

/**
 * Editor field of each tpi-market request field, by the start of the field with its words lowered
 * and joined: `purchase_limit.max_per_student` and `purchaseLimit` both start with `purchaselimit`.
 */
const FIELD_KEYS: readonly (readonly [string, string])[] = [
  ['name', 'name'],
  ['description', 'description'],
  ['coinprice', 'coinPrice'],
  ['purchaselimit', 'limitMax'],
  ['rarityweights', 'rarityWeights'],
];

/**
 * The fields tpi-market refused, as the editor keys them, each with the editor's own text, and the
 * names of the refused prizes. A backend `message` is never kept (AGENTS.md FORBIDDEN #12).
 * `prizes[3].source_offer_id` names the fourth prize; `rarity_weights.common` marks the weights.
 * @param errors the field errors of the problem
 * @param prizeNames name of each prize of the request
 * @param i18n translation port, read in the active language
 * @returns the field errors and the refused prizes
 */
export function chestEditorFieldErrors(
  errors: readonly MarketFieldError[],
  prizeNames: readonly string[],
  i18n: I18nPort,
): { readonly fields: ApiFieldErrors; readonly refusedPrizes: readonly string[] } {
  const fields: ApiFieldErrors = {};
  const refused = new Set<string>();
  for (const error of errors) {
    const prize = /^prizes\[(\d+)\]/.exec(error.field);
    if (prize) {
      fields['prizes'] = i18n.t('marketplace.chests.editor.review.fieldRejected');
      const name = prizeNames[Number(prize[1])];
      if (name) refused.add(name);
      continue;
    }
    const flat = error.field.replace(/[._-]/g, '').toLowerCase();
    const key = FIELD_KEYS.find(([start]) => flat.startsWith(start))?.[1];
    if (key) fields[key] = i18n.t('marketplace.chests.editor.review.fieldRejected');
  }
  return { fields, refusedPrizes: [...refused] };
}

/** Options of a {@link ChestEditorSession}. */
export interface ChestEditorSessionOptions {
  readonly courseId: () => string;
  /** The chest as the page loaded it; `null` while creating. */
  readonly chest: () => ChestResponse | null | undefined;
  /** Leaves the editor once an action succeeded. */
  readonly done: () => void;
}

/**
 * Saving, publishing and changing the status of a chest from the step editor (Taiga #14156),
 * shared by the create and the edit page. Create it as a field of the page (it needs an injection
 * context). Every request is quiet (`ChestManageService`): a failure is told once, by the editor
 * callout.
 *
 * Publishing or changing the status of a chest with unsaved changes takes two calls: the save
 * first (`POST` or `PUT`) and the command after. A saved chest replaces the loaded one at once, so
 * when the command fails the next try sends only the command, and a new chest is never created
 * twice.
 */
export class ChestEditorSession {
  private readonly service = inject(ChestManageService);
  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);

  /** The chest as saved: the loaded one, or the one the last save returned. */
  readonly chest = linkedSignal<ChestResponse | null>(() => this.options.chest() ?? null);
  readonly busy = signal<ChestEditorBusy | null>(null);
  readonly error = signal<ChestEditorSaveError | null>(null);
  readonly serverErrors = signal<ApiFieldErrors>({});
  /** The chest was read again after a conflict: the editor says the changes were not kept. */
  readonly reloaded = signal(false);

  constructor(private readonly options: ChestEditorSessionOptions) {}

  /** Runs an action of the editor; a second one while the first runs is ignored. */
  submit(event: ChestEditorSubmit): void {
    if (this.busy() !== null) return;
    const { action } = event;
    const base = this.chest();
    const saves =
      base === null || event.dirty || action === 'saveDraft' || action === 'saveChanges';
    let saved = false;

    this.busy.set(action);
    this.error.set(null);
    this.serverErrors.set({});
    this.reloaded.set(false);

    const save$: Observable<ChestResponse> = saves
      ? this.save(base, event.request).pipe(
          tap(chest => {
            this.chest.set(chest);
            saved = true;
          }),
        )
      : of(base);

    save$.pipe(switchMap(chest => this.command(action, chest))).subscribe({
      next: chest => {
        this.busy.set(null);
        this.toast.show('success', this.successText(action, chest.name));
        this.options.done();
      },
      error: (err: unknown) => {
        this.busy.set(null);
        const fieldErrors = saved ? [] : (marketProblemOf(err)?.errors ?? []);
        if (fieldErrors.length > 0) {
          const { fields, refusedPrizes } = chestEditorFieldErrors(
            fieldErrors,
            event.prizeNames,
            this.i18n,
          );
          this.serverErrors.set(fields);
          this.error.set({
            action,
            message: this.i18n.t('marketplace.chests.editor.review.fieldsRejected'),
            recovery: null,
            saved,
            refusedPrizes,
          });
          return;
        }
        const failure = chestEditorFailure(this.i18n, action, err);
        this.error.set({ action, ...failure, saved, refusedPrizes: [] });
      },
    });
  }

  /**
   * Reads the chest again after a conflict. The editor then shows the saved chest, and the changes
   * of the professor are gone: `reloaded` keeps saying so until the next action.
   */
  reload(): void {
    const chest = this.chest();
    if (this.busy() !== null || chest === null) return;
    this.busy.set('reload');
    this.service.fetch(this.options.courseId(), chest.chestId).subscribe({
      next: fresh => {
        this.busy.set(null);
        this.error.set(null);
        this.serverErrors.set({});
        this.chest.set(fresh);
        this.reloaded.set(true);
      },
      error: (err: unknown) => {
        this.busy.set(null);
        const failure = chestEditorFailure(this.i18n, 'saveChanges', err);
        this.error.set({
          action: 'reload',
          message: failure.message,
          recovery: 'reload',
          saved: false,
          refusedPrizes: [],
        });
      },
    });
  }

  private save(base: ChestResponse | null, request: ChestRequest): Observable<ChestResponse> {
    const courseId = this.options.courseId();
    return base === null
      ? this.service.create(courseId, request)
      : this.service.update(courseId, base.chestId, { ...request, version: base.version });
  }

  private command(action: ChestEditorAction, chest: ChestResponse): Observable<ChestResponse> {
    const courseId = this.options.courseId();
    switch (action) {
      case 'publish':
      case 'reactivate':
        return this.service.publish(courseId, chest.chestId);
      case 'deactivate':
        return this.service.deactivate(courseId, chest.chestId);
      default:
        return of(chest);
    }
  }

  private successText(action: ChestEditorAction, name: string): string {
    switch (action) {
      case 'publish':
        return this.i18n.t('marketplace.chests.manage.list.toasts.published', { name });
      case 'reactivate':
        return this.i18n.t('marketplace.chests.manage.list.toasts.reactivated', { name });
      case 'deactivate':
        return this.i18n.t('marketplace.chests.manage.list.toasts.deactivated', { name });
      default:
        return this.i18n.t(`marketplace.chests.editor.review.saved.${action}`, { name });
    }
  }
}
