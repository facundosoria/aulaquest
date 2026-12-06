import { CdkDragHandle } from '@angular/cdk/drag-drop';
import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  output,
  signal,
} from '@angular/core';

import {
  type ButtonVariant,
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCard,
  GenericConfirmModal,
  GenericDrawer,
  GenericIcon,
  GenericPopover,
  GenericSelect,
  type GenericSelectOption,
  GenericSkeleton,
  GenericStatusIcon,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import type { HelpTopic } from '../../../../../../core/ui/help-hint/help-hint.models';
import { ProviderTestState } from '../../../09-llm-providers/ui/llm-provider-card/llm-provider-card.component';
import { LLM_MODELS_HELP_TOPICS } from '../../help-topics';
import {
  FunctionDraft,
  MAX_CHAT_MODERATION_BACKUPS,
  ModelChoice,
  sameDraft,
} from '../../data-access/function-models.models';

/**
 * "Moderador del chat": the classifier that reviews the chat between people.
 * Card displays summary information and opens a GenericDrawer on click to configure models.
 */
@Component({
  selector: 'app-chat-moderation-card',
  imports: [
    CdkDragHandle,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCard,
    GenericConfirmModal,
    GenericDrawer,
    GenericIcon,
    GenericPopover,
    GenericSelect,
    GenericSkeleton,
    GenericStatusIcon,
    NgTemplateOutlet,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './chat-moderation-card.component.html',
  styleUrl: './chat-moderation-card.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChatModerationCardComponent {
  private readonly i18n = inject(I18nPort);

  /** The assignment is still loading. */
  readonly loading = input(false);
  /** The assignment could not be read (not because there is none): the selectors stay hidden. */
  readonly failed = input(false);
  /** Every model of the platform; the card keeps the moderation classifiers. */
  readonly choices = input<readonly ModelChoice[]>([]);
  /** What is assigned today: the principal and, at most, one backup. */
  readonly saved = input<FunctionDraft>({ principal: null, backups: [] });
  readonly busy = input(false);
  /** "Probar" results by selector value, from the panel. */
  readonly tests = input<Readonly<Record<string, ProviderTestState>>>({});
  /** Cards or list: in a list the card is one row. */
  readonly layout = input<'card' | 'row'>('card');
  /** Whether the card shows its drag handle (the panel lets the person reorder the cards). */
  readonly sortable = input(false);
  /** The handle was used with the keyboard: the panel moves the card one place. */
  readonly moveRequested = output<-1 | 1>();

  readonly saveRequested = output<FunctionDraft>();
  readonly testRequested = output<string>();
  /** The keys the person can ask for the classifiers they offer but have not registered. */
  /** "Reintentar" after the assignment failed to load. */
  readonly retry = output<void>();

  readonly drawerOpen = signal(false);
  /** The "discard the unsaved changes?" question is open. */
  readonly confirmingDiscard = signal(false);
  readonly helpOpen = signal(false);
  readonly saving = signal(false);

  readonly maxBackups = MAX_CHAT_MODERATION_BACKUPS;

  readonly name = computed(() => this.i18n.t('admin.llm.chatModeration.name'));
  readonly description = computed(() => this.i18n.t('admin.llm.chatModeration.description'));

  readonly helpTopic = computed<HelpTopic>(() => LLM_MODELS_HELP_TOPICS.chatModeration);

  readonly principalModelInfo = computed(() => {
    const ref = this.draft().principal;
    if (!ref) {
      return null;
    }
    const choice = this.choices().find(c => c.ref === ref);
    if (choice) {
      return { provider: choice.providerName, model: choice.modelId };
    }
    const [provider, model] = ref.split('|');
    return { provider: provider ?? '', model: model ?? ref };
  });

  readonly backupCount = computed(() => {
    return this.draft().backups.filter((b): b is string => !!b).length;
  });

  /** `saved` by value: a new object with the same models must not reset the draft. */
  private readonly savedValue = computed(() => this.saved(), { equal: sameDraft });
  readonly draft = linkedSignal<FunctionDraft>(() => this.savedValue());
  readonly principal = computed(() => this.draft().principal);
  readonly backup = computed(() => this.draft().backups[0] ?? null);
  /** Whether an assignment is saved; without one the llm-service configuration rules. */
  readonly assigned = computed(() => !!this.savedValue().principal);
  readonly dirty = computed(() => !sameDraft(this.draft(), this.savedValue()));
  readonly sameModel = computed(() => !!this.principal() && this.principal() === this.backup());
  readonly hasEmptyBackup = computed(() => this.draft().backups.some(backup => !backup));
  /** Like the function cards: "Activo", or "Sin guardar" while the selectors have changes. */
  readonly status = computed<{ tone: 'success' | 'primary'; text: string }>(() =>
    this.dirty()
      ? { tone: 'primary', text: this.i18n.t('admin.llm.functions.unsaved') }
      : { tone: 'success', text: this.i18n.t('admin.llm.functions.active') },
  );
  readonly canSave = computed(
    () =>
      this.dirty() &&
      !this.loading() &&
      !this.busy() &&
      !this.saving() &&
      !!this.principal() &&
      !this.sameModel() &&
      !this.hasEmptyBackup(),
  );

  private readonly classifiers = computed(() =>
    this.choices().filter(choice => choice.kind === 'moderation'),
  );
  readonly hasClassifiers = computed(() => this.classifiers().length > 0);
  readonly principalOptions = computed(() => this.optionsFor(this.principal()));
  readonly backupOptions = computed(() => this.optionsFor(this.backup()));

  readonly principalDisplayLabel = computed(() => {
    const ref = this.draft().principal;
    if (!ref) {
      return this.i18n.t('admin.llm.functions.noModelAssigned');
    }
    const choice = this.choices().find(c => c.ref === ref);
    return choice ? `${choice.providerName} · ${choice.modelId}` : ref;
  });

  readonly backupDisplayLabel = computed(() => {
    const ref = this.draft().backups[0];
    if (!ref) {
      return this.i18n.t('admin.llm.functions.noBackupAssigned');
    }
    const choice = this.choices().find(c => c.ref === ref);
    return choice ? `${choice.providerName} · ${choice.modelId}` : ref;
  });

  constructor() {
    effect(() => {
      const saved = this.savedValue();
      if (this.saving() && sameDraft(this.draft(), saved)) {
        this.saving.set(false);
        this.drawerOpen.set(false);
      }
    });

    effect(() => {
      if (this.saving() && !this.busy() && this.dirty()) {
        this.saving.set(false);
      }
    });
  }

  /**
   * @param ref selector value
   * @returns the connection test of its model, if one was run
   */
  testOf(ref: string | null): ProviderTestState | null {
    return ref ? (this.tests()[ref] ?? null) : null;
  }

  /**
   * @param result a finished test
   * @returns its badge text
   */
  testText(result: ProviderTestState): string {
    if (result.status === 'ok') {
      return this.i18n.t('admin.llm.common.testOk', { ms: result.latencyMs });
    }
    return result.status === 'error' ? result.message : '';
  }

  testButtonVariant(ref: string | null): ButtonVariant {
    const result = this.testOf(ref);
    if (!result) {
      return 'secondary';
    }
    if (result.status === 'ok') {
      return 'success';
    }
    if (result.status === 'error') {
      return 'danger';
    }
    return 'secondary';
  }

  /** @param ref picked model, or empty */
  pickPrincipal(ref: string): void {
    this.draft.update(draft => ({ ...draft, principal: ref || null }));
  }

  /** @param ref picked model, or empty to go without a backup */
  pickBackup(ref: string): void {
    this.draft.update(draft => ({ ...draft, backups: ref ? [ref] : [] }));
  }

  /**
   * Keyboard alternative to dragging a card.
   *
   * @param event the arrow key
   * @param offset -1 to move the card earlier, 1 later
   */
  onMoveKey(event: Event, offset: -1 | 1): void {
    event.preventDefault();
    this.moveRequested.emit(offset);
  }

  addBackup(): void {
    this.draft.update(draft =>
      draft.backups.length >= MAX_CHAT_MODERATION_BACKUPS
        ? draft
        : { ...draft, backups: [...draft.backups, null] },
    );
  }

  removeBackup(): void {
    this.draft.update(draft => ({ ...draft, backups: [] }));
  }

  openDrawer(): void {
    this.drawerOpen.set(true);
  }

  /**
   * The drawer's X, Esc and backdrop, and "Descartar": closes it, or asks first when it holds
   * changes that were not saved, so they are never dropped without a word.
   */
  requestClose(): void {
    if (!this.busy() && !this.saving() && this.dirty()) {
      // The kit drawer closes itself on X, Esc and the backdrop: it stays for the question.
      this.drawerOpen.set(true);
      this.confirmingDiscard.set(true);
      return;
    }
    this.closeDrawer();
  }

  /** "Descartar" in the question: the changes go and the drawer closes. */
  confirmDiscard(): void {
    this.confirmingDiscard.set(false);
    this.closeDrawer();
  }

  /** Back to the drawer, with the changes kept. */
  keepEditing(): void {
    this.confirmingDiscard.set(false);
  }

  closeDrawer(): void {
    if (!this.busy() && !this.saving()) {
      this.discard();
    }
    this.drawerOpen.set(false);
  }

  discard(): void {
    this.draft.set(this.savedValue());
  }

  save(): void {
    if (this.canSave()) {
      this.saving.set(true);
      this.saveRequested.emit({
        principal: this.principal(),
        backups: this.draft().backups.slice(0, MAX_CHAT_MODERATION_BACKUPS),
      });
    }
  }

  /**
   * The classifiers recommended for the chat moderation go first, with a badge. The picked row
   * already carries the listbox check, so it gets no badge: it would sit out of line.
   *
   * @param picked what the selector has now
   * @returns the options of one selector
   */
  private optionsFor(picked: string | null): GenericSelectOption[] {
    const recommended = this.i18n.t('admin.llm.functions.recommended');
    const fits = (choice: ModelChoice): boolean =>
      choice.recommendedFor.includes('SOCIAL_MODERATION');
    return [...this.classifiers()]
      .sort((a, b) => Number(fits(b)) - Number(fits(a)))
      .map(choice => {
        return {
          value: choice.ref,
          label: `${choice.providerName} · ${choice.modelId}`,
          disabled: false,
          // A text badge with its own accessible name, not only a color or the star.
          ...(fits(choice) && choice.ref !== picked
            ? {
                badge: {
                  label: `☆ ${recommended}`,
                  tone: 'primary' as const,
                  ariaLabel: recommended,
                },
              }
            : {}),
        };
      });
  }
}
