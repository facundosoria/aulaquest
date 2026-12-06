import { ChangeDetectionStrategy, Component, input } from '@angular/core';

import { GenericIcon, GenericIconName } from '@2026-p4-fe/ui';

import { HelpTone } from '../../data-access/help-guides';

/** Folder of the illustrations of the guides, relative to the base href. */
const SCHEMES_PATH = 'assets/help/schemes/';

/**
 * Tinted panel of a guide: its scheme with the icon in a badge on the corner, or only the large icon
 * when the guide has no art. Decorative: the title of the guide always carries the meaning. The
 * parent sizes it (width, height or aspect ratio, radius) and may set `--badge-size` and
 * `--badge-gap`.
 */
@Component({
  selector: 'app-help-guide-art',
  imports: [GenericIcon],
  template: `
    @if (scheme(); as file) {
      <img class="scheme" [src]="schemesPath + file" alt="" />
      @if (icon(); as name) {
        <span class="badge"><generic-icon [name]="name" [size]="20" /></span>
      }
    } @else if (icon(); as name) {
      <generic-icon class="art" [name]="name" [size]="40" />
    }
  `,
  styleUrl: './help-guide-art.component.css',
  host: { 'aria-hidden': 'true', '[attr.data-tone]': 'tone()' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class HelpGuideArtComponent {
  readonly tone = input<HelpTone>('info');
  readonly icon = input<GenericIconName | undefined>();
  /** File name of the illustration under `assets/help/schemes/`. */
  readonly scheme = input<string | null | undefined>(null);
  protected readonly schemesPath = SCHEMES_PATH;
}
