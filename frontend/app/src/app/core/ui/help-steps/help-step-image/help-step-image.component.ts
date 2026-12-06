import { ChangeDetectionStrategy, Component, computed, effect, inject, input } from '@angular/core';

import { GenericSkeleton } from '@2026-p4-fe/ui';

import { TPipe } from '../../../i18n';
import { HelpStepImageService } from '../help-step-image.service';
import { HelpStepImage, thumbnailCrop } from '../help-steps.models';

// TODO(ui-kit#507): replace with GenericStepsCarousel once its steps take inline bold, details and an app-rendered image
@Component({
  selector: 'app-help-step-image',
  standalone: true,
  imports: [GenericSkeleton, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './help-step-image.component.html',
  styleUrl: './help-step-image.component.css',
})
export class HelpStepImageComponent {
  readonly image = input.required<HelpStepImage>();
  readonly mode = input<'thumbnail' | 'full'>('thumbnail');
  private readonly images = inject(HelpStepImageService);
  protected readonly source = computed(() => this.images.sources().get(this.image().id));
  protected readonly crop = computed(() => thumbnailCrop(this.image(), this.mode() === 'full'));
  /** Id the effect last ran for: a failed download is retried once per new id, never in a loop. */
  private shownId: string | null = null;
  /**
   * Downloads the image when the component starts showing it, retrying a download that failed
   * before (the person may be opening it again), and again when the service forgets it while it is
   * still shown. A failure that happens while it is shown is not retried here, so a persistent 500
   * cannot loop. The effect follows only this image's state, not the whole map.
   */
  protected readonly preload = effect(() => {
    const id = this.image().id;
    const source = this.source();
    const isNewId = id !== this.shownId;
    this.shownId = id;
    if (source === undefined || (isNewId && source.status === 'failed')) this.images.preload(id);
  });
}
