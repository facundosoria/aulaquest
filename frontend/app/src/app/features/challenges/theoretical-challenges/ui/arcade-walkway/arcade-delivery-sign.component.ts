import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { GenericButtonStyle } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';
import { ArcadeSpaceFrameComponent } from './arcade-space-frame.component';
import { ArcadeMeadowFrameComponent } from './arcade-meadow-frame.component';
import { ArcadePirateFrameComponent } from './arcade-pirate-frame.component';
import { ArcadeSignButtonComponent } from './arcade-sign-button.component';
import { isPlaqueScene } from './arcade-sign-scene';
import { ArcadeSignTitleComponent } from './arcade-sign-title.component';
import { SentCheckComponent } from '../sent-check/sent-check.component';

/** The steps of a delivery the sign goes through: asking, on its way, done. */
export type DeliveryPhase = 'confirm' | 'sending' | 'sent';

/**
 * The one sign of a delivery in the arcade: it asks "Entregar", then says the attempt is on its
 * way and, once it arrived, shows the green tick and says so. It is the same board in the scene's
 * colors (SceneSign) as the sign of the end, so the delivery does not break the theme.
 */
@Component({
  selector: 'section[arcadeDeliverySign]',
  imports: [
    GenericButtonStyle,
    SentCheckComponent,
    TPipe,
    ArcadePirateFrameComponent,
    ArcadeMeadowFrameComponent,
    ArcadeSpaceFrameComponent,
    ArcadeSignButtonComponent,
    ArcadeSignTitleComponent,
  ],
  templateUrl: './arcade-delivery-sign.component.html',
  styleUrl: './arcade-delivery-sign.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    '[attr.role]': "phase() === 'confirm' ? 'alertdialog' : 'status'",
    '[class.sent]': "phase() === 'sent'",
    '[attr.data-scene]': 'scene()',
    '[class.plaque]': 'plaque()',
    'aria-labelledby': 'delivery-sign-title',
  },
})
export class ArcadeDeliverySignComponent {
  readonly themedActions = input(false);
  /** The key of the scene, which the skins of the board, its title and its buttons follow. */
  readonly scene = input<string | null>(null);
  readonly pirate = input(false);
  readonly meadow = input(false);
  readonly space = input(false);
  readonly phase = input.required<DeliveryPhase>();
  /** How many questions have no answer yet; the sign warns about them. */
  readonly pendingCount = input(0);
  /** H-59: no question is answered at all, so the sign says the attempt would go out empty. */
  readonly noneAnswered = input(false);
  readonly dismissed = output<void>();
  readonly confirm = output<void>();
  readonly seeResult = output<void>();

  /** The desert, the city, the cemetery and the snow hang a plaque instead of a board. */
  protected readonly plaque = computed(() => isPlaqueScene(this.scene()));

  protected readonly titleKey = computed(() => {
    switch (this.phase()) {
      case 'confirm':
        return 'arcadeWalkway.exitTitle';
      case 'sending':
        return 'theoretical.attempt.sent.sendingTitle';
      default:
        return 'theoretical.attempt.sent.title';
    }
  });
}
