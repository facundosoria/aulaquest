import {
  ChangeDetectionStrategy,
  Component,
  booleanAttribute,
  computed,
  input,
  viewChild,
} from '@angular/core';

import { GenericMascot } from '@2026-p4-fe/ui';
import type { GenericMascotKind } from '@2026-p4-fe/ui';

import { MascotKind, MascotMood } from '../../mascot/mascot.models';

/**
 * The mascot an organization picked. It takes the same inputs as `generic-mascot` plus the `kind`
 * and renders nothing for `NONE`. The drawings live in the UI kit: a new mascot is added there and
 * nothing here changes.
 */
@Component({
  selector: 'app-platform-mascot',
  standalone: true,
  imports: [GenericMascot],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './platform-mascot.component.html',
  styleUrl: './platform-mascot.component.css',
})
export class PlatformMascotComponent {
  readonly kind = input.required<MascotKind>();
  readonly mood = input<MascotMood>('idle');
  /** Shows the arms gripping the card edge while the card spins. */
  readonly hanging = input(false);
  /** Shown on its own in a layout, not peeking over a card. */
  readonly inline = input(false, { transform: booleanAttribute });

  /** The drawing to show, or `null` when the organization has no mascot. */
  protected readonly drawing = computed<GenericMascotKind | null>(() => {
    const kind = this.kind();
    return kind === 'NONE' ? null : kind;
  });

  private readonly mascot = viewChild(GenericMascot);

  /** Looks at the point of `field` where the typed text currently ends. */
  lookAtField(field: HTMLInputElement): void {
    this.mascot()?.lookAtField(field);
  }
}
