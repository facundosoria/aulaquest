import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  input,
  model,
  output,
  viewChild,
} from '@angular/core';
import { GenericBadge } from '../badge/badge';
import { useDialogFocus } from '../modal/dialog-focus';
import { GenericCoinCounter } from '../coin-counter/coin-counter';
import { GenericProgress } from '../progress/progress';
import { GenericCourseBadge, GenericCourseTone } from './course-modal.models';

/**
 * Course highlight modal: kicker, title, lives, coins, badges, progress and a single action.
 * Closes on backdrop click and on Escape, unless `dismissable` is false.
 */
@Component({
  selector: 'generic-course-modal',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericBadge, GenericCoinCounter, GenericProgress],
  templateUrl: './course-modal.html',
  styleUrl: './course-modal.css',
  host: {
    '(document:keydown.escape)': 'close()',
  },
})
export class GenericCourseModal {
  /** Open state (two-way). */
  readonly open = model(false);
  /** Accent colour of the modal. */
  readonly tone = input<GenericCourseTone>('celeste');
  /** Small line above the title. Empty hides it. */
  readonly kicker = input('');
  readonly title = input('');
  readonly subtitle = input('');
  /** Lives currently held. */
  readonly lives = input(0);
  /** Total lives drawn, filled or empty. */
  readonly maxLives = input(3);
  /** Coin balance. `null` hides the counter. */
  readonly coins = input<number | null>(null);
  /** Badges listed under the subtitle. */
  readonly badges = input<GenericCourseBadge[]>([]);
  readonly progressLabel = input('Progreso del curso');
  readonly progressValue = input(0);
  readonly progressMax = input(100);
  readonly actionLabel = input('Ver curso');
  /** Whether the backdrop and Escape can close the modal. */
  readonly dismissable = input(true);
  readonly closeLabel = input('Cerrar');

  /** Emits when the main action is pressed. */
  readonly actionClick = output<void>();
  /** Emits after the modal closes. */
  readonly closed = output<void>();

  private readonly panel = viewChild<ElementRef<HTMLElement>>('panel');

  constructor() {
    useDialogFocus(this.panel);
  }

  /** Closes the modal and emits `closed`, unless it is closed already or not dismissable. */
  close(): void {
    if (!this.open() || !this.dismissable()) return;
    this.open.set(false);
    this.closed.emit();
  }

  /** Handles a backdrop click. */
  onBackdrop(): void {
    this.close();
  }

  /** Emits `actionClick`. */
  onAction(): void {
    this.actionClick.emit();
  }
}
