import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

import { GenericButton, GenericIcon, GenericTitle } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';

import { MarkdownViewerComponent } from '../markdown-viewer/markdown-viewer.component';

let nextStatementId = 0;

/**
 * Statement of an inline challenge beside its code: a bounded, scrollable preview that the
 * professor can edit and anyone can open in a comfortable reading mode, where the page gives it
 * the whole width above the code. It only emits what was asked.
 */
@Component({
  selector: 'app-inline-statement-panel',
  imports: [GenericButton, GenericIcon, GenericTitle, MarkdownViewerComponent, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="statement" [attr.aria-labelledby]="titleId">
      <header class="head">
        <generic-title [level]="2" [attr.id]="titleId">
          {{ 'inlineWorkbench.statement.title' | t }}
        </generic-title>
        @if (editable()) {
          <generic-button variant="ghost" size="sm" (click)="edit.emit()">
            <generic-icon name="edit" [size]="16" />
            {{ 'common.actions.edit' | t }}
          </generic-button>
        }
      </header>
      @if (statement().trim()) {
        <div
          class="body"
          tabindex="0"
          role="region"
          [class.body-reading]="reading()"
          [attr.aria-label]="'inlineWorkbench.statement.region' | t"
        >
          <app-markdown-viewer [source]="statement()" />
        </div>
      } @else {
        <p class="empty">
          {{
            (editable()
              ? 'inlineWorkbench.statement.emptyTeacher'
              : 'inlineWorkbench.statement.empty'
            ) | t
          }}
        </p>
      }
      @if (statement().trim()) {
        <generic-button variant="link" size="sm" (click)="readingChange.emit(!reading())">
          {{
            (reading()
              ? 'inlineWorkbench.statement.closeReading'
              : 'inlineWorkbench.statement.openReading'
            ) | t
          }}
        </generic-button>
      }
    </section>
  `,
  styleUrl: './inline-statement-panel.component.css',
})
export class InlineStatementPanelComponent {
  /** The statement, in Markdown. */
  readonly statement = input.required<string>();
  /** Whether the professor can edit it. */
  readonly editable = input(false);
  /** Whether it is shown in the comfortable reading mode. */
  readonly reading = input(false);
  /** Emits when the professor asks to edit it. */
  readonly edit = output<void>();
  /** Emits the reading mode asked for. */
  readonly readingChange = output<boolean>();

  readonly titleId = `inline-statement-title-${nextStatementId++}`;
}
