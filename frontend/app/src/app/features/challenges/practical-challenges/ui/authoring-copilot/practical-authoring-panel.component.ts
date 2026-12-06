import {
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  linkedSignal,
  model,
  output,
  signal,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericConfirmModal,
  GenericIcon,
  GenericSpinner,
  GenericTextarea,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';

import { PRACTICAL_AUTHORING_USER_INSTRUCTION_MAX_CHARS } from '../../data-access/practical-authoring.service';
import { normalizeAuthoringText } from '../../data-access/normalize-authoring-text';

import { AuthoringFileChange } from './practical-authoring-acceptance';

/** Lifecycle of the copilot as the panel renders it. */
export type AuthoringCopilotPhase =
  | 'idle'
  | 'starting'
  | 'active'
  | 'ready'
  | 'deciding'
  | 'accepted'
  | 'rejected'
  | 'failed'
  | 'expired'
  | 'stale'
  | 'uncertain';

/** Proposal shape the panel renders. A production proposal satisfies it structurally. */
export interface AuthoringPanelProposal {
  readonly proposalId: string;
  readonly operationId: string;
  readonly challengeId: string;
  readonly status: string;
  readonly summary: string;
  readonly operations: readonly AuthoringFileChange[];
}

/**
 * Inline copilot panel for the practical authoring editor. It only presents
 * state and emits the professor's choices; generating, deciding and persisting
 * belong to the page.
 */
@Component({
  selector: 'app-practical-authoring-panel',
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericConfirmModal,
    GenericIcon,
    GenericSpinner,
    GenericTextarea,
    GenericTitle,
    TPipe,
  ],
  templateUrl: './practical-authoring-panel.component.html',
  styleUrl: './practical-authoring-panel.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PracticalAuthoringPanelComponent {
  readonly open = model(false);
  /** Rejecting registers a decision that cannot be undone, so it waits for a confirmation. */
  protected readonly rejectConfirmOpen = signal(false);
  /** The page can host its own side-panel trigger and keep only the panel body here. */
  readonly showActivator = input(true);
  readonly enabled = input(false);
  readonly disabledReason = input('');
  readonly phase = input<AuthoringCopilotPhase>('idle');
  readonly proposal = input<AuthoringPanelProposal | null>(null);
  readonly statusMessage = input('');
  readonly errorMessage = input('');
  readonly confirmed = input(false);
  readonly recoveryFailed = input(false);
  /** Proposal paths currently included in the ACCEPT subset. */
  readonly selectedPaths = input<readonly string[]>([]);

  readonly generate = output<string>();
  readonly retryRecovery = output<void>();
  readonly accept = output<readonly string[]>();
  readonly reject = output<void>();
  readonly selectAll = output<void>();
  readonly clearSelection = output<void>();
  readonly consultStatus = output<void>();
  readonly fileIncludedChange = output<{ readonly path: string; readonly included: boolean }>();
  readonly previewFile = output<string>();

  readonly panelId = 'practical-authoring-copilot-panel';
  readonly titleId = 'practical-authoring-copilot-title';

  /** Instruction the page already knows, e.g. the contents of a recovery unit; the professor can edit it. */
  readonly initialInstruction = input('');
  readonly instruction = linkedSignal(() => this.initialInstruction());
  readonly instructionMaxLength = PRACTICAL_AUTHORING_USER_INSTRUCTION_MAX_CHARS;
  readonly instructionTooLong = computed(
    () => this.instruction().trim().length > this.instructionMaxLength,
  );
  readonly selected = computed(() => new Set(this.selectedPaths()));
  /** Proposed files as the panel lists them: basename only, full path kept as identity. */
  readonly proposedFiles = computed(() =>
    (this.proposal()?.operations ?? []).map(change => ({
      path: change.path,
      basename: change.path.slice(change.path.lastIndexOf('/') + 1),
      kindKey: `practicalAuthoringCopilot.kind.${change.operation.toLowerCase()}`,
    })),
  );
  /** Summary with the proposal's known full paths replaced literally by their basename. */
  readonly displaySummary = computed(() => {
    const summary = normalizeAuthoringText(this.proposal()?.summary ?? '');
    const paths = (this.proposal()?.operations ?? [])
      .map(change => change.path)
      .filter(Boolean)
      .sort((left, right) => right.length - left.length);
    return paths.reduce((text, path) => {
      const basename = path.slice(path.lastIndexOf('/') + 1);
      return text.split(path).join(basename);
    }, summary);
  });

  readonly busy = computed(() => {
    const phase = this.phase();
    return phase === 'starting' || phase === 'active' || phase === 'deciding';
  });

  readonly deciding = computed(() => this.phase() === 'deciding');
  readonly readOnly = computed(() => this.phase() === 'uncertain');
  readonly canGenerate = computed(
    () =>
      this.enabled() &&
      !this.busy() &&
      this.instruction().trim().length > 0 &&
      !this.instructionTooLong(),
  );
  readonly canAccept = computed(() => !this.busy() && this.selected().size > 0);
  readonly phaseKey = computed(() => `practicalAuthoringCopilot.phase.${this.phase()}`);
  readonly phaseTone = computed<'neutral' | 'primary' | 'gold' | 'success' | 'danger'>(() => {
    switch (this.phase()) {
      case 'starting':
      case 'active':
      case 'deciding':
        return 'primary';
      case 'ready':
      case 'expired':
      case 'stale':
      case 'uncertain':
        return 'gold';
      case 'accepted':
        return 'success';
      case 'failed':
        return 'danger';
      default:
        return 'neutral';
    }
  });

  toggle(): void {
    this.open.update(value => !value);
  }

  submit(event: Event): void {
    event.preventDefault();
    if (!this.canGenerate()) return;
    this.generate.emit(this.instruction().trim());
  }

  confirmReject(): void {
    this.rejectConfirmOpen.set(false);
    // A decision may have started while the question was open: look again before emitting.
    if (this.busy()) return;
    this.reject.emit();
  }

  acceptSelected(): void {
    if (!this.canAccept()) return;
    const selected = this.selected();
    const paths = (this.proposal()?.operations ?? [])
      .map(change => change.path)
      .filter(path => selected.has(path));
    if (paths.length) this.accept.emit(paths);
  }

  setFileIncluded(path: string, included: boolean): void {
    this.fileIncludedChange.emit({ path, included });
  }

  selectAllFiles(): void {
    this.selectAll.emit();
  }

  clearSelectedFiles(): void {
    this.clearSelection.emit();
  }
}
