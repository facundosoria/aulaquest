import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

/** Shape of a loading placeholder. */
export type SkeletonVariant = 'text' | 'title' | 'avatar' | 'card';

/** Pulsing placeholder that anticipates the layout of content while it loads. */
@Component({
  selector: 'generic-skeleton',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './skeleton.html',
  styleUrl: './skeleton.css',
  host: { 'aria-hidden': 'true' },
})
export class GenericSkeleton {
  readonly variant = input<SkeletonVariant>('text');
  /** Number of text lines (variant `text` only); the last one is shorter. */
  readonly lines = input(1);
  readonly lineList = computed(() =>
    Array.from({ length: Math.max(1, this.lines()) }, (_, i) => i),
  );
}
