import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { GenericFooterLink } from './footer.models';

/** Page footer with a link row and a copyright line. */
@Component({
  selector: 'generic-footer',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './footer.html',
  styleUrl: './footer.css',
})
export class GenericFooter {
  /** Links shown in the footer row. */
  readonly links = input<GenericFooterLink[]>([]);
  /** Copyright line under the links. Empty hides it. */
  readonly copyrightText = input('');
  /** Accessible label of the footer navigation landmark. */
  readonly navLabel = input('Enlaces del pie');

  /** Emits the clicked link. */
  readonly linkClick = output<GenericFooterLink>();

  /** Emits `linkClick`. */
  select(link: GenericFooterLink): void {
    this.linkClick.emit(link);
  }
}
