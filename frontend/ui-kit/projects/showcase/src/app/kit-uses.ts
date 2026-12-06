import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { COMPONENTS } from './components';

/**
 * Lists the library components a showcase section uses. Each one expands to say when to use it,
 * show a usage example and link to its doc.
 */
@Component({
  selector: 'tpi-uses',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './kit-uses.html',
})
export class KitUses {
  /** Selectors (`generic-badge`) or directive names (`genericIconButton`) used in the section. */
  readonly components = input.required<string[]>();

  protected readonly items = computed(() =>
    this.components()
      .map(selector => COMPONENTS[selector])
      .filter(info => !!info),
  );
}
