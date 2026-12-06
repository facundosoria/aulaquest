import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  afterRenderEffect,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericInput,
  GenericModal,
  GenericSpinner,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
  GenericTitle,
  Tone,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { RegionalFormatService } from '../../../../../core/format';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../../core/pagination';
import { ErrorStateComponent } from '../../../../../core/ui/error-state/error-state.component';
import { ChallengeProvisioningStatus } from '../../data-access/challenge-authoring.models';
import {
  AddVariantBlock,
  ChallengeVariantRow,
  VARIANT_NAME_MAX_LENGTH,
  VariantErrorKind,
  VariantsLoadState,
} from '../../data-access/challenge-variants.models';
import { provisioningBadgeKey } from '../../data-access/challenge-variants.rules';

/** Translation key of the reason the add button is disabled, per block. */
const ADD_BLOCK_KEYS: Readonly<Record<AddVariantBlock, string>> = {
  'read-only': 'challengeVariants.addBlocked.readOnly',
  'base-not-ready': 'challengeVariants.addBlocked.baseNotReady',
  unsupported: 'challengeVariants.addBlocked.unsupported',
};

/**
 * One table row, flattened to the primitive values the kit table accepts. Every text is already
 * translated, so the cell templates only interpolate them.
 */
interface VariantTableRow extends GenericTableRow {
  id: string;
  label: string;
  isBase: boolean;
  status: ChallengeProvisioningStatus;
  statusLabel: string;
  /** Why a FAILED row failed and what to do; empty on any other row. */
  reason: string;
  created: string;
  retryable: boolean;
  removable: boolean;
  editLabel: string;
  retryLabel: string;
  removeLabel: string;
}

/**
 * Variant pool of a base challenge, read-only apart from the add and retry actions it emits. It
 * renders what the page hands it: the rows, the load state, why adding is blocked, and the last
 * action error. It does not call the backend itself; the page owns the data.
 *
 * Every row shows its state in words (a badge with text), its date in the regional format, and
 * links to edit a variant with the same editor as the base, by its own id.
 */
@Component({
  selector: 'app-challenge-variants-panel',
  imports: [
    ErrorStateComponent,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericInput,
    GenericModal,
    GenericSpinner,
    GenericTable,
    GenericTableCell,
    GenericTitle,
    OverlayFocusDirective,
    RouterLink,
    TPipe,
  ],
  templateUrl: './challenge-variants-panel.component.html',
  styleUrl: './challenge-variants-panel.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChallengeVariantsPanelComponent {
  private readonly i18n = inject(I18nPort);
  private readonly format = inject(RegionalFormatService);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  /** Pool rows, base first, as the page derives them. */
  readonly rows = input<readonly ChallengeVariantRow[]>([]);
  readonly loadState = input<VariantsLoadState>('idle');
  /** Why a variant cannot be added now, or null when it can. */
  readonly addBlock = input<AddVariantBlock | null>(null);
  readonly creating = input(false);
  /** Id of the variant whose retry is in flight. */
  readonly retryingId = input<string | null>(null);
  /** Id of the variant whose removal is in flight. */
  readonly removingId = input<string | null>(null);
  readonly actionError = input<VariantErrorKind | null>(null);
  /** Id of the row an add just created: focus moves to its edit link. */
  readonly focusRowId = input<string | null>(null);

  /** The teacher confirmed the add dialog; the name is trimmed and empty when none was typed. */
  readonly addRequested = output<string>();
  readonly retryRequested = output<string>();
  readonly removeRequested = output<string>();
  readonly reloadRequested = output<void>();

  readonly pageSize = persistedPageSize(PAGE_SIZE.list);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.list;
  readonly nameMaxLength = VARIANT_NAME_MAX_LENGTH;

  /** Whether the dialog that asks for the new variant's name is open. */
  readonly nameDialogOpen = signal(false);
  readonly draftName = signal('');

  readonly hasProvisioning = computed(() =>
    this.rows().some(row => row.provisioningStatus === 'PROVISIONING'),
  );

  readonly addLabel = computed(() =>
    this.i18n.t(this.creating() ? 'challengeVariants.adding' : 'challengeVariants.add'),
  );

  readonly addBlockText = computed(() => {
    this.i18n.lang();
    const block = this.addBlock();
    return block ? this.i18n.t(ADD_BLOCK_KEYS[block]) : '';
  });

  readonly actionErrorText = computed(() => {
    this.i18n.lang();
    const kind = this.actionError();
    return kind ? this.i18n.t(`challengeVariants.actionError.${kind}`) : '';
  });

  readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      { key: 'label', header: this.i18n.t('challengeVariants.columns.label') },
      { key: 'status', header: this.i18n.t('challengeVariants.columns.status') },
      { key: 'created', header: this.i18n.t('challengeVariants.columns.created') },
      { key: 'actions', header: this.i18n.t('challengeVariants.columns.actions') },
    ];
  });

  readonly tableRows = computed<VariantTableRow[]>(() => {
    this.i18n.lang();
    return this.rows().map(row => {
      const label =
        row.label.kind === 'base'
          ? this.i18n.t('challengeVariants.base')
          : (row.name ??
            this.i18n.t('challengeVariants.variantNumber', { number: row.label.number }));
      return {
        id: row.id,
        label,
        isBase: row.isBase,
        status: row.provisioningStatus,
        statusLabel: this.i18n.t(provisioningBadgeKey(row.provisioningStatus)),
        reason: row.provisioningStatus === 'FAILED' ? this.failureReason(row) : '',
        created: this.format.dateTime(row.creationDatetime),
        retryable: row.retryable && row.provisioningStatus === 'FAILED',
        removable: row.provisioningStatus === 'FAILED' && !row.isBase,
        editLabel: this.i18n.t('challengeVariants.editAria', { label }),
        retryLabel: this.i18n.t('challengeVariants.retryAria', { label }),
        removeLabel: this.i18n.t('challengeVariants.removeAria', { label }),
      };
    });
  });

  /**
   * Moves focus to the new row once, when the page names it. It runs only when the id changes, so a
   * later poll that re-renders the rows does not take focus back.
   */
  private readonly focusNewRow = afterRenderEffect(() => {
    const id = this.focusRowId();
    if (!id) return;
    this.host.nativeElement
      .querySelector<HTMLElement>(`[data-variant-focus="${CSS.escape(id)}"]`)
      ?.focus();
  });

  /** The sentence under a FAILED badge: what failed, the code when there is one, and what to do. */
  private failureReason(row: ChallengeVariantRow): string {
    const what = row.errorCode
      ? this.i18n.t('challengeVariants.failure.withCode', { code: row.errorCode })
      : this.i18n.t('challengeVariants.failure.withoutCode');
    const next = this.i18n.t(
      row.retryable ? 'challengeVariants.failure.retryable' : 'challengeVariants.failure.final',
    );
    return what + ' ' + next;
  }

  /** Opens the dialog with an empty name. */
  openNameDialog(): void {
    this.draftName.set('');
    this.nameDialogOpen.set(true);
  }

  closeNameDialog(): void {
    this.nameDialogOpen.set(false);
  }

  /** Emits the add request with the typed name and closes the dialog. */
  confirmAdd(): void {
    this.addRequested.emit(this.draftName().trim());
    this.nameDialogOpen.set(false);
  }

  /** Tone of the status badge: the state is also in the text, so colour only reinforces it. */
  badgeTone(status: unknown): Tone {
    if (status === 'READY') return 'success';
    if (status === 'FAILED') return 'danger';
    return 'gold';
  }

  /** Narrows a table cell value to text, for inputs that take a string only. */
  textOf(value: unknown): string | undefined {
    return typeof value === 'string' ? value : undefined;
  }

  /** Forwards a retry for the row id the table template holds as an untyped value. */
  requestRetry(id: unknown): void {
    if (typeof id === 'string') this.retryRequested.emit(id);
  }

  /** Forwards a removal for the row id the table template holds as an untyped value. */
  requestRemove(id: unknown): void {
    if (typeof id === 'string') this.removeRequested.emit(id);
  }
}
