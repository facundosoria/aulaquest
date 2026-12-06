import { ChangeDetectionStrategy, Component, ElementRef, input, viewChild } from '@angular/core';

import { BackLinkComponent } from '../../../../shared/ui/back-link/back-link.component';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import type { HelpTopic } from '../../../../core/ui/help-hint/help-hint.models';

/**
 * Head of the market editor pages (offers, goals, auctions): a way back to the section they
 * hang from, the page title, an optional help button and a subtitle.
 */
@Component({
  selector: 'app-offer-editor-head',
  standalone: true,
  imports: [BackLinkComponent, HelpHintComponent],
  template: `
    @if (embedded()) {
      <!-- Inside a side panel the panel's own header is the title and the form says what it is for:
           only a line for assistive technology stays, and it is where the focus lands when a
           notice above the form goes away. -->
      <p #heading class="tpi-sr-only" tabindex="-1">{{ subtitle() }}</p>
    } @else {
      <div class="head-block">
        <header>
          @if (backLink(); as link) {
            <app-back-link [to]="link" [label]="backLabel()" />
          }
          <div class="title-with-hint">
            <h1 #heading tabindex="-1">{{ title() }}</h1>
            @if (helpTopic(); as topic) {
              <app-help-hint [topic]="topic" />
            }
          </div>
          @if (subtitle()) {
            <p class="subtitle">{{ subtitle() }}</p>
          }
        </header>
      </div>
    }
  `,
  styleUrl: './offer-editor-head.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class OfferEditorHeadComponent {
  readonly title = input.required<string>();
  readonly subtitle = input('');
  readonly helpTopic = input<HelpTopic | null>(null);
  /** Route of the section this editor hangs from. */
  readonly backLink = input<readonly unknown[] | undefined>(undefined);
  /** Names the destination of the back link ("Volver a Tienda"). */
  readonly backLabel = input('');
  /** Drawn inside a side panel that already carries the title and the way out. */
  readonly embedded = input(false);

  private readonly titleElement = viewChild<ElementRef<HTMLElement>>('heading');

  /** Moves the keyboard focus to the title, for when the control that held it leaves the page. */
  focusTitle(): void {
    this.titleElement()?.nativeElement.focus();
  }
}
