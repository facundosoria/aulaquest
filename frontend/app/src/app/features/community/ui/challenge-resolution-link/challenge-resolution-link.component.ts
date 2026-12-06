import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';

import { GenericButtonStyle } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';

/**
 * Names the challenge a resolution post answers. Staff also get a link to its read-only
 * preview; anyone else reads the same text. Presentational: the host resolves the title
 * and decides who may open the challenge. The identifier is never shown.
 */
@Component({
  selector: 'app-challenge-resolution-link',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, GenericButtonStyle, TPipe],
  templateUrl: './challenge-resolution-link.component.html',
  styleUrl: './challenge-resolution-link.component.css',
})
export class ChallengeResolutionLinkComponent {
  private readonly i18n = inject(I18nPort);

  /** Title of the challenge, `null` when it is unknown. */
  readonly title = input<string | null>(null);
  readonly challengeId = input<string | null>(null);
  /** The viewer may open the challenge preview. */
  readonly canLink = input(false);

  protected readonly displayTitle = computed(() => {
    this.i18n.lang();
    const title = this.title()?.trim() ?? '';
    return title.length > 0 ? title : this.i18n.t('community.thread.resolutionUntitled');
  });
}
