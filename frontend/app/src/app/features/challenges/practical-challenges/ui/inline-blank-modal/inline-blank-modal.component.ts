import {
  ChangeDetectionStrategy,
  Component,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';

import { GenericButton, GenericIcon, GenericInput, GenericModal } from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../../core/i18n';

import { InlineBlankKind } from '../../data-access/inline-attempt.models';
import { BlankSettings, cleanAlternatives } from '../../data-access/inline-workbench';

let nextBlankModalId = 0;

/**
 * Configuration of one blank of a code completion, only for the professor: its correct answer and
 * the list of wrong options the student picks from, or of other answers accepted when the student
 * writes. They are added one at a time, with Enter or «Agregar». A save is refused, with the reason
 * on its field, when the correct answer is empty or an options blank has no wrong option. Removing
 * the blank asks first, in the same dialog, and puts its correct answer back in the code. Each
 * opening starts from the saved values. The dialog also says how the student answers the blanks,
 * only to read: it is one setting for the whole challenge, changed in the side column.
 */
@Component({
  selector: 'app-inline-blank-modal',
  imports: [GenericButton, GenericIcon, GenericInput, GenericModal, OverlayFocusDirective, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <generic-modal
      [size]="confirmingRemoval() ? 'sm' : 'lg'"
      [open]="open()"
      [title]="
        (confirmingRemoval()
          ? 'inlineWorkbench.blankModal.removeTitle'
          : 'inlineWorkbench.blankModal.title'
        ) | t: { n: number() }
      "
      [subtitle]="'inlineWorkbench.blankModal.subtitle' | t: { line: line() }"
      [closeLabel]="'common.actions.close' | t"
      (closed)="close()"
    >
      <!-- One root per branch, so the footer of each branch is projected into the footer slot. -->
      @if (confirmingRemoval()) {
        <p class="message">{{ 'inlineWorkbench.blankModal.removeMessage' | t }}</p>
      } @else {
        <!-- Two columns: what is typed on the left, the alternatives added so far on the right. -->
        <div class="fields">
          <div class="form">
            <!-- How the challenge is answered decides what this dialog asks for. Only to read: it is one setting for every blank. -->
            <div class="mode">
              <p class="mode-summary">
                <span class="mode-label">{{ 'inlineWorkbench.blankModal.modeTitle' | t }}</span>
                <strong>{{ modeLabel() }}</strong>
              </p>
              <p class="mode-help">{{ modeHelp() }}</p>
              <p class="mode-scope">{{ 'inlineWorkbench.blankModal.modeScope' | t }}</p>
            </div>
            <generic-input
              #correctField
              autocomplete="off"
              [label]="'inlineWorkbench.blankModal.correct' | t"
              [hint]="'inlineWorkbench.blankModal.correctHint' | t"
              [required]="true"
              [value]="correctDraft()"
              [error]="correctError()"
              (valueChange)="correctDraft.set($event); correctError.set('')"
            />
            <!--
              One alternative at a time: Enter or the button adds it to the list beside the form.
              TODO(ui-kit#512): GenericTagInput once it can commit only on Enter (code has commas).
              The label sits above the row, so the kit field keeps its own error (aria-invalid) and
              its box still lines up with the button.
            -->
            <div class="alternatives">
              <label
                class="entry-label"
                [class.entry-label-required]="entryRequired()"
                [for]="entryField.inputId"
              >
                {{ alternativesLabel() }}
              </label>
              <div class="entry-row">
                <!-- ui-review: named by the <label for> above the row, which points at its inputId. -->
                <generic-input
                  #entryField
                  autocomplete="off"
                  [required]="entryRequired()"
                  [error]="alternativesError()"
                  [ariaDescribedBy]="entryHintId"
                  [value]="entryDraft()"
                  (valueChange)="entryDraft.set($event); alternativesError.set('')"
                  (keydown.enter)="addAlternative($event)"
                />
                <generic-button variant="secondary" (click)="addAlternative()">
                  {{ 'inlineWorkbench.blankModal.add' | t }}
                </generic-button>
              </div>
              <p class="entry-hint" [id]="entryHintId">
                {{
                  (mode() === 'FREE_TEXT'
                    ? 'inlineWorkbench.blankModal.acceptedHint'
                    : 'inlineWorkbench.blankModal.wrongHint'
                  ) | t
                }}
              </p>
              <p class="tpi-sr-only" aria-live="polite">{{ announcement() }}</p>
            </div>
          </div>
          <section class="answers" [attr.aria-labelledby]="listTitleId">
            <p class="answers-title" [id]="listTitleId">
              {{ alternativesLabel() }}
              <span class="answers-count">{{ alternativesList().length }}</span>
            </p>
            @if (alternativesList().length === 0) {
              <p class="answers-empty">{{ 'inlineWorkbench.blankModal.listEmpty' | t }}</p>
            } @else {
              <ul class="entries" [attr.aria-labelledby]="listTitleId">
                <!-- TODO(ui-kit#512): the removable tags of GenericTagInput. -->
                @for (item of alternativesList(); track item) {
                  <li class="entry">
                    <code class="entry-text">{{ item }}</code>
                    <!-- quiet: no frame of its own, so it does not draw a second box inside the tag. -->
                    <generic-button
                      variant="quiet"
                      size="sm"
                      iconOnly
                      [ariaLabel]="'inlineWorkbench.blankModal.removeEntry' | t: { text: item }"
                      (click)="removeAlternative(item)"
                    >
                      <generic-icon name="close" [size]="14" />
                    </generic-button>
                  </li>
                }
              </ul>
            }
          </section>
        </div>
      }
      @if (confirmingRemoval()) {
        <div footer class="actions">
          <generic-button #keepButton variant="ghost" (click)="confirmingRemoval.set(false)">
            {{ 'common.actions.cancel' | t }}
          </generic-button>
          <generic-button variant="danger" (click)="removed.emit()">
            {{ 'inlineWorkbench.blankModal.removeConfirm' | t }}
          </generic-button>
        </div>
      } @else {
        <div footer class="actions">
          <generic-button class="remove" variant="ghost" destructive (click)="askRemoval()">
            {{ 'inlineWorkbench.blankModal.remove' | t }}
          </generic-button>
          <generic-button variant="ghost" (click)="close()">
            {{ 'common.actions.cancel' | t }}
          </generic-button>
          <generic-button variant="primary" (click)="save()">
            {{ 'common.actions.save' | t }}
          </generic-button>
        </div>
      }
    </generic-modal>
  `,
  styleUrl: './inline-blank-modal.component.css',
})
export class InlineBlankModalComponent {
  /** Whether the dialog is open. */
  readonly open = input(false);
  /** Number of the blank in the code. */
  readonly number = input(0);
  /** Line of the code where the blank sits. */
  readonly line = input(0);
  /** How the student answers the blanks of the challenge. */
  readonly mode = input<InlineBlankKind>('OPTIONS');
  /** The correct answer saved. */
  readonly correct = input('');
  /** The wrong options or accepted answers saved. */
  readonly alternatives = input<readonly string[]>([]);
  /** Emits the configuration to apply. */
  readonly saved = output<BlankSettings>();
  /** Emits when the professor confirmed the removal of the blank. */
  readonly removed = output<void>();
  /** Emits when the dialog closes without changes. */
  readonly closed = output<void>();

  readonly confirmingRemoval = signal(false);
  readonly correctError = signal('');
  readonly alternativesError = signal('');
  /** The correct answer as it is typed. */
  readonly correctDraft = signal('');
  /** The alternatives added so far. */
  readonly alternativesList = signal<readonly string[]>([]);
  /** The alternative being typed, not added yet. */
  readonly entryDraft = signal('');
  /** What was just added or removed, for screen readers. */
  readonly announcement = signal('');
  readonly entryHintId = `inline-blank-entry-hint-${nextBlankModalId}`;
  readonly listTitleId = `inline-blank-list-title-${nextBlankModalId++}`;
  /** An options blank needs at least one wrong option, so the field is required until it has one. */
  readonly entryRequired = computed(
    () => this.mode() === 'OPTIONS' && this.alternativesList().length === 0,
  );

  private readonly i18n = inject(I18nPort);
  private readonly injector = inject(Injector);
  private readonly correctField = viewChild<GenericInput>('correctField');
  private readonly entryField = viewChild<GenericInput>('entryField');
  private readonly keepButton = viewChild<GenericButton>('keepButton');

  readonly modeLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      this.mode() === 'FREE_TEXT'
        ? 'inlineWorkbench.blankModal.modeWritten'
        : 'inlineWorkbench.blankModal.modeOptions',
    );
  });

  /** What the student does on each blank and how it is marked right, for the current way. */
  readonly modeHelp = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      this.mode() === 'FREE_TEXT'
        ? 'inlineWorkbench.blankModal.modeWrittenHelp'
        : 'inlineWorkbench.blankModal.modeOptionsHelp',
    );
  });

  /** Name of the list of alternatives, which depends on how the student answers. */
  readonly alternativesLabel = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      this.mode() === 'FREE_TEXT'
        ? 'inlineWorkbench.blankModal.accepted'
        : 'inlineWorkbench.blankModal.wrong',
    );
  });

  constructor() {
    // Each opening starts from what is saved, forgetting what a closed opening left typed. Only
    // the opening resets it: inputs that change while it is open do not wipe what was added.
    effect(() => {
      if (!this.open()) return;
      untracked(() => {
        this.correctDraft.set(this.correct());
        // Without repeats, which an older challenge may carry and the list cannot show twice.
        this.alternativesList.set(
          [...new Set(this.alternatives().map(text => text.trim()))].filter(Boolean),
        );
        this.entryDraft.set('');
        this.announcement.set('');
        this.confirmingRemoval.set(false);
        this.correctError.set('');
        this.alternativesError.set('');
      });
    });
  }

  /**
   * Adds the alternative being typed to the list and leaves the field ready for the next one. A
   * repeated one, or the correct answer itself, is refused with the reason under the field.
   * @param event the Enter key, when that is what asked for it
   */
  addAlternative(event?: Event): void {
    event?.preventDefault();
    const text = this.entryDraft().trim();
    if (text === '') {
      this.entryField()?.focus();
      return;
    }
    const refusal =
      text === this.correctDraft().trim()
        ? 'inlineWorkbench.blankModal.entrySameAsCorrect'
        : this.alternativesList().includes(text)
          ? 'inlineWorkbench.blankModal.entryRepeated'
          : null;
    if (refusal) {
      this.alternativesError.set(this.i18n.t(refusal));
    } else {
      this.alternativesList.update(list => [...list, text]);
      this.entryDraft.set('');
      this.alternativesError.set('');
      this.announcement.set(this.i18n.t('inlineWorkbench.blankModal.entryAdded', { text }));
    }
    this.entryField()?.focus();
  }

  /**
   * Takes an alternative out of the list; the focus goes to the field, since its button is gone.
   * @param text the alternative
   */
  removeAlternative(text: string): void {
    this.alternativesList.update(list => list.filter(item => item !== text));
    this.announcement.set(this.i18n.t('inlineWorkbench.blankModal.entryRemoved', { text }));
    this.entryField()?.focus();
  }

  /** Applies the configuration, or says on its field what keeps it from being saved. */
  save(): void {
    const correct = this.correctDraft().trim();
    // What is typed and not added yet counts too: forgetting the last Enter does not lose it.
    const alternatives = cleanAlternatives(
      [...this.alternativesList(), this.entryDraft()],
      correct,
    );
    this.correctError.set(
      correct === '' ? this.i18n.t('inlineWorkbench.blankModal.correctRequired') : '',
    );
    this.alternativesError.set(
      this.mode() === 'OPTIONS' && alternatives.length === 0
        ? this.i18n.t('inlineWorkbench.blankModal.wrongRequired')
        : '',
    );
    if (this.correctError()) {
      this.correctField()?.focus();
      return;
    }
    if (this.alternativesError()) {
      this.entryField()?.focus();
      return;
    }
    this.saved.emit({ correct, alternatives });
  }

  /** Asks to confirm the removal in the same dialog and moves the focus to staying. */
  askRemoval(): void {
    this.confirmingRemoval.set(true);
    afterNextRender(() => this.keepButton()?.focus(), { injector: this.injector });
  }

  /** Closes without changes, forgetting a pending removal or field errors. */
  close(): void {
    this.confirmingRemoval.set(false);
    this.correctError.set('');
    this.alternativesError.set('');
    this.closed.emit();
  }
}
