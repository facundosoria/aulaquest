import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericConfirmModal,
  GenericEmptyState,
  GenericInput,
  GenericListItem,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { ToastService } from '../../../../../core/services/toast.service';

import {
  EvaluationRubricResponse,
  LIBRARY_PROFILE_NAME_MAX_LENGTH,
} from '../../data-access/rubric-authoring.models';
import {
  LibraryWriteError,
  RubricLibraryService,
  libraryBlockReason,
  libraryRequestFromDocument,
} from '../../data-access/rubric-library.service';
import { RubricDocument } from '../../data-access/rubric-document.models';

/** A failure the panel explains in its own words; the backend text never reaches the user. */
interface LibraryNotice {
  readonly tone: 'danger' | 'warning';
  readonly text: string;
}

/**
 * Container of the private rubric library of the professor, shown above the rubric editor.
 *
 * It lists the reusable profiles of the language of the challenge, applies one to THIS challenge
 * (`mode=library`), retires one behind a destructive confirmation and saves the custom rubric on
 * screen as a new profile. Saving to the library never changes the rubric of the challenge: the
 * professor selects the profile explicitly. Applying replaces the stored rubric, so it waits until
 * the edits on screen are saved or discarded. The list is a short, per-professor set, so it has no
 * view toggle or pagination (ui-standardization decision 8).
 */
@Component({
  selector: 'app-rubric-library-panel',
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericConfirmModal,
    GenericEmptyState,
    GenericInput,
    GenericListItem,
    GenericSkeleton,
    TPipe,
  ],
  template: `
    <section class="library" aria-labelledby="rubric-library-title" [attr.aria-busy]="loading()">
      <header class="library-heading">
        <h2 id="rubric-library-title" #title tabindex="-1">
          {{ 'rubricAuthoring.library.title' | t }}
        </h2>
      </header>
      <p class="library-description">{{ 'rubricAuthoring.library.intro' | t }}</p>
      <p class="tpi-sr-only" role="status">
        {{ loading() ? ('rubricAuthoring.library.loading' | t) : '' }}
      </p>

      @if (notice(); as failure) {
        <generic-callout [tone]="failure.tone" density="compact">
          <p class="notice-text">{{ failure.text }}</p>
        </generic-callout>
      }

      @if (loadFailed()) {
        <generic-callout
          tone="danger"
          density="compact"
          [title]="'rubricAuthoring.library.loadError' | t"
        >
          <p class="notice-text">{{ 'rubricAuthoring.library.loadErrorBody' | t }}</p>
          <generic-button action variant="secondary" size="sm" (click)="service.reload()">
            {{ 'common.actions.retry' | t }}
          </generic-button>
        </generic-callout>
      } @else if (loading()) {
        <div aria-hidden="true" class="library-skeleton">
          <generic-skeleton variant="text" [lines]="2" />
          <generic-skeleton variant="text" [lines]="2" />
        </div>
      } @else if (profiles().length === 0) {
        <generic-empty-state
          [title]="'rubricAuthoring.library.emptyTitle' | t"
          [description]="'rubricAuthoring.library.empty' | t: { language: language() }"
        />
      } @else {
        @if (dirty()) {
          <p class="library-hint">{{ 'rubricAuthoring.library.applyBlocked' | t }}</p>
        }
        <ul
          class="profiles"
          role="list"
          [attr.aria-label]="'rubricAuthoring.library.listLabel' | t"
        >
          @for (profile of profiles(); track profile.evaluationProfileId) {
            <li>
              <generic-list-item [title]="profile.libraryName ?? ''" [meta]="weightsText(profile)">
                @if (isActive(profile)) {
                  <generic-badge trailing tone="primary" size="sm">
                    {{ 'rubricAuthoring.library.inUse' | t }}
                  </generic-badge>
                }
                <generic-button
                  trailing
                  variant="ghost"
                  size="sm"
                  [disabled]="!canApply(profile)"
                  [ariaLabel]="applyLabel(profile)"
                  (click)="askApply(profile)"
                >
                  {{
                    (applyingId() === profile.evaluationProfileId
                      ? 'rubricAuthoring.library.applying'
                      : 'rubricAuthoring.library.apply'
                    ) | t
                  }}
                </generic-button>
                <generic-button
                  trailing
                  variant="ghost"
                  size="sm"
                  [destructive]="true"
                  [disabled]="busy() || isActive(profile)"
                  [ariaLabel]="
                    'rubricAuthoring.library.deleteAria' | t: { name: profile.libraryName ?? '' }
                  "
                  [ariaDescribedBy]="isActive(profile) ? hintId(profile) : null"
                  (click)="askDelete(profile)"
                >
                  {{ 'common.actions.delete' | t }}
                </generic-button>
              </generic-list-item>
              @if (isActive(profile)) {
                <p class="row-hint" [id]="hintId(profile)">
                  {{ 'rubricAuthoring.library.deleteInUseHint' | t }}
                </p>
              }
            </li>
          }
        </ul>
      }

      <form class="save" novalidate (submit)="save($event)">
        <h3 class="save-title">{{ 'rubricAuthoring.library.saveTitle' | t }}</h3>
        @if (saveBlock(); as reason) {
          <p class="library-hint">{{ 'rubricAuthoring.library.block.' + reason | t }}</p>
        } @else {
          <div class="save-row">
            <generic-input
              [label]="'rubricAuthoring.library.nameLabel' | t"
              [hint]="'rubricAuthoring.library.nameHint' | t"
              [error]="nameError()"
              [required]="true"
              [maxlength]="nameMaxLength"
              [disabled]="busy()"
              [(value)]="name"
            />
            <generic-button type="submit" variant="primary" size="md" [disabled]="busy()">
              {{ (saving() ? 'common.actions.saving' : 'rubricAuthoring.library.save') | t }}
            </generic-button>
          </div>
        }
      </form>

      <!-- Always mounted and driven only by [open], so it closes and returns focus normally. -->
      <generic-confirm-modal
        [open]="deleteOpen()"
        [destructive]="true"
        [title]="'rubricAuthoring.library.deleteTitle' | t"
        [message]="deleteMessage()"
        [confirmLabel]="'rubricAuthoring.library.deleteConfirm' | t"
        [cancelLabel]="'common.actions.cancel' | t"
        (confirmed)="confirmDelete()"
        (cancelled)="cancelDelete()"
      />

      <!-- It replaces the rubric in force, but a profile can be applied again: not destructive. -->
      <generic-confirm-modal
        [open]="applyOpen()"
        [title]="'rubricAuthoring.library.applyConfirmTitle' | t"
        [message]="applyMessage()"
        [confirmLabel]="'rubricAuthoring.library.applyConfirm' | t"
        [cancelLabel]="'common.actions.cancel' | t"
        (confirmed)="confirmApply()"
        (cancelled)="cancelApply()"
      />
    </section>
  `,
  styleUrl: './rubric-library-panel.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RubricLibraryPanelComponent {
  readonly challengeId = input.required<string>();
  /** Language of the challenge: the backend only accepts library profiles of the same one. */
  readonly language = input.required<string>();
  /** The custom rubric on screen, or null while every weight is at 0; what "save" stores. */
  readonly candidate = input<RubricDocument | null>(null);
  /** The rubric on screen has unsaved edits: applying a profile would drop them. */
  readonly dirty = input(false);
  /** The editor's own validation rejects the draft (or Style weighs with no criterion). */
  readonly rubricInvalid = input(false);
  /** A profile was applied to the challenge; the container reads the rubric again. */
  readonly applied = output<void>();

  readonly service = inject(RubricLibraryService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);
  private readonly injector = inject(Injector);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  readonly nameMaxLength = LIBRARY_PROFILE_NAME_MAX_LENGTH;
  readonly name = signal('');
  readonly saving = signal(false);
  readonly applyingId = signal<string | null>(null);
  readonly deletingId = signal<string | null>(null);
  readonly deleteTarget = signal<EvaluationRubricResponse | null>(null);
  readonly deleteOpen = signal(false);
  readonly applyTarget = signal<EvaluationRubricResponse | null>(null);
  readonly applyOpen = signal(false);
  readonly notice = signal<LibraryNotice | null>(null);
  /** The name field shows its problems once the professor tried to save, not while typing the first letter. */
  private readonly nameTouched = signal(false);

  /** Every action waits for the one in flight. */
  readonly busy = computed(
    () => this.saving() || this.applyingId() !== null || this.deletingId() !== null,
  );
  readonly loadFailed = computed(() => !!this.service.profiles.error());
  readonly loading = computed(
    () => !this.service.profiles.hasValue() && !this.service.profiles.error(),
  );
  private readonly allProfiles = computed<readonly EvaluationRubricResponse[]>(() =>
    this.service.profiles.hasValue() ? (this.service.profiles.value() ?? []) : [],
  );
  /** Profiles the challenge can use: the same language as the challenge. */
  readonly profiles = computed(() =>
    this.allProfiles().filter(
      profile => profile.language.toUpperCase() === this.language().toUpperCase(),
    ),
  );
  /** Id of the rubric in force, which is a library profile when it is in the list. */
  readonly activeId = computed(() =>
    this.service.current.hasValue() ? this.service.current.value()?.evaluationProfileId : undefined,
  );

  /** Why the rubric on screen cannot be saved as a profile, if it cannot. */
  readonly saveBlock = computed<'criteria' | 'incomplete' | 'invalid' | null>(
    () => libraryBlockReason(this.candidate()) ?? (this.rubricInvalid() ? 'invalid' : null),
  );

  private readonly title = viewChild<ElementRef<HTMLElement>>('title');

  readonly nameError = computed(() => {
    this.i18n.lang();
    if (!this.nameTouched()) return '';
    const key = this.nameProblem(this.name());
    return key ? this.i18n.t(`rubricAuthoring.library.name.${key}`) : '';
  });

  readonly deleteMessage = computed(() => {
    this.i18n.lang();
    return this.i18n.t('rubricAuthoring.library.deleteMessage', {
      name: this.deleteTarget()?.libraryName ?? '',
    });
  });

  readonly applyMessage = computed(() => {
    this.i18n.lang();
    return this.i18n.t('rubricAuthoring.library.applyConfirmMessage', {
      name: this.applyTarget()?.libraryName ?? '',
    });
  });

  constructor() {
    effect(() => this.service.select(this.challengeId()));
    this.destroyRef.onDestroy(() => this.service.select(undefined));
  }

  /** @returns a one-line summary of the four weights of a profile */
  weightsText(profile: EvaluationRubricResponse): string {
    this.i18n.lang();
    const { correctness, performance, complexity, style } = profile.weights;
    return this.i18n.t('rubricAuthoring.library.weights', {
      correctness,
      performance,
      complexity,
      style,
    });
  }

  isActive(profile: EvaluationRubricResponse): boolean {
    return profile.evaluationProfileId === this.activeId();
  }

  hintId(profile: EvaluationRubricResponse): string {
    return 'rubric-library-hint-' + profile.evaluationProfileId;
  }

  /** The accessible name starts with the visible label, followed by the profile it acts on. */
  applyLabel(profile: EvaluationRubricResponse): string {
    this.i18n.lang();
    const key = this.applyingId() === profile.evaluationProfileId ? 'applyingAria' : 'applyAria';
    return this.i18n.t('rubricAuthoring.library.' + key, { name: profile.libraryName ?? '' });
  }

  canApply(profile: EvaluationRubricResponse): boolean {
    return !this.busy() && !this.dirty() && !this.isActive(profile);
  }

  /** Saves the custom rubric on screen under the typed name; it does not select it. */
  save(event: Event): void {
    event.preventDefault();
    this.nameTouched.set(true);
    const name = this.name().trim();
    if (this.busy()) return;
    if (this.nameProblem(name)) {
      // The name is the only field: put the focus on it so the error is read.
      afterNextRender(
        () => this.host.nativeElement.querySelector<HTMLElement>('[aria-invalid="true"]')?.focus(),
        { injector: this.injector },
      );
      return;
    }
    const request = libraryRequestFromDocument(name, this.candidate());
    if (typeof request === 'string') return;
    this.notice.set(null);
    this.saving.set(true);
    this.service
      .save(request)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: saved => {
          this.saving.set(false);
          this.name.set('');
          this.nameTouched.set(false);
          this.toast.success(
            this.i18n.t('rubricAuthoring.library.saved', { name: saved.libraryName ?? name }),
          );
        },
        error: (failure: unknown) => {
          this.saving.set(false);
          const invalid = failure instanceof LibraryWriteError && failure.status === 400;
          // A taken name may come from a list that went stale: read the library again.
          if (invalid) this.service.reload();
          this.fail(invalid ? 'saveInvalid' : 'saveError');
        },
      });
  }

  /** Asks before the profile replaces the rubric in force. */
  askApply(profile: EvaluationRubricResponse): void {
    if (!this.canApply(profile)) return;
    this.applyTarget.set(profile);
    this.applyOpen.set(true);
  }

  cancelApply(): void {
    this.applyOpen.set(false);
    this.applyTarget.set(null);
  }

  confirmApply(): void {
    const profile = this.applyTarget();
    this.applyOpen.set(false);
    this.applyTarget.set(null);
    if (profile) this.apply(profile);
  }

  /** Makes the profile the rubric of this challenge. */
  apply(profile: EvaluationRubricResponse): void {
    if (!this.canApply(profile)) return;
    this.notice.set(null);
    this.applyingId.set(profile.evaluationProfileId);
    this.service
      .apply(profile.evaluationProfileId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.applyingId.set(null);
          this.focusTitle();
          const name = profile.libraryName ?? '';
          if (this.dirty()) {
            // The professor edited while the request ran: never reset the editor over those edits.
            this.fail('appliedKeptEdits', { name }, 'warning');
            return;
          }
          this.toast.success(this.i18n.t('rubricAuthoring.library.applied', { name }));
          this.applied.emit();
        },
        error: (failure: unknown) => {
          this.applyingId.set(null);
          // The same 400 covers a retired, foreign or other-language profile: read the list again.
          const invalid = failure instanceof LibraryWriteError && failure.status === 400;
          if (invalid) this.service.reload();
          this.fail(invalid ? 'applyInvalid' : 'applyError');
        },
      });
  }

  askDelete(profile: EvaluationRubricResponse): void {
    if (this.busy()) return;
    this.deleteTarget.set(profile);
    this.deleteOpen.set(true);
  }

  cancelDelete(): void {
    this.deleteOpen.set(false);
    this.deleteTarget.set(null);
  }

  confirmDelete(): void {
    const profile = this.deleteTarget();
    this.deleteOpen.set(false);
    this.deleteTarget.set(null);
    if (!profile) return;
    this.notice.set(null);
    this.deletingId.set(profile.evaluationProfileId);
    this.service
      .retire(profile.evaluationProfileId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.deletingId.set(null);
          this.focusTitle();
          this.toast.success(
            this.i18n.t('rubricAuthoring.library.deleted', { name: profile.libraryName ?? '' }),
          );
        },
        error: (failure: unknown) => {
          this.deletingId.set(null);
          this.focusTitle();
          this.deleteFailed(profile, failure);
        },
      });
  }

  /** The row that held the focus is gone or locked: the section title is the stable target. */
  private focusTitle(): void {
    afterNextRender(() => this.title()?.nativeElement.focus(), { injector: this.injector });
  }

  private deleteFailed(profile: EvaluationRubricResponse, failure: unknown): void {
    const status = failure instanceof LibraryWriteError ? failure.status : undefined;
    const name = profile.libraryName ?? '';
    if (status === 409) {
      // A challenge still selects it: the professor must pick another rubric there first.
      this.fail('deleteInUse', { name });
      return;
    }
    if (status === 404) {
      // Already gone (or never theirs): the list is stale.
      this.service.reload();
      this.fail('deleteMissing', { name }, 'warning');
      return;
    }
    this.fail('deleteError', { name });
  }

  private fail(
    key: string,
    params: Record<string, string> = {},
    tone: LibraryNotice['tone'] = 'danger',
  ): void {
    this.i18n.lang();
    this.notice.set({ tone, text: this.i18n.t(`rubricAuthoring.library.${key}`, params) });
  }

  /** @returns the key of the first problem of the name, or null when it can be saved */
  private nameProblem(value: string): 'required' | 'tooLong' | 'duplicate' | null {
    const name = value.trim();
    if (name.length === 0) return 'required';
    if (name.length > LIBRARY_PROFILE_NAME_MAX_LENGTH) return 'tooLong';
    const taken = this.allProfiles().some(
      profile => profile.libraryName?.trim().toLowerCase() === name.toLowerCase(),
    );
    return taken ? 'duplicate' : null;
  }
}
