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
  linkedSignal,
  output,
  signal,
} from '@angular/core';

import { TimeoutError, finalize } from 'rxjs';

import {
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericConfirmModal,
  GenericIcon,
  GenericInput,
  GenericSearchField,
  GenericSectionCard,
  GenericPagination,
} from '@2026-p4-fe/ui';

import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PAGE_SIZE } from '../../../../core/pagination';
import { ToastService } from '../../../../core/services/toast.service';
import { errorBody, invalidFieldsOf, userErrorMessage } from '../../data-access/http-error.utils';
import { formatCreditDecimal } from '../../../../shared/ai-credits/data-access/ai-credit-format';
import {
  type EqualSplit,
  equalSplit,
  exceedsDistributable,
  multiplyCredits,
} from '../../../../shared/ai-credits/data-access/credit-distribution';
import type {
  CourseCreditQuery,
  CreditBulkTopUpResult,
  CreditTopUpResult,
} from '../../data-access/course-ai-credit.models';
import { searchableCreditName } from '../../data-access/course-ai-credit-context';
import {
  CREDIT_COMMAND_LIMITS,
  CourseCreditCommandsService,
  type CourseCreditCommand,
  isValidCreditAllocation,
  isValidCreditReason,
} from '../../data-access/course-credit-commands.service';

/** Chosen students shown by name; the rest are counted. */
const MAX_CHIPS = 12;

/**
 * "Dar créditos": course administration uses credits end to end; no client-side monetary
 * conversion. Recipients are found by name and picked one by one, or all the active students at
 * once, so a course of hundreds of students never becomes a long list. "Repartir todo en partes
 * iguales" picks everyone and fills the amount with the equal share of what the course has
 * available, rounded down to tens. The amount is checked live against `distributable_credits`:
 * nothing over it is sent. Every operation is a top-up: it adds, never replaces an allocation.
 */
@Component({
  selector: 'app-course-credit-administration',
  imports: [
    TPipe,
    AnnouncePaginationDirective,
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericConfirmModal,
    GenericIcon,
    GenericInput,
    GenericSearchField,
    GenericSectionCard,
    GenericPagination,
  ],
  templateUrl: './course-credit-administration.component.html',
  styleUrl: './course-credit-administration.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseCreditAdministrationComponent {
  readonly scope = input<CourseCreditQuery>();
  /** Active students of the roster: the only ones a command can reach. */
  readonly students = input<readonly { id: string; name: string }[]>([]);
  /** Chosen recipients, by student id. */
  readonly selected = signal<readonly string[]>([]);
  /** Name typed to find a recipient. */
  readonly query = signal('');
  readonly canWrite = input(false);
  readonly rosterComplete = input(false);
  readonly poolReady = input(false);
  /** The service answered that the course has no credit budget: there is nothing to distribute. */
  readonly poolUnconfigured = input(false);
  /** `distributable_credits` as llm-service sent it; null while unknown (never blocks). */
  readonly distributable = input<string | null>(null);
  readonly pending = computed(() => {
    const scope = this.scope();
    return scope ? this.commands.pending(scope.subjectId, scope.cohortId) : undefined;
  });
  readonly editable = computed(() => this.ready() && !this.pending());
  /**
   * An amount or a comment typed and not sent: leaving would drop it, so the page asks first. A
   * pending operation is not a draft: it is kept, with its key, across navigation.
   */
  readonly dirty = computed(
    () => !this.saving() && !this.pending() && (!!this.credits() || !!this.reason().trim()),
  );
  readonly saved = output<void>();
  /**
   * The top-up failed: over the budget (409), a timeout or the service down. The figures the
   * header and the distributable limit show may be old, so whoever holds them reads them again.
   */
  readonly failed = output<void>();
  readonly i18n = inject(I18nPort);
  private readonly commands = inject(CourseCreditCommandsService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly toast = inject(ToastService);
  private readonly reviewed = signal<CourseCreditCommand | null>(null);
  readonly credits = signal('');
  readonly reason = signal('');
  readonly submitted = signal(false);
  readonly confirming = signal(false);
  readonly saving = signal(false);
  readonly error = signal('');
  readonly invalidFields = signal<ReadonlySet<string>>(new Set());
  readonly amountError = computed(() => {
    if (this.invalidFields().has('credits')) return this.t('fieldInvalid');
    // A typed amount is checked as it is typed, since review stays disabled while it is invalid;
    // an empty one is only reported on review.
    const credits = this.credits();
    if ((credits || this.submitted()) && !isValidCreditAllocation(credits))
      return this.t('invalidCredits');
    // Said as it is typed: nothing over what the course has available is sent.
    return this.exceeds()
      ? this.t('exceedsAvailable', {
          total: formatCreditDecimal(
            multiplyCredits(credits, this.recipients().length) ?? '',
            this.i18n.locale(),
          ),
          available: formatCreditDecimal(this.distributable() ?? '', this.i18n.locale()),
        })
      : '';
  });
  /** The amount for every chosen student needs more credits than the course has available. */
  readonly exceeds = computed(() =>
    exceedsDistributable(this.credits(), this.recipients().length, this.distributable()),
  );
  readonly reasonError = computed(() => {
    if (this.invalidFields().has('reason')) return this.t('fieldInvalid');
    // Comments over the contract limit are said as soon as they are typed, not only on review.
    if (this.reason().trim().length > CREDIT_COMMAND_LIMITS.reason)
      return this.t('reasonTooLong', { max: CREDIT_COMMAND_LIMITS.reason });
    // The top-up contract requires them.
    return this.submitted() && !this.reason().trim() ? this.t('reasonRequired') : '';
  });
  readonly recipientError = computed(() => {
    if (['student', 'studentId', 'studentIds'].some(field => this.invalidFields().has(field)))
      return this.t('fieldInvalid');
    // More than the bulk limit cannot be sent in one atomic operation, nor split silently.
    if (this.recipients().length > CREDIT_COMMAND_LIMITS.recipients)
      return this.t('tooManyRecipients', {
        count: this.recipients().length,
        max: CREDIT_COMMAND_LIMITS.recipients,
      });
    return this.submitted() && !this.recipients().length ? this.t('recipientRequired') : '';
  });
  /** Ids of the active students, once each and in roster order. */
  private readonly studentIds = computed(() => [
    ...new Set(this.students().map(student => student.id)),
  ]);
  /** Checked students that are still active, in roster order. */
  readonly recipients = computed(() => {
    const selected = new Set(this.selected());
    return this.studentIds().filter(id => selected.has(id));
  });
  private readonly names = computed(
    () => new Map(this.students().map(student => [student.id, student.name])),
  );
  /** Active students whose name contains what was typed, accents and case aside. */
  private readonly matches = computed(() => {
    const term = searchableCreditName(this.query());
    return term
      ? this.students().filter(student => searchableCreditName(student.name).includes(term))
      : this.students();
  });
  readonly matchPage = signal(0);
  readonly matchCount = computed(() => this.matches().length);
  /** A picker inside the form: a fixed page, no size select (ui-standardization §3). */
  readonly matchPageSize = PAGE_SIZE.list;
  /** Students one atomic operation can reach (contract limit). */
  readonly maxRecipients = CREDIT_COMMAND_LIMITS.recipients;
  readonly shownMatches = computed(() =>
    this.matches().slice(
      this.matchPage() * this.matchPageSize,
      (this.matchPage() + 1) * this.matchPageSize,
    ),
  );
  readonly allSelected = computed(
    () => this.studentIds().length > 0 && this.recipients().length === this.studentIds().length,
  );
  /** Chosen students by name, unless all of them are; past the limit they are only counted. */
  readonly chips = computed(() =>
    this.allSelected()
      ? []
      : this.recipients()
          .slice(0, MAX_CHIPS)
          .map(id => ({ id, name: this.names().get(id) ?? id })),
  );
  readonly hiddenChips = computed(() =>
    this.allSelected() ? 0 : this.recipients().length - this.chips().length,
  );
  /** Student chosen alone from outside when others were already chosen. */
  private readonly replacedFor = signal<string | null>(null);
  /** Said only while that student is still the only one chosen. */
  readonly replacedNote = computed(() => {
    const id = this.replacedFor();
    const recipients = this.recipients();
    return id && recipients.length === 1 && recipients[0] === id
      ? this.t('replacedSelection', { name: this.names().get(id) ?? id })
      : '';
  });
  readonly valid = computed(
    () =>
      isValidCreditAllocation(this.credits()) &&
      !this.exceeds() &&
      isValidCreditReason(this.reason()) &&
      this.recipients().length > 0 &&
      this.recipients().length <= CREDIT_COMMAND_LIMITS.recipients,
  );
  /**
   * The equal share "Repartir todo en partes iguales" proposed, kept while the form still holds it:
   * every active student chosen and that amount typed. Editing the form clears either notice.
   */
  private readonly proposedSplit = linkedSignal<EqualSplit | null>(() => {
    this.selected();
    this.credits();
    this.reason();
    return null;
  });
  readonly split = computed(() => {
    const split = this.proposedSplit();
    if (!split) return null;
    if (split.perStudent === '0') return split;
    return this.allSelected() &&
      this.recipients().length === split.students &&
      this.credits() === split.perStudent
      ? split
      : null;
  });
  /** What the equal split explains: "30 alumnos × 16.660 = 499.800 créditos · sobran 200". */
  readonly splitText = computed(() => {
    const split = this.split();
    if (!split) return '';
    const locale = this.i18n.locale();
    return split.perStudent === '0'
      ? this.t('splitTooSmall', {
          count: split.students,
          available: formatCreditDecimal(this.distributable() ?? '', locale),
        })
      : this.t('splitSummary', {
          count: split.students,
          credits: formatCreditDecimal(split.perStudent, locale),
          total: formatCreditDecimal(split.total, locale),
          leftover: formatCreditDecimal(split.leftover, locale),
        });
  });
  /**
   * The equal split can be offered: the available credits are known and everyone fits in one
   * atomic operation. Over 500 active students it is said instead of splitting the operation.
   */
  readonly canSplit = computed(
    () =>
      this.studentIds().length > 0 &&
      this.studentIds().length <= CREDIT_COMMAND_LIMITS.recipients &&
      this.distributable() !== null,
  );
  /** More active students than one operation reaches: the equal split is not offered. */
  readonly splitTooMany = computed(
    () => this.studentIds().length > CREDIT_COMMAND_LIMITS.recipients,
  );
  readonly ready = computed(
    () =>
      this.canWrite() &&
      this.rosterComplete() &&
      (this.poolReady() || !!this.pending()) &&
      !!this.scope() &&
      !this.saving(),
  );
  readonly confirmation = computed(() => {
    const command = this.pending() ?? this.reviewed() ?? this.currentCommand();
    if (!command || !isValidCreditAllocation(command.credits)) return '';
    const count = command.studentIds.length;
    const names = command.studentIds
      .map(id => this.names().get(id))
      .filter(name => name !== undefined)
      .slice(0, MAX_CHIPS);
    const recipients =
      count === this.studentIds().length && command.studentIds.every(id => this.names().has(id))
        ? this.t('confirmAll', { count })
        : this.confirmNames(names, count);
    return this.t('confirmIncrement', {
      recipients,
      credits: formatCreditDecimal(command.credits, this.i18n.locale()),
      count,
      total: formatCreditDecimal(
        (BigInt(command.credits) * BigInt(command.studentIds.length)).toString(),
        this.i18n.locale(),
      ),
      reason: command.reason,
    });
  });
  private confirmNames(names: string[], total: number): string {
    if (names.length === 0) return this.t('selectedCount', { count: total });
    return names.length === total
      ? new Intl.ListFormat(this.i18n.locale()).format(names)
      : this.t('confirmMore', { names: names.join(', '), count: total - names.length });
  }

  retry(): void {
    const command = this.pending();
    if (!command || !this.ready()) return;
    this.reviewed.set(command);
    this.confirming.set(true);
  }
  constructor() {
    effect(() => {
      this.query();
      this.matchPage.set(0);
    });
    effect(() => {
      const scope = this.scope();
      if (!scope) return;
      this.selected.set([]);
      this.query.set('');
      this.credits.set('');
      this.reason.set('');
      this.submitted.set(false);
      this.confirming.set(false);
      this.proposedSplit.set(null);
      this.error.set('');
      this.invalidFields.set(new Set());
    });
    effect(() => {
      // While sending, the confirmation stays open until the answer (`save` closes it).
      if (!this.ready() && !this.saving()) this.confirming.set(false);
    });
    effect(() => {
      this.selected();
      this.credits();
      this.reason();
      this.error.set('');
      this.invalidFields.set(new Set());
    });
  }
  t(key: string, params?: Record<string, string | number>): string {
    return this.i18n.t('courseAiCredits.administration.' + key, params);
  }
  isSelected(id: string): boolean {
    return this.selected().includes(id);
  }
  toggle(id: string, checked: boolean): void {
    if (!this.editable() || !this.students().some(student => student.id === id)) return;
    const others = this.selected().filter(selected => selected !== id);
    this.selected.set(checked ? [...others, id] : others);
  }
  /**
   * "Repartir todo en partes iguales": chooses every active student and types the equal share of
   * the available credits, rounded down to tens, then explains the calculation and the leftover.
   * A share of 0 is explained and nothing is filled. The top-up still goes through review and
   * confirmation like any other, and adds to what each student already has.
   */
  splitEqually(): void {
    if (!this.editable() || !this.canSplit()) return;
    const split = equalSplit(this.distributable() ?? '', this.studentIds().length);
    if (!split) return;
    if (split.perStudent !== '0') {
      this.selected.set(this.studentIds());
      this.query.set('');
      this.credits.set(split.perStudent);
      if (!this.reason().trim()) this.reason.set(this.t('splitReason'));
      this.submitted.set(false);
    }
    this.proposedSplit.set(split);
  }
  toggleAll(checked: boolean): void {
    if (!this.editable()) return;
    this.selected.set(checked ? this.studentIds() : []);
    // With everyone chosen there is nothing left to search: the search is cleared and disabled.
    if (checked) this.query.set('');
  }
  clearSelection(): void {
    if (!this.editable()) return;
    this.selected.set([]);
  }
  /**
   * Chooses one student alone, from their row or their detail, and brings the form into view with
   * the amount ready, so the professor does not search again for the student they were looking at.
   *
   * @param id student to choose; only an active student of the roster can receive credits.
   * @returns whether the student was chosen.
   */
  choose(id: string): boolean {
    if (!this.editable() || !this.students().some(student => student.id === id)) return false;
    // Other chosen students are let go, and the status says so instead of dropping them silently.
    this.replacedFor.set(this.selected().some(selected => selected !== id) ? id : null);
    this.selected.set([id]);
    this.query.set('');
    afterNextRender(
      () => {
        const host = this.host.nativeElement;
        host.scrollIntoView?.({ block: 'start' });
        host.querySelector<HTMLInputElement>('[data-credit-amount] input')?.focus({
          preventScroll: true,
        });
      },
      { injector: this.injector },
    );
    return true;
  }
  /**
   * Review stays available while the form is invalid (ui-standardization §8): it shows every error
   * and takes the focus to the first field to fix, instead of a disabled button.
   */
  review(): void {
    this.submitted.set(true);
    if (this.editable() && this.valid()) {
      this.reviewed.set(this.currentCommand());
      this.confirming.set(true);
      return;
    }
    if (this.editable()) this.focusFirstError();
  }
  private focusFirstError(): void {
    afterNextRender(
      () => {
        const host = this.host.nativeElement;
        const selector = this.recipientError()
          ? '.recipients input'
          : this.amountError()
            ? '[data-credit-amount] input'
            : '[data-credit-reason] input';
        host.querySelector<HTMLInputElement>(selector)?.focus();
      },
      { injector: this.injector },
    );
  }
  private currentCommand(): CourseCreditCommand | null {
    const scope = this.scope();
    return scope
      ? {
          subjectId: scope.subjectId,
          cohortId: scope.cohortId,
          studentIds: this.recipients(),
          credits: this.credits(),
          reason: this.reason().trim(),
        }
      : null;
  }
  /**
   * Sends the reviewed top-up. The confirmation stays open, with both buttons disabled, until the
   * service answers (ui-standardization §10), so Esc or Cancelar cannot drop the request.
   */
  save(): void {
    const scope = this.scope();
    const command = this.reviewed();
    if (
      !scope ||
      !command ||
      !this.ready() ||
      (!this.pending() &&
        (!this.valid() || JSON.stringify(command) !== JSON.stringify(this.currentCommand())))
    ) {
      this.confirming.set(false);
      return;
    }
    this.reviewed.set(null);
    const identity = `${scope.subjectId}/${scope.cohortId}`;
    this.saving.set(true);
    this.error.set('');
    this.commands
      .execute(command)
      .pipe(
        finalize(() => {
          this.saving.set(false);
          this.confirming.set(false);
        }),
      )
      .subscribe({
        next: result => {
          if (
            this.destroyRef.destroyed ||
            `${this.scope()?.subjectId}/${this.scope()?.cohortId}` !== identity
          )
            return;
          // The sent values are cleared: the idempotency key is gone after a success, so sending
          // them again would be a new operation, and a repeated top-up would add twice.
          this.selected.set([]);
          this.query.set('');
          this.credits.set('');
          this.reason.set('');
          this.submitted.set(false);
          this.proposedSplit.set(null);
          this.toast.success(this.t('successTitle'), this.successDetail(result));
          this.saved.emit();
        },
        error: (error: unknown) => {
          if (
            this.destroyRef.destroyed ||
            `${this.scope()?.subjectId}/${this.scope()?.cohortId}` !== identity
          )
            return;
          this.invalidFields.set(invalidFieldsOf(error));
          this.error.set(this.commandError(error));
          this.failed.emit();
        },
      });
  }
  /**
   * What the service confirmed, with the amounts it answered: one student and their new total, or
   * how many students received the same credits and the total of the operation.
   */
  private successDetail(result: CreditTopUpResult | CreditBulkTopUpResult): string {
    const locale = this.i18n.locale();
    if ('items' in result)
      return this.t('successMany', {
        credits: formatCreditDecimal(result.items[0]?.delta.credits ?? '', locale),
        count: result.items.length,
        total: formatCreditDecimal(result.totalDelta.credits, locale),
      });
    return this.t('successOne', {
      name: this.names().get(result.studentId) ?? '',
      credits: formatCreditDecimal(result.delta.credits, locale),
      total: formatCreditDecimal(result.allocated.credits, locale),
    });
  }
  /**
   * What a rejected or unanswered command says. The extensions of the contract (available credits,
   * seconds to wait) are optional: each sentence is used only when its value came.
   */
  private commandError(error: unknown): string {
    if (error instanceof TimeoutError) return this.t('timeout');
    const body = errorBody(error);
    const available = problemNumber(body, 'availableCredits');
    if (available !== null && isProblem(body, 'budget_exceeded', 'LLM_ALLOCATION_EXCEEDS_BUDGET'))
      return this.t('budgetExceeded', {
        available: formatCreditDecimal(available, this.i18n.locale()),
      });
    // Same key with another payload, or the same operation still running: it stays pending with
    // its key, and a new key is never made up to send it again.
    const message = isProblem(body, 'idempotency_conflict', 'LLM_IDEMPOTENCY_KEY_REUSED')
      ? this.t('idempotencyConflict')
      : userErrorMessage(error, this.i18n);
    const wait = problemNumber(body, 'retryAfter');
    return wait === null ? message : `${message} ${this.t('retryAfter', { seconds: wait })}`;
  }
}

/** Whether a problem body is the given contract error, by its `error` or its `code`. */
function isProblem(body: Record<string, unknown> | null, error: string, code: string): boolean {
  return body?.['error'] === error || body?.['code'] === code;
}

/**
 * A whole number the service added to a problem, as sent: in camelCase once the interceptor
 * converted the body, in snake_case if it did not, or inside `params`. Never computed here.
 */
function problemNumber(body: Record<string, unknown> | null, name: string): string | null {
  if (!body) return null;
  const params = body['params'];
  const candidates = [
    body[name],
    body[name.replace(/[A-Z]/g, letter => '_' + letter.toLowerCase())],
    typeof params === 'object' && params !== null
      ? (params as Record<string, unknown>)[name]
      : undefined,
  ];
  const value = candidates.find(
    (candidate): candidate is string | number =>
      (typeof candidate === 'string' || typeof candidate === 'number') &&
      /^\d+$/.test(String(candidate)),
  );
  return value === undefined ? null : String(value);
}
