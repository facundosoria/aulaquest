import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  Injector,
  input,
  output,
} from '@angular/core';

import { GenericButton, GenericCallout, GenericTextarea } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';
import { Reanalysis } from '../../data-access/manual-correction.models';

/**
 * The new AI analysis of one answer's suggestion, inside its AI card: where the last one stands,
 * the action to ask for another one with an optional context for the AI, and why it cannot be
 * asked for once the limit is reached.
 *
 * Presentational (AGENTS.md §2): the page owns whether the panel is open, what is typed, the
 * error and the request itself.
 */
@Component({
  selector: 'app-correction-reanalysis',
  imports: [GenericButton, GenericCallout, GenericTextarea, TPipe],
  templateUrl: './correction-reanalysis.component.html',
  styleUrl: './correction-reanalysis.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CorrectionReanalysisComponent {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  /** The new analyses of the answer; null from a service that does not offer them. */
  readonly reanalysis = input.required<Reanalysis | null>();
  /** Whether the person may act on this answer: may correct, and the answer still waits for a grade. */
  readonly canAct = input(false);
  /** Whether the panel with the context is open. */
  readonly open = input(false);
  /** What the professor wrote for the AI. */
  readonly context = input('');
  /** The longest context the service keeps. */
  readonly maxContextLength = input.required<number>();
  /** Why the last request failed, if it did. */
  readonly error = input('');
  /** This answer's request is on its way. */
  readonly sending = input(false);
  /** Some request of the page is on its way: nothing else is sent meanwhile. */
  readonly busy = input(false);
  /** The page stopped reading a running analysis: it is taking longer than expected. */
  readonly stalled = input(false);
  /** Whether the action that opens the panel shows here; off when the page puts it elsewhere. */
  readonly showRequest = input(true);

  readonly openChange = output<boolean>();
  readonly contextChange = output<string>();
  readonly submitted = output<void>();
  /** Asks the page to read where the running analysis stands now. */
  readonly refreshed = output<void>();

  protected readonly status = computed(() => this.reanalysis()?.status ?? null);

  /** The action shows only when the service says a new analysis would be accepted. */
  protected readonly requestable = computed(
    () => this.canAct() && this.reanalysis()?.available === true,
  );

  /** The limit is the one reason told in words: the others simply hide the action. */
  protected readonly limitReached = computed(() => {
    const reanalysis = this.reanalysis();
    return (
      this.canAct() &&
      !!reanalysis &&
      !reanalysis.available &&
      reanalysis.unavailableReason === 'LIMIT_REACHED'
    );
  });

  /** Opens the panel and puts the focus on the context. */
  protected start(): void {
    this.openChange.emit(true);
    this.focusAfterRender('textarea');
  }

  /** Closes the panel and gives the focus back to the action that opened it. */
  protected cancel(): void {
    this.openChange.emit(false);
    this.focusAfterRender('[data-reanalysis-request] button');
  }

  private focusAfterRender(selector: string): void {
    afterNextRender(() => this.host.nativeElement.querySelector<HTMLElement>(selector)?.focus(), {
      injector: this.injector,
    });
  }
}
