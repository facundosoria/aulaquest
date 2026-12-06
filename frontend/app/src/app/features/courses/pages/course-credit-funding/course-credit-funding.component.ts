import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';
import { RouterLink } from '@angular/router';

import { type Observable, finalize } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericInput,
  GenericSectionCard,
  GenericSelect,
  type GenericSelectOption,
  GenericTable,
  GenericTableCell,
  type GenericTableColumn,
  type GenericTableRow,
} from '@2026-p4-fe/ui';

import { userErrorMessage } from '../../../../core/http/user-error-message';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import { formatCreditDecimal } from '../../../../shared/ai-credits/data-access/ai-credit-format';
import {
  CreditCommandHolds,
  type TeacherCreditCommandForm,
} from '../../../../shared/ai-credits/data-access/credit-command-holds';
import {
  creditCommandFailure,
  creditEconomyAbsent,
  creditEconomyAccess,
  creditEconomyLabelKey,
  creditEconomyMode,
  type CreditCommandFailure,
} from '../../../../shared/ai-credits/data-access/credit-economy-presentation';
import type { CreditFundingSource } from '../../../../shared/ai-credits/data-access/credit-economy-v2.models';
import {
  CreditEconomyV2Service,
  type CreditEconomyScope,
} from '../../../../shared/ai-credits/data-access/credit-economy-v2.service';
import {
  CREDIT_REFERENCE_MAX_LENGTH,
  CreditFundingV2Service,
  isValidCreditReference,
  isValidFundingAmount,
  parseUsdAmount,
} from '../../../../shared/ai-credits/data-access/credit-funding-v2.service';
import { CreditEconomyFinancesComponent } from '../../../../shared/ai-credits/ui/credit-economy-finances/credit-economy-finances.component';
import { MINE_SCOPE } from '../../../admin/slices/09-llm-providers/data-access/llm-provider.models';
import { LlmProvidersService } from '../../../admin/slices/09-llm-providers/data-access/llm-providers.service';
import { canRetryCourseCredits } from '../../data-access/course-ai-credit-context';

/** A request of the signed-in teacher, ready for the list. */
interface FundingRequestRow extends GenericTableRow {
  id: string;
  requested: string;
  funded: string;
  approvalKey: string;
  approvalTone: 'primary' | 'success' | 'danger' | 'neutral';
  backingKey: string;
  reasonKey: string | null;
  cancellable: boolean;
}

const APPROVAL_TONES: Readonly<Record<string, FundingRequestRow['approvalTone']>> = {
  PENDING: 'primary',
  APPROVED: 'success',
  REJECTED: 'danger',
  CANCELLED: 'neutral',
};

/**
 * The teacher's side of the credit economy V2: the cohort position, the teacher's own funding
 * requests and a new request backed by one of their personal keys. Accepting a request only means
 * the service recorded it: approval and funding are shown from the next reads, never assumed here.
 *
 * A course without a V2 economy (404 before its first checkpoint, 501 with V2 off) or a person who
 * cannot read it (401/403) shows nothing at all, so the V1 screen around it keeps its meaning.
 */
@Component({
  selector: 'app-course-credit-funding',
  imports: [
    RouterLink,
    TPipe,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericInput,
    GenericSectionCard,
    GenericSelect,
    GenericTable,
    GenericTableCell,
    CreditEconomyFinancesComponent,
    ErrorStateComponent,
  ],
  templateUrl: './course-credit-funding.component.html',
  styleUrl: './course-credit-funding.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseCreditFundingComponent {
  readonly cohortId = input<string>();
  /** Write membership in the cohort: without it there is nothing to request or cancel. */
  readonly canWrite = input(false);

  readonly i18n = inject(I18nPort);
  private readonly reads = inject(CreditEconomyV2Service);
  private readonly commands = inject(CreditFundingV2Service);
  private readonly toast = inject(ToastService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly holds = inject(CreditCommandHolds);
  private readonly permissions = inject(PermissionsService);

  /** A teacher who writes in the cohort and may ask for funding (`llm.funding.request`). */
  readonly canRequest = computed(
    () => this.canWrite() && this.permissions.can('requestCourseCreditFunding'),
  );

  private readonly scope = computed<CreditEconomyScope | undefined>(() => {
    const cohortId = this.cohortId();
    return cohortId ? { cohortId } : undefined;
  });
  readonly economy = this.reads.economyResource(this.scope);
  /** What a failed read of the economy says: V2 off, no economy yet, a denial or a failure. */
  readonly economyAccess = computed(() => creditEconomyAccess(this.economy.error()));
  /**
   * V2 off or a course without a V2 economy shows nothing: the V1 screen keeps its meaning. A
   * denial or a lost session is told in place, never hidden as if the feature did not exist.
   */
  readonly present = computed(() => !creditEconomyAbsent(this.economy.error()));
  /** A teacher who writes in the cohort but lacks `llm.funding.request`: told why, not hidden. */
  readonly requestBlocked = computed(
    () => this.canWrite() && !this.canRequest() && this.economy.hasValue(),
  );
  /**
   * The teacher's requests and keys are read only for a teacher who can write, and only once the
   * economy answered: a course without one has nothing to request.
   */
  private readonly writeScope = computed<CreditEconomyScope | undefined>(() =>
    this.canRequest() && this.economy.hasValue() ? this.scope() : undefined,
  );
  readonly requests = this.reads.myFundingRequestsResource(this.writeScope);
  readonly requestsAccess = computed(() => creditEconomyAccess(this.requests.error()));
  /** The own requests and the form, for a teacher who may ask; a missing list hides them. */
  readonly requestsShown = computed(
    () => !!this.writeScope() && !creditEconomyAbsent(this.requests.error()),
  );
  /** Own personal keys, only read when the teacher can request. */
  readonly keys = inject(LlmProvidersService).cardsResource(() =>
    this.writeScope() ? MINE_SCOPE : undefined,
  );

  readonly referenceMax = CREDIT_REFERENCE_MAX_LENGTH;
  readonly canRetry = canRetryCourseCredits;
  readonly errorMessage = (error: unknown): string => userErrorMessage(error, this.i18n);

  private readonly mode = computed(() =>
    this.economy.hasValue() ? creditEconomyMode(this.economy.value()?.mode) : null,
  );
  readonly modeKey = computed(() => {
    const mode = this.mode();
    return mode ? 'aiCredits.economy.mode.' + mode : 'aiCredits.economy.mode.unknown';
  });
  /** The service only takes requests in MANAGED: the form waits for a read that says so. */
  readonly managed = computed(() => this.mode() === 'MANAGED');
  /** The professor's market of this course, where credit packages are sold. */
  readonly marketLink = computed(() => {
    const cohortId = this.cohortId();
    return cohortId ? ['/courses', cohortId, 'market'] : null;
  });

  readonly rows = computed<FundingRequestRow[]>(() => {
    const locale = this.i18n.locale();
    return (this.requests.hasValue() ? this.requests.value() : []).map(
      (source: CreditFundingSource) => ({
        id: source.id,
        requested: formatCreditDecimal(source.requested, locale),
        funded: formatCreditDecimal(source.funded, locale),
        approvalKey: creditEconomyLabelKey('approval', source.approval),
        approvalTone: APPROVAL_TONES[source.approval] ?? 'neutral',
        backingKey: creditEconomyLabelKey('backing', source.backing),
        reasonKey: source.reason ? creditEconomyLabelKey('reason', source.reason) : null,
        cancellable: source.approval === 'PENDING',
      }),
    );
  });

  readonly columns = computed<GenericTableColumn[]>(() => [
    { key: 'requested', header: this.t('requests.requested'), align: 'right' },
    { key: 'funded', header: this.t('requests.funded'), align: 'right' },
    { key: 'approval', header: this.t('requests.approval') },
    { key: 'backing', header: this.t('requests.backing'), priority: 'secondary' },
    ...(this.canRequest() && this.rows().some(row => row.cancellable)
      ? [{ key: 'actions', header: this.t('requests.actions') }]
      : []),
  ]);

  /** Active personal keys, by name and mask; the id only travels inside the session. */
  readonly keyOptions = computed<GenericSelectOption[]>(() =>
    (this.keys.hasValue() ? this.keys.value() : [])
      .filter(card => card.state === 'ACTIVE')
      .map(card => ({ value: card.id, label: `${card.displayName} · ${card.mask}` })),
  );

  readonly credential = signal('');
  readonly amount = signal('');
  readonly evidence = signal('');
  readonly submitted = signal(false);
  readonly saving = signal(false);
  /** The amount as the service takes it, whichever decimal mark was typed; null when invalid. */
  private readonly amountUsd = computed(() =>
    parseUsdAmount(this.amount(), this.i18n.locale().startsWith('en')),
  );
  /** Outcome of the last submission, tied to the values it was sent with. */
  private readonly outcome = signal<{ failure: CreditCommandFailure; values: string } | null>(null);
  /** A changed value is a new attempt: the previous outcome no longer describes it. */
  readonly failure = computed(() => {
    const outcome = this.outcome();
    return outcome?.values === this.values() ? outcome.failure : null;
  });
  private readonly values = computed(() =>
    JSON.stringify(this.requestFields(this.amount().trim())),
  );

  readonly credentialError = computed(() =>
    this.submitted() && !this.credential() ? this.t('form.credentialRequired') : '',
  );
  readonly amountError = computed(() => {
    const amount = this.amountUsd();
    return (this.amount().trim() || this.submitted()) &&
      (amount === null || !isValidFundingAmount(amount))
      ? this.t('form.amountInvalid')
      : '';
  });
  readonly evidenceError = computed(() => {
    if (this.evidence().trim().length > CREDIT_REFERENCE_MAX_LENGTH)
      return this.t('form.evidenceTooLong', { max: CREDIT_REFERENCE_MAX_LENGTH });
    return this.submitted() && !this.evidence().trim() ? this.t('form.evidenceRequired') : '';
  });
  readonly valid = computed(() => {
    const amount = this.amountUsd();
    return (
      !!this.credential() &&
      amount !== null &&
      isValidFundingAmount(amount) &&
      isValidCreditReference(this.evidence())
    );
  });

  /** Request being withdrawn, with its own reason; one at a time. */
  readonly cancelling = signal<string | null>(null);
  readonly cancelEvidence = signal('');
  readonly cancelSubmitted = signal(false);
  readonly cancelSaving = signal(false);
  readonly cancelFailure = signal<CreditCommandFailure | null>(null);
  readonly cancelEvidenceError = computed(() => {
    if (this.cancelEvidence().trim().length > CREDIT_REFERENCE_MAX_LENGTH)
      return this.t('form.evidenceTooLong', { max: CREDIT_REFERENCE_MAX_LENGTH });
    return this.cancelSubmitted() && !this.cancelEvidence().trim()
      ? this.t('form.evidenceRequired')
      : '';
  });

  /** A request whose answer was lost waits, as it was sent, until it is retried or discarded. */
  readonly requestHeld = computed(() => this.isHeld('request'));
  readonly cancelHeld = computed(() => this.isHeld('cancel'));

  /**
   * Values typed and not sent yet. A held command is not a draft: it survives leaving the screen.
   * The page asks before leaving while this is true.
   */
  readonly dirty = computed(
    () =>
      (!this.requestHeld() &&
        (!!this.credential() || !!this.amount().trim() || !!this.evidence().trim())) ||
      (!this.cancelHeld() && !!this.cancelling() && !!this.cancelEvidence().trim()),
  );

  constructor() {
    // Another cohort starts clean: nothing typed for one course is sent to another. What the
    // cohort itself still holds comes back, with the values it was sent with.
    effect(() => {
      const cohortId = this.cohortId();
      untracked(() => {
        this.resetForm();
        this.closeCancel();
        if (cohortId) this.restoreHeld(cohortId);
      });
    });
  }

  t(key: string, params?: Record<string, string | number>): string {
    return this.i18n.t('aiCredits.economy.' + key, params);
  }

  /** Text of a command failure; a held command explains that a retry replays it as it was sent. */
  failureText(failure: CreditCommandFailure, held = false): string {
    return held ? this.t('held.notice') : this.t('failure.' + failure);
  }

  submit(): void {
    const cohortId = this.cohortId();
    if (!cohortId || !this.canRequest() || this.saving()) return;
    const held = this.holds.get(cohortId, 'request');
    if (held) {
      this.runRequest(cohortId, held.command, [...held.fields]);
      return;
    }
    this.submitted.set(true);
    const amountUsd = this.amountUsd();
    if (!this.managed() || !this.valid() || amountUsd === null) return;
    this.runRequest(
      cohortId,
      this.commands.request(cohortId, {
        credential: this.credential(),
        amountUsd,
        evidence: this.evidence(),
      }),
      this.requestFields(this.amount().trim()),
    );
  }

  openCancel(id: string): void {
    if (!this.canRequest() || this.cancelSaving() || this.cancelHeld()) return;
    this.cancelling.set(id);
    this.cancelEvidence.set('');
    this.cancelSubmitted.set(false);
    this.cancelFailure.set(null);
  }

  closeCancel(): void {
    if (this.cancelHeld()) return;
    this.cancelling.set(null);
    this.cancelEvidence.set('');
    this.cancelSubmitted.set(false);
    this.cancelFailure.set(null);
  }

  confirmCancel(): void {
    const cohortId = this.cohortId();
    if (!cohortId || !this.canRequest() || this.cancelSaving()) return;
    const held = this.holds.get(cohortId, 'cancel');
    if (held) {
      this.runCancel(cohortId, held.command, [...held.fields], held.pending?.id ?? '');
      return;
    }
    this.cancelSubmitted.set(true);
    const source = this.cancelling();
    if (!source || !isValidCreditReference(this.cancelEvidence())) return;
    this.runCancel(
      cohortId,
      this.commands.cancel(cohortId, { source, evidence: this.cancelEvidence() }),
      [this.cancelEvidence()],
      source,
    );
  }

  /**
   * Drops a held command once the teacher checked the list: the next submission is a new
   * operation, with a new key.
   */
  discardHeld(form: TeacherCreditCommandForm): void {
    const cohortId = this.cohortId();
    if (!cohortId || this.saving() || this.cancelSaving()) return;
    const held = this.holds.get(cohortId, form);
    if (held) this.commands.forget(held.command);
    this.holds.release(cohortId, form);
    if (form === 'request') this.outcome.set(null);
    else this.cancelFailure.set(null);
  }

  /** Reads the requests and the cohort position again; nothing is added on the client. */
  refresh(): void {
    if (!this.scope()) return;
    this.economy.reload();
    if (this.writeScope()) this.requests.reload();
  }

  private isHeld(form: TeacherCreditCommandForm): boolean {
    const cohortId = this.cohortId();
    return !!cohortId && !!this.holds.get(cohortId, form);
  }

  /** The values of a request in a fixed order: how a held one is shown again and compared. */
  private requestFields(amount: string): string[] {
    return [this.credential(), amount, this.evidence().trim()];
  }

  private runRequest(cohortId: string, command: Observable<unknown>, fields: string[]): void {
    const values = JSON.stringify(fields);
    this.saving.set(true);
    this.outcome.set(null);
    command.pipe(finalize(() => this.saving.set(false))).subscribe({
      next: () => {
        this.holds.release(cohortId, 'request');
        if (this.destroyRef.destroyed || this.cohortId() !== cohortId) return;
        // The key is spent: sending the same values again would be a second request.
        this.resetForm();
        this.toast.success(this.t('requested.title'), this.t('requested.detail'));
        this.refresh();
      },
      error: (error: unknown) => {
        const failure = creditCommandFailure(error);
        // Only a lost answer is held, even once the screen is gone: any answer says what happened.
        if (failure === 'unknownOutcome')
          this.holds.hold(cohortId, 'request', { command, fields, pending: null });
        else this.holds.release(cohortId, 'request');
        if (this.destroyRef.destroyed || this.cohortId() !== cohortId) return;
        this.outcome.set({ failure, values });
        // An unknown outcome may have been recorded: the list says what the service kept.
        this.refresh();
      },
    });
  }

  private runCancel(
    cohortId: string,
    command: Observable<unknown>,
    fields: string[],
    source: string,
  ): void {
    this.cancelSaving.set(true);
    this.cancelFailure.set(null);
    command.pipe(finalize(() => this.cancelSaving.set(false))).subscribe({
      next: () => {
        this.holds.release(cohortId, 'cancel');
        if (this.destroyRef.destroyed || this.cohortId() !== cohortId) return;
        this.closeCancel();
        this.toast.success(this.t('cancelled.title'), this.t('cancelled.detail'));
        this.refresh();
      },
      error: (error: unknown) => {
        const failure = creditCommandFailure(error);
        if (failure === 'unknownOutcome')
          this.holds.hold(cohortId, 'cancel', {
            command,
            fields,
            pending: { id: source, action: 'cancel' },
          });
        else this.holds.release(cohortId, 'cancel');
        if (this.destroyRef.destroyed || this.cohortId() !== cohortId) return;
        this.cancelFailure.set(failure);
        this.refresh();
      },
    });
  }

  private restoreHeld(cohortId: string): void {
    const request = this.holds.get(cohortId, 'request');
    if (request) {
      const [credential = '', amount = '', evidence = ''] = request.fields;
      this.credential.set(credential);
      this.amount.set(amount);
      this.evidence.set(evidence);
      this.outcome.set({ failure: 'unknownOutcome', values: JSON.stringify(request.fields) });
    }
    const cancel = this.holds.get(cohortId, 'cancel');
    if (cancel?.pending) {
      this.cancelling.set(cancel.pending.id);
      this.cancelEvidence.set(cancel.fields[0] ?? '');
      this.cancelFailure.set('unknownOutcome');
    }
  }

  private resetForm(): void {
    this.credential.set('');
    this.amount.set('');
    this.evidence.set('');
    this.submitted.set(false);
    this.outcome.set(null);
  }
}
