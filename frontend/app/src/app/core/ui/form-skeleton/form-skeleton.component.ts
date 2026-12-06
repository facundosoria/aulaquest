import { booleanAttribute, ChangeDetectionStrategy, Component, input } from '@angular/core';

import { GenericCard, GenericSkeleton } from '@2026-p4-fe/ui';

import { FormStepsSkeletonComponent } from './form-steps-skeleton.component';

/** Shape of the creation screen the placeholder anticipates. */
export type FormSkeletonLayout = 'split' | 'form' | 'editor' | 'source';

/**
 * Loading placeholder of a creation screen. It draws the cards and the fields of the screen with
 * `GenericSkeleton` blocks, so the page does not jump when the form arrives, and it announces
 * the loading once through a `status` region (the blocks themselves are `aria-hidden`).
 *
 * - `split`: a narrow card beside a wide one (the challenge step: node look + definition).
 * - `form`: one card with a heading and its fields (content node, subsection).
 * - `editor`: a title row and a tall editing pane (the HTML page).
 * - `source`: a source card with its fields and a list under it (the repository selection).
 *
 * Use `showSteps` / `showActions` when the real screen has its step strip or its buttons in the body; when the strip lives in the
 * page header, project `<app-form-steps-skeleton actions />` there instead.
 *
 * TODO(ui-kit#582): replace with `GenericFormSkeleton` / `GenericStepsSkeleton` once the kit ships them.
 *
 * ```html
 * <app-form-skeleton layout="form" [label]="'x.loading' | t" />
 * ```
 */
@Component({
  selector: 'app-form-skeleton',
  imports: [FormStepsSkeletonComponent, GenericCard, GenericSkeleton],
  template: `
    <div class="form-skeleton" role="status" aria-busy="true">
      <span class="tpi-sr-only">{{ label() }}</span>

      @if (showSteps()) {
        <app-form-steps-skeleton [count]="steps()" />
      }

      @switch (layout()) {
        @case ('split') {
          <div class="split">
            <generic-card padding="md">
              <div class="stack" aria-hidden="true">
                <generic-skeleton variant="title" />
                <div class="control"><generic-skeleton variant="text" /></div>
                <div class="icons">
                  @for (n of iconSlots; track n) {
                    <generic-skeleton variant="avatar" />
                  }
                </div>
                <generic-skeleton variant="card" />
              </div>
            </generic-card>
            <generic-card padding="md">
              <div class="stack" aria-hidden="true">
                <generic-skeleton variant="title" />
                <div class="field">
                  <div class="caption"><generic-skeleton variant="text" /></div>
                  <div class="control"><generic-skeleton variant="text" /></div>
                </div>
                <div class="field">
                  <div class="caption"><generic-skeleton variant="text" /></div>
                  <div class="control area"><generic-skeleton variant="text" [lines]="4" /></div>
                </div>
                <div class="row">
                  <div class="field">
                    <div class="caption"><generic-skeleton variant="text" /></div>
                    <div class="control"><generic-skeleton variant="text" /></div>
                  </div>
                  <div class="field">
                    <div class="caption"><generic-skeleton variant="text" /></div>
                    <div class="control"><generic-skeleton variant="text" /></div>
                  </div>
                </div>
              </div>
            </generic-card>
          </div>
        }
        @case ('editor') {
          <div class="stack" aria-hidden="true">
            <div class="row editor-head">
              <div class="field">
                <div class="caption"><generic-skeleton variant="text" /></div>
                <div class="control"><generic-skeleton variant="text" /></div>
              </div>
              <div class="control action"><generic-skeleton variant="text" /></div>
            </div>
            <generic-card padding="md">
              <div class="stack">
                <div class="pane-head">
                  <div class="wide"><generic-skeleton variant="title" /></div>
                  <div class="control segmented"><generic-skeleton variant="text" /></div>
                </div>
                <div class="control editor-pane">
                  <generic-skeleton variant="text" [lines]="10" />
                </div>
              </div>
            </generic-card>
          </div>
        }
        @case ('source') {
          <div class="stack" aria-hidden="true">
            <generic-card padding="md">
              <div class="stack">
                <generic-skeleton variant="title" />
                <div class="row">
                  <div class="field">
                    <div class="caption"><generic-skeleton variant="text" /></div>
                    <div class="control"><generic-skeleton variant="text" /></div>
                  </div>
                  <div class="field">
                    <div class="caption"><generic-skeleton variant="text" /></div>
                    <div class="control"><generic-skeleton variant="text" /></div>
                  </div>
                </div>
              </div>
            </generic-card>
            <generic-card padding="md">
              <div class="stack">
                <generic-skeleton variant="title" />
                <generic-skeleton variant="text" [lines]="6" />
              </div>
            </generic-card>
          </div>
        }
        @default {
          <generic-card padding="md">
            <div class="stack" aria-hidden="true">
              <generic-skeleton variant="title" />
              <div class="field">
                <div class="caption"><generic-skeleton variant="text" /></div>
                <div class="control"><generic-skeleton variant="text" /></div>
              </div>
              <div class="field">
                <div class="caption"><generic-skeleton variant="text" /></div>
                <div class="control area"><generic-skeleton variant="text" [lines]="3" /></div>
              </div>
              <div class="row">
                <div class="field">
                  <div class="caption"><generic-skeleton variant="text" /></div>
                  <div class="control"><generic-skeleton variant="text" /></div>
                </div>
                <div class="field">
                  <div class="caption"><generic-skeleton variant="text" /></div>
                  <div class="control"><generic-skeleton variant="text" /></div>
                </div>
              </div>
            </div>
          </generic-card>
        }
      }

      @if (showActions()) {
        <div class="footer" aria-hidden="true">
          <div class="button"><generic-skeleton variant="text" /></div>
          <div class="button"><generic-skeleton variant="text" /></div>
        </div>
      }
    </div>
  `,
  styleUrl: './form-skeleton.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FormSkeletonComponent {
  /** Which creation screen the placeholder looks like. */
  readonly layout = input<FormSkeletonLayout>('form');
  /** Translated text announced while loading; the blocks carry no text of their own. */
  readonly label = input.required<string>();
  /** Draws the step strip in the body, for a screen that has it there. */
  readonly showSteps = input(false, { transform: booleanAttribute });
  /** Draws the cancel and save buttons at the foot, for a screen that has them in the body. */
  readonly showActions = input(false, { transform: booleanAttribute });
  /** Number of steps of the strip. */
  readonly steps = input(3);

  protected readonly iconSlots = Array.from({ length: 8 }, (_, index) => index);
}
