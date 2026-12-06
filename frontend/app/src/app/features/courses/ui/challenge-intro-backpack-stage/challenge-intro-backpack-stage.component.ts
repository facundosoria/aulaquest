import { isPlatformBrowser } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  PLATFORM_ID,
  signal,
  untracked,
} from '@angular/core';

import { I18nPort } from '../../../../core/i18n';
import type {
  BackpackTone,
  CourseBackpack,
} from '../../../accounting/data-access/accounting.models';
import { buildBackpackModel } from '../../../accounting/ui/accounting-backpack/backpack-model';
import { ItemViewer3dComponent } from '../../../accounting/ui/item-viewer-3d/item-viewer-3d.component';
import type { ItemModelBuilder } from '../../../accounting/ui/item-viewer-3d/item-viewer-3d.component';

const TONE_TOKENS: Record<BackpackTone, string> = {
  red: 'var(--accent-danger-fill)',
  green: 'var(--accent-success-fill)',
  cyan: 'var(--accent-secondary-fill)',
  gold: 'var(--accent-gold-fill)',
  magenta: 'var(--accent-primary-fill)',
};

/** Opens the course backpack in 3D, with a CSS fallback when the viewer cannot open. */
@Component({
  selector: 'app-challenge-intro-backpack-stage',
  imports: [ItemViewer3dComponent],
  templateUrl: './challenge-intro-backpack-stage.component.html',
  styleUrl: './challenge-intro-backpack-stage.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChallengeIntroBackpackStageComponent {
  readonly backpack = input.required<CourseBackpack>();
  readonly courseName = input.required<string>();
  readonly active = input(false);
  readonly opened = output<void>();

  private readonly platformId = inject(PLATFORM_ID);
  private readonly i18n = inject(I18nPort);
  protected readonly fallback = signal(false);
  protected readonly toneColor = computed(() => {
    const tone = this.backpack().tone;
    return tone ? TONE_TOKENS[tone] : 'var(--accent-primary-fill)';
  });
  protected readonly model = computed((): ItemModelBuilder => {
    const backpack = this.backpack();
    return theme => buildBackpackModel(backpack, theme);
  });
  protected readonly label = computed(() => {
    this.i18n.lang();
    return this.i18n.t('accounting.inventory.backpackOf', { course: this.courseName() });
  });
  private completed = false;

  constructor() {
    effect(onCleanup => {
      if (!this.active()) {
        this.completed = false;
        untracked(() => this.fallback.set(false));
        return;
      }

      if (
        !isPlatformBrowser(this.platformId) ||
        window.matchMedia?.('(prefers-reduced-motion: reduce)').matches
      ) {
        untracked(() => this.useFallback(true));
        return;
      }

      const timer = setTimeout(() => this.useFallback(), 3_000);
      onCleanup(() => clearTimeout(timer));
    });
  }

  protected useFallback(immediate = false): void {
    if (this.completed || !this.active()) return;
    this.fallback.set(true);
    if (immediate) this.finishOpening();
  }

  protected viewerOpened(): void {
    this.finishOpening();
  }

  private finishOpening(): void {
    if (this.completed || !this.active()) return;
    this.completed = true;
    this.opened.emit();
  }
}
