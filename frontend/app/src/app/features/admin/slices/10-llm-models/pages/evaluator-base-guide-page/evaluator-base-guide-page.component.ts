import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  signal,
  untracked,
} from '@angular/core';
import { NavigationExtras } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericConfirmModal,
  GenericModal,
  GenericSelect,
  GenericSelectOption,
  GenericSkeleton,
  GenericSubtitle,
  GenericTextarea,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../../core/a11y/overlay-focus.directive';
import { LeaveConfirmable } from '../../../../../../core/guards/unsaved-changes.guard';
import { AppDateTimePipe } from '../../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { ErrorStateComponent } from '../../../../../../core/ui/error-state/error-state.component';
import { UserLookupService } from '../../../../data-access/user-lookup.service';
import {
  formatHistoryAuthor,
  isSystemAuthor,
  toHistoryUserMap,
} from '../../../04-parameter-history/data-access/parameter-history.view';
import {
  BaseGuideHistoryEntry,
  BaseGuideSource,
  BaseGuideVersion,
  MAX_BASE_GUIDE_REASON,
  MAX_BASE_GUIDE_TEXT,
} from '../../data-access/evaluator-base-guide.models';
import { EvaluatorBaseGuideService } from '../../data-access/evaluator-base-guide.service';
import {
  BASE_GUIDE_FAILURE_KEYS,
  BASE_GUIDE_SOURCE_KEYS,
  BaseGuideFailureKind,
  classifyBaseGuideFailure,
} from '../../data-access/evaluator-base-guide.view';
import { BaseGuideDiffComponent } from '../../ui/base-guide-diff/base-guide-diff.component';
import {
  BaseGuideHistoryComponent,
  BaseGuideHistoryRow,
} from '../../ui/base-guide-history/base-guide-history.component';

const KEY = 'admin.llm.baseGuide.';

/** What the floor confirmation dialog will send again once the admin confirms. */
type PendingChange =
  { readonly kind: 'save' } | { readonly kind: 'revert'; readonly version: number };

/**
 * Administración → IA → Guía base del evaluador: the text every evaluator of the organization
 * starts from. Each save makes a new version; any earlier one can be restored. A change to the
 * rules no teacher can override asks for an explicit confirmation first.
 */
@Component({
  selector: 'app-evaluator-base-guide-page',
  imports: [
    AppDateTimePipe,
    BaseGuideDiffComponent,
    BaseGuideHistoryComponent,
    ErrorStateComponent,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericConfirmModal,
    GenericModal,
    GenericSelect,
    GenericSkeleton,
    GenericSubtitle,
    GenericTextarea,
    GenericTitle,
    OverlayFocusDirective,
    TPipe,
  ],
  providers: [UserLookupService],
  templateUrl: './evaluator-base-guide-page.component.html',
  styleUrl: './evaluator-base-guide-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '(window:beforeunload)': 'warnBeforeUnload($event)' },
})
export class EvaluatorBaseGuidePageComponent implements LeaveConfirmable {
  private readonly service = inject(EvaluatorBaseGuideService);
  private readonly userLookup = inject(UserLookupService);
  private readonly i18n = inject(I18nPort);

  protected readonly maxText = MAX_BASE_GUIDE_TEXT;
  protected readonly maxReason = MAX_BASE_GUIDE_REASON;

  protected readonly currentResource = this.service.currentResource();
  protected readonly historyResource = this.service.historyResource();

  /** The version in force that the editor has loaded: its number travels as `baseVersion`. */
  readonly current = signal<BaseGuideVersion | null>(null);
  readonly draft = signal('');
  readonly reason = signal('');
  readonly saving = signal(false);
  /** Why the last change failed; null when nothing failed. */
  readonly failure = signal<BaseGuideFailureKind | null>(null);

  readonly revertTarget = signal<number | null>(null);
  readonly revertReason = signal('');
  readonly pendingFloor = signal<PendingChange | null>(null);
  readonly floorUnderstood = signal(false);
  /** Whether the dialog that asks before leaving with an unsaved draft is open. */
  readonly confirmLeave = signal(false);
  private leaveDecision: Promise<boolean> | undefined;
  private leaveResolver: ((leave: boolean) => void) | undefined;
  private leaveApproved = false;

  /** Version whose differences are on screen; null follows the one in force. */
  readonly chosen = signal<number | null>(null);
  /** The older side picked by hand; null is the version before the chosen one. */
  readonly fromOverride = signal<number | null>(null);

  protected readonly dirty = computed(() => this.draft() !== (this.current()?.text ?? ''));
  protected readonly textTooLong = computed(() => this.draft().length > MAX_BASE_GUIDE_TEXT);
  protected readonly canSave = computed(
    () =>
      !this.saving() &&
      this.current() !== null &&
      this.dirty() &&
      this.draft().trim().length > 0 &&
      !this.textTooLong() &&
      this.reason().trim().length > 0,
  );
  protected readonly canRevert = computed(
    () => !this.saving() && this.revertReason().trim().length > 0,
  );
  protected readonly dialogOpen = computed(
    () => this.revertTarget() !== null || this.pendingFloor() !== null,
  );

  private readonly history = computed<readonly BaseGuideHistoryEntry[]>(() =>
    this.historyResource.hasValue() ? (this.historyResource.value()?.versions ?? []) : [],
  );

  /** Applies what the server sent for the version in force, keeping an unsaved draft. */
  private readonly adoptLoaded = effect(() => {
    const loaded = this.currentResource.hasValue() ? this.currentResource.value() : undefined;
    if (loaded) {
      untracked(() => this.adopt(loaded, false));
    }
  });

  /** Asks users-service for the authors of the versions, one id each. */
  private readonly lookUpAuthors = effect(() => {
    const ids = [this.current()?.authorId, ...this.history().map(entry => entry.authorId)];
    this.userLookup.request(ids.filter((id): id is string => !!id && !isSystemAuthor(id)));
  });

  protected readonly versionInForce = computed(() => this.current()?.version ?? null);
  protected readonly currentAuthor = computed(() => this.authorName(this.current()?.authorId));

  protected readonly rows = computed<readonly BaseGuideHistoryRow[]>(() => {
    this.i18n.lang();
    const shown = this.diffTo();
    return this.history().map(entry => ({
      version: entry.version,
      current: entry.current,
      floorChanged: entry.floorChanged,
      createdAt: entry.createdAt,
      authorName: this.authorName(entry.authorId),
      sourceLabel: this.sourceLabel(entry.source, entry.revertedFrom),
      reason: entry.reason?.trim() ? entry.reason : null,
      compared: entry.version === shown,
    }));
  });

  protected readonly diffTo = computed<number | null>(() => this.chosen() ?? this.versionInForce());
  protected readonly diffFrom = computed<number | null>(() => {
    const to = this.diffTo();
    if (to === null) return null;
    const manual = this.fromOverride();
    if (manual !== null) return manual;
    const earlier = this.history()
      .map(entry => entry.version)
      .filter(version => version < to);
    return earlier.length > 0 ? Math.max(...earlier) : null;
  });
  protected readonly diffResource = this.service.diffResource(() => {
    const from = this.diffFrom();
    const to = this.diffTo();
    return from !== null && to !== null ? { from, to } : null;
  });
  protected readonly noPrevious = computed(
    () => this.diffTo() !== null && this.diffFrom() === null && this.history().length > 0,
  );
  protected readonly versionOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return this.history().map(entry => ({
      value: String(entry.version),
      label: this.i18n.t(
        entry.current ? `${KEY}history.versionNumberCurrent` : `${KEY}history.versionNumber`,
        { number: entry.version },
      ),
    }));
  });

  protected readonly loadError = computed<BaseGuideFailureKind | null>(() => {
    const error = this.currentResource.error();
    return error && !this.currentResource.hasValue() ? classifyBaseGuideFailure(error) : null;
  });
  protected readonly historyFailed = computed(() => !!this.historyResource.error());
  protected readonly diffError = computed<string | null>(() => {
    const error = this.diffResource.error();
    this.i18n.lang();
    return error ? this.failureText(classifyBaseGuideFailure(error)) : null;
  });
  protected readonly loading = computed(
    () => this.currentResource.isLoading() && !this.currentResource.hasValue(),
  );

  /** The failure of the last change, worded; shown where the admin is working. */
  protected readonly failureText = (kind: BaseGuideFailureKind): string =>
    this.i18n.t(`${KEY}${BASE_GUIDE_FAILURE_KEYS[kind]}`);
  protected readonly failureMessage = computed(() => {
    this.i18n.lang();
    const kind = this.failure();
    return kind ? this.failureText(kind) : null;
  });
  protected readonly loadErrorText = computed(() => {
    this.i18n.lang();
    const kind = this.loadError();
    return kind ? this.failureText(kind) : '';
  });
  protected readonly conflict = computed(() => this.failure() === 'versionConflict');
  /** A failure other than a conflict, to show inside the open dialog. */
  protected readonly dialogFailure = computed(() =>
    this.conflict() ? null : this.failureMessage(),
  );
  protected readonly revertTargetNumber = computed(() => this.revertTarget() ?? 0);
  protected readonly textError = computed(() => {
    this.i18n.lang();
    if (this.textTooLong())
      return this.i18n.t(`${KEY}editor.tooLong`, { max: MAX_BASE_GUIDE_TEXT });
    return this.failure() === 'invalidText' ? this.failureText('invalidText') : '';
  });
  protected readonly reasonError = computed(() => {
    this.i18n.lang();
    return this.failure() === 'invalidReason' && !this.dialogOpen()
      ? this.failureText('invalidReason')
      : '';
  });

  /** Moves the editor to a version in force: a new one saved here or one loaded from the server. */
  private adopt(version: BaseGuideVersion, replaceDraft: boolean): void {
    const wasDirty = this.dirty();
    this.current.set(version);
    if (replaceDraft || !wasDirty) {
      this.draft.set(version.text);
    }
  }

  protected authorName(authorId: string | null | undefined): string {
    if (!authorId || isSystemAuthor(authorId)) {
      return this.i18n.t(`${KEY}history.platformAuthor`);
    }
    return formatHistoryAuthor(
      authorId,
      toHistoryUserMap(this.userLookup.users()),
      !this.userLookup.users().has(authorId) &&
        !this.userLookup.unknown().has(authorId) &&
        !this.userLookup.failed().has(authorId),
      {
        loading: this.i18n.t(`${KEY}history.authorLoading`),
        unknown: this.i18n.t(`${KEY}history.authorUnknown`),
      },
    ).displayName;
  }

  protected sourceLabel(source: BaseGuideSource, revertedFrom: number | null): string {
    if (source === 'REVERT' && revertedFrom !== null) {
      return this.i18n.t(`${KEY}history.source.revertFrom`, { number: revertedFrom });
    }
    return this.i18n.t(`${KEY}${BASE_GUIDE_SOURCE_KEYS[source]}`);
  }

  /** Reads everything again; an unsaved draft stays. */
  reload(): void {
    this.failure.set(null);
    this.currentResource.reload();
    this.historyResource.reload();
    this.userLookup.retryFailed();
  }

  /** Router guard: leaving with an unsaved draft asks first. */
  canLeave(
    _targetUrl?: string,
    _byHistory?: boolean,
    _extras?: NavigationExtras,
  ): boolean | Promise<boolean> {
    if (!this.dirty() || this.leaveApproved) return true;
    this.confirmLeave.set(true);
    this.leaveDecision ??= new Promise<boolean>(resolve => {
      this.leaveResolver = resolve;
    });
    return this.leaveDecision;
  }

  resolveLeave(leave: boolean): void {
    this.confirmLeave.set(false);
    this.leaveApproved = leave;
    this.leaveResolver?.(leave);
    this.leaveResolver = undefined;
    this.leaveDecision = undefined;
  }

  /** Closing or reloading the tab with an unsaved draft shows the browser's own warning. */
  warnBeforeUnload(event: BeforeUnloadEvent): void {
    if (!this.dirty()) return;
    event.preventDefault();
    event.returnValue = '';
  }

  discardDraft(): void {
    this.draft.set(this.current()?.text ?? '');
  }

  setDraft(value: string): void {
    this.draft.set(value);
    this.clearInputFailure();
  }

  setReason(value: string): void {
    this.reason.set(value);
    this.clearInputFailure();
  }

  private clearInputFailure(): void {
    const kind = this.failure();
    if (kind === 'invalidText' || kind === 'invalidReason' || kind === 'invalid') {
      this.failure.set(null);
    }
  }

  save(): void {
    if (this.canSave()) {
      this.send({ kind: 'save' }, false);
    }
  }

  openRevert(version: number): void {
    this.failure.set(null);
    this.revertReason.set('');
    this.revertTarget.set(version);
  }

  closeRevert(): void {
    this.revertTarget.set(null);
    this.failure.set(null);
  }

  confirmRevert(): void {
    const version = this.revertTarget();
    if (version !== null && this.canRevert()) {
      this.send({ kind: 'revert', version }, false);
    }
  }

  confirmFloor(): void {
    const pending = this.pendingFloor();
    if (pending && this.floorUnderstood() && !this.saving()) {
      this.send(pending, true);
    }
  }

  cancelFloor(): void {
    this.pendingFloor.set(null);
    this.floorUnderstood.set(false);
    this.failure.set(null);
  }

  compare(version: number): void {
    this.chosen.set(version);
    this.fromOverride.set(null);
  }

  setFrom(value: string): void {
    this.fromOverride.set(Number(value));
  }

  setTo(value: string): void {
    this.chosen.set(Number(value));
    this.fromOverride.set(null);
  }

  /** Sends a save or a restore; one at a time, so a double click never sends twice. */
  private send(change: PendingChange, confirmFloorChange: boolean): void {
    const base = this.current();
    if (!base || this.saving()) return;
    this.saving.set(true);
    this.failure.set(null);
    const request =
      change.kind === 'save'
        ? this.service.save({
            text: this.draft(),
            reason: this.reason().trim(),
            baseVersion: base.version,
            ...(confirmFloorChange ? { confirmFloorChange: true } : {}),
          })
        : this.service.revert({
            version: change.version,
            reason: this.revertReason().trim(),
            baseVersion: base.version,
            ...(confirmFloorChange ? { confirmFloorChange: true } : {}),
          });
    request.subscribe({
      next: saved => this.onSent(saved),
      error: (error: unknown) => this.onFailed(error, change),
    });
  }

  private onSent(saved: BaseGuideVersion): void {
    this.saving.set(false);
    this.adopt(saved, true);
    this.reason.set('');
    this.revertReason.set('');
    this.revertTarget.set(null);
    this.pendingFloor.set(null);
    this.floorUnderstood.set(false);
    this.chosen.set(null);
    this.fromOverride.set(null);
    this.historyResource.reload();
  }

  private onFailed(error: unknown, change: PendingChange): void {
    this.saving.set(false);
    const kind = classifyBaseGuideFailure(error);
    if (kind === 'floorConfirmation') {
      this.revertTarget.set(null);
      this.floorUnderstood.set(false);
      this.pendingFloor.set(change);
      return;
    }
    if (kind === 'versionConflict') {
      this.revertTarget.set(null);
      this.pendingFloor.set(null);
    }
    this.failure.set(kind);
  }
}
