import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { GenericButton, GenericCard, GenericDisclosure, GenericSelect } from '@2026-p4-fe/ui';
import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  IntegrityReviewEvent,
  IntegrityReviewSnapshot,
} from '../data-access/integrity-review.models';

/**
 * The student's answer as the last capture holds it. The earlier captures stay one choice away
 * under a disclosure, and only when they differ from each other.
 */
@Component({
  selector: 'app-integrity-snapshot-player',
  standalone: true,
  imports: [TPipe, GenericButton, GenericCard, GenericDisclosure, GenericSelect],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <generic-card padding="md">
      <div class="snapshot-player">
        @if (isViewingLast()) {
          <p class="caption">{{ 'integrity.answer.last' | t }}</p>
        } @else {
          <p class="caption notice" role="status">
            <span>
              {{
                'integrity.player.viewing' | t: { n: viewIndex() + 1, total: snapshots().length }
              }}
            </span>
            <generic-button variant="ghost" size="sm" (click)="showLast()">
              {{ 'integrity.player.backToLast' | t }}
            </generic-button>
          </p>
        }
        <div class="answer" aria-live="polite">
          @if (currentText().before) {
            <span>{{ currentText().before }}</span>
          }
          @if (currentText().pasted) {
            <mark>{{ currentText().pasted }}</mark>
          }
          @if (currentText().after) {
            <span>{{ currentText().after }}</span>
          }
          @if (!currentText().full) {
            <span>{{ 'integrity.player.noSnapshots' | t }}</span>
          }
        </div>
        @if (hasHistory()) {
          <generic-disclosure class="history" [title]="'integrity.player.toggle' | t">
            <generic-select
              [label]="'integrity.player.pick' | t"
              [options]="captureOptions()"
              [value]="selectedValue()"
              (valueChange)="choose($event)"
            />
          </generic-disclosure>
        }
      </div>
    </generic-card>
  `,
  styleUrls: ['./integrity-snapshot-player.component.css'],
})
export class IntegritySnapshotPlayerComponent {
  private readonly i18n = inject<I18nPort>(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  readonly snapshots = input.required<readonly IntegrityReviewSnapshot[]>();
  readonly events = input<readonly IntegrityReviewEvent[]>([]);

  /** Index of the capture the teacher chose; `null` means the last one, which is the default. */
  private readonly selected = signal<number | null>(null);
  readonly lastIndex = computed(() => Math.max(0, this.snapshots().length - 1));
  readonly viewIndex = computed(() =>
    Math.min(this.selected() ?? this.lastIndex(), this.lastIndex()),
  );
  readonly isViewingLast = computed(() => this.viewIndex() === this.lastIndex());
  readonly selectedValue = computed(() => String(this.viewIndex()));

  private readonly readableSnapshots = computed(() =>
    this.snapshots().map(item => ({ ...item, text: readableAnswer(item.text) })),
  );

  /** Earlier captures are worth a choice only when at least two of them differ. */
  readonly hasHistory = computed(
    () => new Set(this.readableSnapshots().map(item => item.text)).size > 1,
  );

  readonly captureOptions = computed(() => {
    this.i18n.lang();
    const total = this.snapshots().length;
    return this.snapshots().map((item, index) => ({
      value: String(index),
      label: this.i18n.t('integrity.player.capture', {
        n: index + 1,
        total,
        time: item.clientTs ? this.regionalFormat.time(item.clientTs) : '--:--',
      }),
    }));
  });

  readonly currentText = computed(() => {
    const snapshots = this.readableSnapshots();
    const snapshot = snapshots[this.viewIndex()];
    const text = snapshot?.text ?? '';
    const paste = this.events()
      .filter(
        event =>
          event.type === 'PASTE' &&
          event.data['internal'] === false &&
          snapshot &&
          snapshot.seq > event.seq,
      )
      .at(-1);
    const count = Number(paste?.data['length'] ?? 0);
    const previous = paste
      ? snapshots.filter(item => item.seq < paste.seq).at(-1)?.text
      : undefined;
    if (previous !== undefined && count > 0) {
      const prefix = commonPrefix(previous, text);
      const suffix = commonSuffix(previous, text, prefix);
      const insertedLength = text.length - prefix - suffix;
      if (insertedLength > 0)
        return {
          before: text.slice(0, prefix),
          pasted: text.slice(prefix, prefix + insertedLength),
          after: text.slice(prefix + insertedLength),
          full: text,
        };
    }
    const start = Math.max(0, text.length - (Number.isFinite(count) ? count : 0));
    return {
      before: text.slice(0, start),
      pasted: count > 0 ? text.slice(start) : '',
      after: '',
      full: text,
    };
  });

  choose(value: string): void {
    const index = Number(value);
    this.selected.set(index === this.lastIndex() ? null : index);
  }

  showLast(): void {
    this.selected.set(null);
  }
}

const commonPrefix = (left: string, right: string): number => {
  let index = 0;
  while (index < left.length && index < right.length && left[index] === right[index]) index++;
  return index;
};

const commonSuffix = (left: string, right: string, prefix: number): number => {
  let count = 0;
  while (
    count < left.length - prefix &&
    count < right.length - prefix &&
    left[left.length - 1 - count] === right[right.length - 1 - count]
  )
    count++;
  return count;
};

/**
 * The answer as the student wrote it. The capture keeps the draft answer as it is stored, so an
 * open or numeric answer arrives as JSON (`{"answer":"…"}`, `{"value":3}`); the professor reads
 * its values. A snapshot cut by the size limit is no longer valid JSON and is shown as it came.
 */
export function readableAnswer(text: string): string {
  let parsed: unknown;
  try {
    parsed = JSON.parse(text);
  } catch {
    return text;
  }
  const values: string[] = [];
  const collect = (value: unknown): void => {
    if (value === null || value === undefined) return;
    if (typeof value === 'object') Object.values(value).forEach(collect);
    else if (typeof value === 'string') values.push(value);
    else if (typeof value === 'number' || typeof value === 'boolean') values.push(String(value));
  };
  collect(parsed);
  return values.join(' · ');
}
