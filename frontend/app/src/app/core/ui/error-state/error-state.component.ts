import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericButton, GenericEmptyState, GenericEmptyStateAppearance } from '@2026-p4-fe/ui';

/**
 * Error of a region that has nothing else to show: a failed load or a denied access. It wraps
 * `GenericEmptyState` in `role="alert"`, so the error is announced as it appears, and puts the
 * retry and the way out in the same place on every screen.
 *
 * Texts arrive already translated, so the component does not depend on any feature's keys:
 *
 * ```html
 * <app-error-state
 *   [title]="'x.error.title' | t"
 *   [description]="'x.error.description' | t"
 *   [retryLabel]="'x.error.retry' | t"
 *   (retry)="resource.reload()"
 * >
 *   <a stateAction genericButton variant="primary" size="sm" routerLink="/x">{{ 'x.back' | t }}</a>
 *   <p>{{ 'x.error.contactSupport' | t }}</p>
 * </app-error-state>
 * ```
 *
 * - `retryLabel`: shows the retry button; leave it out for a 403 or 404, where retrying is useless.
 * - `[stateAction]` content: the way out next to the retry (back to a list, clear filters).
 * - Any other content goes under the state, e.g. what to do if the problem persists. Never print a
 *   raw technical identifier there (request id, trace id, UUID): the user cannot act on it. If the
 *   team needs a reference, show a short, translated incident code, not the id of the request.
 *
 * When one section fails but other data stays on screen, use `GenericCallout tone="danger"`
 * instead of this component.
 *
 * TODO(ui-kit K7): `GenericEmptyState` will take an error tone and the `role="alert"` itself;
 * then this wrapper only sets the tone.
 */
@Component({
  selector: 'app-error-state',
  imports: [GenericButton, GenericEmptyState],
  template: `
    <div class="error-state" role="alert">
      <generic-empty-state
        [appearance]="appearance()"
        [title]="title()"
        [description]="description()"
      >
        <div action class="actions">
          @if (retryLabel(); as label) {
            <generic-button
              variant="ghost"
              size="sm"
              [disabled]="retryDisabled()"
              (click)="!retryDisabled() && retry.emit()"
            >
              {{ label }}
            </generic-button>
          }
          <ng-content select="[stateAction]" />
        </div>
      </generic-empty-state>
      <ng-content />
    </div>
  `,
  styleUrl: './error-state.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ErrorStateComponent {
  /** Left empty when the container already names the failure, e.g. the heading of a card. */
  readonly title = input<string>('');
  readonly description = input.required<string>();
  /** `plain` drops the dashed frame, for a container that already frames the content. */
  readonly appearance = input<GenericEmptyStateAppearance>('boxed');
  /** Text of the retry button; without it no retry is offered. */
  readonly retryLabel = input<string | null>(null);
  /** Keeps the retry disabled, e.g. while the server asks to wait. */
  readonly retryDisabled = input(false);
  readonly retry = output<void>();
}
