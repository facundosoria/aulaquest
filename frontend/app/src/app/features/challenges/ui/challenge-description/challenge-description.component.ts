import {
  ChangeDetectionStrategy,
  Component,
  ViewEncapsulation,
  computed,
  effect,
  inject,
  input,
} from '@angular/core';
import { DomSanitizer, SafeHtml } from '@angular/platform-browser';

import { GenericCallout } from '@2026-p4-fe/ui';

import { LoggerService } from '../../../../core/logger/logger.service';
import { TPipe } from '../../../../core/i18n';
import { normalizeDescriptionChecked } from '../../utils/challenge-html.util';

/**
 * A challenge description as rich text, for the screens that only show it.
 *
 * The create page stores sanitized HTML; descriptions saved before it are plain text and are
 * turned into paragraphs. Either way the markup goes through the challenge sanitizer here
 * (DOMPurify with an allow-list of tags and of inline CSS properties: no scripts, handlers,
 * images, `url()` or positioning), and `sanitizeDescriptionHtml` refuses any output that does not
 * survive a second sanitization unchanged (mXSS guard).
 *
 * It is then bound as trusted, a decision taken on purpose. Angular's own sanitizer strips every
 * `style` attribute, and it cannot keep them: it also drops `data-*` attributes, so a style map by
 * position or attribute would depend on both parsers building the same tree, and a mismatch would
 * put a style on the wrong node. Re-applying styles through CSSOM after the render would also
 * need a second render pass per description. The allow-list has no namespace-switching element
 * (`svg`, `math`), no `noscript`, `style`, `template` or form control, which is where mXSS lives.
 * The repo does not enforce Trusted Types. Never bind anything here that did not go through
 * `normalizeDescription`.
 *
 * ```html
 * <app-challenge-description [description]="challenge().description" />
 * ```
 */
@Component({
  selector: 'app-challenge-description',
  imports: [GenericCallout, TPipe],
  template: `
    @if (rejected()) {
      <generic-callout
        tone="warning"
        density="compact"
        [live]="true"
        data-testid="description-as-text"
      >
        {{ 'challenges.descriptionShownAsText' | t }}
      </generic-callout>
    }
    <div class="challenge-description-html" [innerHTML]="html()"></div>
  `,
  styleUrl: './challenge-description.component.css',
  // The markup arrives through [innerHTML], so Angular cannot add this component's scoping
  // attribute to it. Every rule in the stylesheet starts with the host selector instead.
  encapsulation: ViewEncapsulation.None,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChallengeDescriptionComponent {
  readonly description = input<string | null | undefined>('');

  private readonly sanitizer = inject(DomSanitizer);
  private readonly logger = inject(LoggerService);

  private readonly rendered = computed(() => normalizeDescriptionChecked(this.description() ?? ''));

  readonly html = computed<SafeHtml>(() =>
    this.sanitizer.bypassSecurityTrustHtml(this.rendered().html),
  );

  /** The markup did not pass the mXSS guard: the student sees only its text, with a notice. */
  readonly rejected = computed(() => this.rendered().rejected);

  /** The content is not logged: it is the very thing that was refused. */
  private readonly reportRejection = effect(() => {
    if (this.rejected()) {
      this.logger.error('Challenge description refused by the mXSS guard and shown as text', {
        length: (this.description() ?? '').length,
      });
    }
  });
}
