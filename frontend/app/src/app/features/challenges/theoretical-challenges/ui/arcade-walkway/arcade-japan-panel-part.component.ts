import { ChangeDetectionStrategy, Component } from '@angular/core';

/**
 * A piece of the compact panel of Japan: its interior, its roof, its side rails or its footer,
 * cut from the complete artwork so a short question gets a panel of its own height.
 */
@Component({
  selector: 'span[arcadeJapanPanelPart]',
  template: '',
  styleUrl: './arcade-japan-panel-part.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ArcadeJapanPanelPartComponent {}
