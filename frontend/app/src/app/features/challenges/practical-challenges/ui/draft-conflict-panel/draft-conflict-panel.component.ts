import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import { GenericButton, GenericCallout } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { WorkspaceFileDto } from '../../data-access/practical-challenges.models';
import { diffFiles } from '../../data-access/workspace-draft.store';
import { WorkspaceDiffViewerComponent } from '../workspace-diff-viewer/workspace-diff-viewer.component';

/**
 * Inline panel shown in place of the editor when a local draft differs from the saved version on
 * resume. It states the difference explicitly and lets the student keep the draft or discard it,
 * without ever overwriting the saved version silently.
 *
 * It is inline instead of a modal because it appears as the page loads: the editor is simply not
 * shown until the student decides, so nothing can be edited from a version they did not choose.
 *
 * Presentational: the page asks for confirmation before discarding, because the draft is lost.
 */
@Component({
  selector: 'app-draft-conflict-panel',
  imports: [GenericButton, GenericCallout, TPipe, WorkspaceDiffViewerComponent],
  template: `
    <section class="draft-conflict" [attr.aria-label]="'practicalUi.draftConflict.title' | t">
      <generic-callout tone="warning" [title]="'practicalUi.draftConflict.title' | t">
        <p class="draft-conflict-text">{{ 'practicalUi.draftConflict.subtitle' | t }}</p>
        <p class="draft-conflict-text">{{ 'practicalUi.draftConflict.lead' | t }}</p>
      </generic-callout>

      <ul class="draft-conflict-summary">
        @for (change of changes(); track change.path) {
          <li class="draft-conflict-item draft-conflict-item-{{ change.kind }}">
            <span class="draft-conflict-path">{{ change.path }}</span>
            <span class="draft-conflict-kind">{{ kindLabel(change.kind) }}</span>
          </li>
        }
      </ul>

      <app-workspace-diff-viewer
        [original]="original()"
        [modified]="modified()"
        [language]="language()"
      />

      <div class="draft-conflict-actions">
        <generic-button variant="primary" size="sm" (click)="keep.emit()">
          {{ 'practicalUi.draftConflict.keep' | t }}
        </generic-button>
        <generic-button variant="danger" size="sm" (click)="discard.emit()">
          {{ 'practicalUi.draftConflict.discard' | t }}
        </generic-button>
      </div>
    </section>
  `,
  styleUrls: ['./draft-conflict-panel.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DraftConflictPanelComponent {
  protected readonly i18n = inject(I18nPort);

  /** Files of the saved version. */
  readonly original = input<readonly WorkspaceFileDto[]>([]);

  /** Files of the local draft. */
  readonly modified = input<readonly WorkspaceFileDto[]>([]);

  /** Monaco language identifier of the compared code. */
  readonly language = input('plaintext');

  /** Emitted when the student chooses to continue with the local draft. */
  readonly keep = output<void>();

  /** Emitted when the student asks to discard the local draft; the page confirms it first. */
  readonly discard = output<void>();

  /** Differences between the saved version and the draft, for the summary. */
  readonly changes = computed(() => diffFiles(this.original(), this.modified()));

  /**
   * Human-readable label of a difference kind.
   * @param kind kind of difference
   * @returns the localized label
   */
  kindLabel(kind: 'modified' | 'added' | 'removed'): string {
    this.i18n.lang();
    return this.i18n.t(`practicalUi.diffKind.${kind}`);
  }
}
