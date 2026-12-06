import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  inject,
  input,
  signal,
} from '@angular/core';

import { TPipe } from '../../../../../core/i18n';
import { GenerationRequestStatus } from '../../data-access/question-generator.models';

/** The bar never claims it is done: the last stretch is for the real «Listo». */
export const PROGRESS_CEILING = 99;
/** While the request waits in the queue the bar holds back, so it does not promise too much. */
export const QUEUED_CEILING = 30;
/** Seconds the curve takes to cover about two thirds of the way: fast at first, slower and slower. */
const EASE_SECONDS = 90;
const TICK_MS = 500;

/**
 * Percentage shown for a request that is `elapsedSeconds` old. It rises quickly and then slows
 * down, never going past 99 %, so the wait feels like it is almost over without lying about «Listo».
 */
export const progressPercent = (
  elapsedSeconds: number,
  status: GenerationRequestStatus,
): number => {
  const seconds = Math.max(0, elapsedSeconds);
  const eased = PROGRESS_CEILING * (1 - Math.exp(-seconds / EASE_SECONDS));
  const ceiling = status === 'PENDING' ? QUEUED_CEILING : PROGRESS_CEILING;
  return Math.min(ceiling, Math.floor(eased));
};

/**
 * The bar of a request being written: it fills from empty, goes from yellow to green as it rises
 * and says its percentage. It is a sense of progress, not a measure: the service reports no
 * percentage, only the status.
 */
@Component({
  selector: 'app-generation-progress',
  imports: [TPipe],
  template: `
    <div class="head">
      <span class="label" [id]="labelId">{{ 'theoretical.generator.progressLabel' | t }}</span>
      <span class="percent" aria-hidden="true">{{ percent() }}%</span>
    </div>
    <div
      class="track"
      role="progressbar"
      [attr.aria-labelledby]="labelId"
      aria-valuemin="0"
      aria-valuemax="100"
      [attr.aria-valuenow]="percent()"
    >
      <div class="fill" [style.width.%]="percent()" [style.--mix]="percent()"></div>
    </div>
  `,
  styleUrl: './generation-progress.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GenerationProgressComponent {
  /** When the request was made: the bar keeps its place when the page is opened again. */
  readonly createdAt = input<string | undefined>(undefined);
  readonly status = input.required<GenerationRequestStatus>();

  protected readonly labelId = `generation-progress-${Math.random().toString(36).slice(2, 8)}`;

  private readonly mountedAt = Date.now();
  private readonly now = signal(Date.now());
  private readonly highest = signal(0);

  /** Never goes back, even if a later status lowers the ceiling or the clock jumps. */
  protected readonly percent = computed(() => {
    const created = Date.parse(this.createdAt() ?? '');
    const start = Number.isNaN(created) ? this.mountedAt : Math.min(created, this.mountedAt);
    const next = progressPercent((this.now() - start) / 1000, this.status());
    return Math.max(this.highest(), next);
  });

  constructor() {
    const timer = setInterval(() => {
      this.highest.set(this.percent());
      this.now.set(Date.now());
    }, TICK_MS);
    inject(DestroyRef).onDestroy(() => clearInterval(timer));
  }
}
