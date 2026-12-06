import { Pipe, PipeTransform, inject } from '@angular/core';

import { colorBlindSafe } from './vision-color';
import { VisionService } from './vision.service';

/**
 * A color chosen by a person (a course or section color): the color itself, or its color
 * blind safe tone while the color blind mode is on. `[style.--cohort-color]="color() | visionColor"`.
 *
 * Impure on purpose: the result depends on the vision mode, which is read from a signal so
 * OnPush/zoneless views refresh when the mode changes.
 */
@Pipe({ name: 'visionColor', standalone: true, pure: false })
export class VisionColorPipe implements PipeTransform {
  private readonly vision = inject(VisionService);

  transform(color: string | null | undefined): string | null {
    // An empty color means "none", like the `|| null` the bindings used before.
    if (!color) return null;
    return this.vision.mode() === 'colorblind' ? colorBlindSafe(color) : color;
  }
}
