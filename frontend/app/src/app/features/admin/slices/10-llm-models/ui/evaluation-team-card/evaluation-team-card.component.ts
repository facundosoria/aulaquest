import { CdkDragHandle } from '@angular/cdk/drag-drop';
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
import { RouterLink } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCard,
  GenericConfirmModal,
  GenericDrawer,
  GenericPopover,
  GenericSelect,
  GenericSelectOption,
  GenericSkeleton,
  GenericStatusIcon,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { ProviderCard } from '../../../09-llm-providers/data-access/llm-provider.models';
import {
  AssignableEvaluationTeamFunction,
  EvaluationTeamMember,
  TeamChangeImpact,
  changeImpactOf,
  sameModelFamily,
} from '../../data-access/evaluation-team.models';
import { ModelChoice } from '../../data-access/function-models.models';

/** Local ONNX embeddings only run inside llm-service: they never grade. */
const LOCAL_EMBEDDINGS = 'onnx-local';

/** What an administrator has picked for this team member and not saved yet. */
export interface EvaluationTeamDraft {
  readonly credentialId: string | null;
  readonly deploymentId: string | null;
}

/** Selection emitted when the user confirms saving a team member assignment. */
export interface EvaluationTeamSelection {
  readonly credentialId: string;
  readonly deploymentId: string;
}

function sameTeamDraft(a: EvaluationTeamDraft, b: EvaluationTeamDraft): boolean {
  return a.credentialId === b.credentialId && a.deploymentId === b.deploymentId;
}

/**
 * One card of the evaluation and calibration team (second evaluator / Model B, arbiter or
 * calibration copilot) inside the main models grid. Shows the current provider, model, limits
 * status and same-family warning at a glance, and opens a side drawer to pick a credential and
 * model.
 */
@Component({
  selector: 'app-evaluation-team-card',
  imports: [
    CdkDragHandle,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCard,
    GenericConfirmModal,
    GenericDrawer,
    GenericPopover,
    GenericSelect,
    GenericSkeleton,
    GenericStatusIcon,
    OverlayFocusDirective,
    RouterLink,
    TPipe,
  ],
  templateUrl: './evaluation-team-card.component.html',
  styleUrl: './evaluation-team-card.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EvaluationTeamCardComponent {
  private readonly i18n = inject(I18nPort);

  /** Which team role this card configures. */
  readonly fn = input.required<AssignableEvaluationTeamFunction>();
  /** Current assignment returned by `GET /llm/model-assignments/evaluation-team`. */
  readonly member = input<EvaluationTeamMember | undefined>(undefined);
  /** Model id of the main evaluator, used to warn when Model B shares its family. */
  readonly principalModel = input<string | null>(null);
  /** Whether llm-service already reported a same-family warning for the saved Model B. */
  readonly sameFamilySavedWarning = input(false);
  /** Platform provider cards available for chat models. */
  readonly cards = input<readonly ProviderCard[]>([]);
  /** Registered and discovered models offered by the host panel. */
  readonly choices = input<readonly ModelChoice[]>([]);
  readonly loading = input(false);
  readonly failed = input(false);
  readonly busy = input(false);
  readonly canWrite = input(true);
  /** Cards or list: in a list the card is one row. */
  readonly layout = input<'card' | 'row'>('card');
  /** Whether the card shows its drag handle (the panel lets the person reorder the cards). */
  readonly sortable = input(false);

  readonly saveRequested = output<EvaluationTeamSelection>();
  readonly retry = output<void>();
  readonly moveRequested = output<-1 | 1>();

  readonly drawerOpen = signal(false);
  readonly helpOpen = signal(false);
  readonly confirmOpen = signal(false);
  readonly confirmingDiscard = signal(false);
  readonly saving = signal(false);

  readonly name = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`admin.llm.team.members.${this.fn()}.name`);
  });

  readonly role = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`admin.llm.team.members.${this.fn()}.role`);
  });

  readonly impact = computed<TeamChangeImpact>(() => changeImpactOf(this.fn()));

  /** Saved draft by value so a reload with identical values does not discard an open edit. */
  private readonly savedDraft = computed<EvaluationTeamDraft>(
    () => ({
      credentialId: this.member()?.credentialId ?? null,
      deploymentId: this.member()?.modelDeploymentId ?? null,
    }),
    { equal: sameTeamDraft },
  );

  readonly draft = linkedSignal<EvaluationTeamDraft>(() => this.savedDraft());

  /** Credentials with registered or discovered chat models. */
  private readonly chatCards = computed<readonly ProviderCard[]>(() =>
    this.cards().filter(
      card =>
        card.providerKey !== LOCAL_EMBEDDINGS &&
        (card.models.some(model => model.kind === 'chat') ||
          (card.state === 'ACTIVE' && this.modelsFor(card.id).length > 0)),
    ),
  );

  private readonly selectedCard = computed(() =>
    this.chatCards().find(item => item.id === this.draft().credentialId),
  );

  private readonly selectedChoice = computed(() =>
    this.choiceOf(this.draft().credentialId, this.draft().deploymentId),
  );

  private readonly selectedRegisteredModel = computed(() =>
    this.selectedCard()?.models.find(model => model.id === this.draft().deploymentId),
  );

  private readonly keepsSaved = computed(() => {
    const saved = this.member();
    return !!saved && this.draft().deploymentId === saved.modelDeploymentId;
  });

  readonly credentialId = computed(() => this.draft().credentialId ?? '');
  readonly deploymentId = computed(() => this.draft().deploymentId ?? '');
  readonly dirty = computed(() => this.draft().deploymentId !== this.savedDraft().deploymentId);

  readonly credentialOptions = computed<GenericSelectOption[]>(() => {
    const draft = this.draft();
    const savedName = this.member()?.credentialName ?? null;
    const options = this.chatCards().map(card => ({ value: card.id, label: card.displayName }));
    if (draft.credentialId && savedName && !options.some(o => o.value === draft.credentialId)) {
      options.unshift({ value: draft.credentialId, label: savedName });
    }
    return options;
  });

  readonly modelOptions = computed<GenericSelectOption[]>(() =>
    this.buildModelOptions(this.selectedCard(), this.draft(), this.member()),
  );

  readonly credentialWithoutModels = computed(
    () => !!this.draft().credentialId && !!this.selectedCard() && this.modelOptions().length === 0,
  );

  readonly modelName = computed(() => {
    const saved = this.member();
    return (
      this.selectedRegisteredModel()?.modelId ??
      this.selectedChoice()?.modelId ??
      (this.keepsSaved() ? (saved?.modelId ?? '') : '')
    );
  });

  readonly credentialName = computed(
    () => this.selectedCard()?.displayName ?? this.member()?.credentialName ?? '',
  );

  /** Null while no model is chosen. */
  readonly limitsLoaded = computed<boolean | null>(() => {
    const chosen = this.selectedRegisteredModel();
    if (chosen) {
      return !!chosen.limitsCertified;
    }
    if (this.keepsSaved()) {
      return this.member()?.modelDeploymentId ? !!this.member()?.limitsCertified : null;
    }
    return null;
  });

  readonly sameFamily = computed(() => {
    if (this.fn() !== 'evaluator_b') {
      return false;
    }
    if (this.keepsSaved()) {
      return this.sameFamilySavedWarning();
    }
    return sameModelFamily(this.principalModel(), this.modelName());
  });

  readonly canSave = computed(
    () =>
      this.canWrite() &&
      this.dirty() &&
      !!this.draft().credentialId &&
      !!this.draft().deploymentId &&
      !this.busy() &&
      !this.saving(),
  );

  constructor() {
    effect(() => {
      const saved = this.savedDraft();
      if (this.saving() && sameTeamDraft(this.draft(), saved)) {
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

  openDrawer(): void {
    this.drawerOpen.set(true);
  }

  /**
   * Picks a credential and selects its only chat model right away when there is just one.
   *
   * @param credentialId the credential picked
   */
  pickCredential(credentialId: string): void {
    const card = this.chatCards().find(item => item.id === credentialId);
    const models = card
      ? this.buildModelOptions(card, { credentialId, deploymentId: null }, undefined)
      : [];
    this.draft.set({
      credentialId: credentialId || null,
      deploymentId: models.length === 1 ? models[0].value : null,
    });
  }

  /**
   * Picks one of the credential's chat models.
   *
   * @param deploymentId the model deployment id or discovered ref
   */
  pickModel(deploymentId: string): void {
    this.draft.update(current => ({
      credentialId: current.credentialId,
      deploymentId: deploymentId || null,
    }));
  }

  /**
   * Saves the current draft; Model B and the arbiter ask for confirmation first because changing
   * them notifies teachers to recalibrate.
   */
  requestSave(): void {
    if (!this.canSave()) {
      return;
    }
    if (this.impact() === 'recalibrate') {
      this.confirmOpen.set(true);
      return;
    }
    this.emitSave();
  }

  confirmChange(): void {
    this.confirmOpen.set(false);
    this.emitSave();
  }

  requestClose(): void {
    if (this.dirty()) {
      this.drawerOpen.set(true);
      this.confirmingDiscard.set(true);
      return;
    }
    this.drawerOpen.set(false);
  }

  confirmDiscard(): void {
    this.draft.set(this.savedDraft());
    this.confirmingDiscard.set(false);
    this.drawerOpen.set(false);
  }

  keepEditing(): void {
    this.confirmingDiscard.set(false);
  }

  /**
   * Keyboard alternative to dragging a card.
   *
   * @param event the arrow key
   * @param offset -1 to move earlier, 1 to move later
   */
  onMoveKey(event: Event, offset: -1 | 1): void {
    event.preventDefault();
    this.moveRequested.emit(offset);
  }

  private emitSave(): void {
    const { credentialId, deploymentId } = this.draft();
    if (!credentialId || !deploymentId || !this.canWrite() || this.busy()) {
      return;
    }
    this.saving.set(true);
    this.saveRequested.emit({ credentialId, deploymentId });
  }

  private buildModelOptions(
    card: ProviderCard | undefined,
    draft: EvaluationTeamDraft,
    saved: EvaluationTeamMember | undefined,
  ): GenericSelectOption[] {
    const options = card
      ? this.modelsFor(card.id).map(model => ({
          value:
            model.ref === draft.deploymentId
              ? model.ref
              : (model.deploymentId ??
                card.models.find(registered => registered.modelId === model.modelId)?.id ??
                model.ref),
          label: model.modelId,
        }))
      : [];
    for (const model of card?.models ?? []) {
      if (model.kind === 'chat' && !options.some(option => option.label === model.modelId)) {
        options.push({ value: model.id, label: model.modelId });
      }
    }
    if (
      saved?.modelDeploymentId &&
      saved.modelId &&
      draft.deploymentId === saved.modelDeploymentId &&
      !options.some(o => o.value === saved.modelDeploymentId)
    ) {
      options.unshift({ value: saved.modelDeploymentId, label: saved.modelId });
    }
    return options;
  }

  private modelsFor(credentialId: string): readonly ModelChoice[] {
    return this.choices().filter(
      choice => choice.credentialId === credentialId && choice.kind === 'chat',
    );
  }

  private choiceOf(credentialId: string | null, selected: string | null): ModelChoice | undefined {
    return this.choices().find(
      choice =>
        choice.credentialId === credentialId &&
        (choice.ref === selected || choice.deploymentIds.includes(selected ?? '')),
    );
  }
}
