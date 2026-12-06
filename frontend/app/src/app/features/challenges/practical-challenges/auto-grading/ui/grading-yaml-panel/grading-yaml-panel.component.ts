import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericCodeBlock,
  GenericSpinner,
  GenericText,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../../../core/i18n';
import { TPipe } from '../../../../../../core/i18n/t.pipe';
import { MonacoDiffEditorComponent } from '../../../ui/monaco/monaco-diff-editor.component';
import { summarizeGradingYamlDiff } from '../../data-access/grading-diff.util';

/**
 * Counter behind the unique ids of the section headings, so several panels never
 * share an id and each `aria-labelledby` points at its own title.
 */
let nextPanelId = 0;

export interface CardErrorSummary {
  readonly name: string;
  readonly error: string;
}

export interface TargetChangeSummary {
  readonly from: string;
  readonly to: string;
}

/**
 * Presentational content of the "Ver YAML y cambios" side panel (HU-9.3-T3 & E6).
 *
 * Shows:
 * 1. State banner with callout according to validation and save readiness.
 * 2. Visual diff of `tests/grading.yml` against the committed version, line summary,
 *    and execution target changes notice.
 * 3. Compiled YAML of this version (`tests/grading.yml`; the reserved ids of deleted tests travel in its `retiredIds`).
 */
@Component({
  selector: 'app-grading-yaml-panel',
  standalone: true,
  imports: [
    GenericButton,
    GenericCallout,
    GenericCodeBlock,
    GenericSpinner,
    GenericText,
    GenericTitle,
    MonacoDiffEditorComponent,
    TPipe,
  ],
  templateUrl: './grading-yaml-panel.component.html',
  styleUrl: './grading-yaml-panel.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GradingYamlPanelComponent {
  /** Compiled YAML of the working copy, as it would be sent to the Sandbox. */
  readonly compiledYaml = input.required<string>();

  /**
   * `tests/grading.yml` already committed in the branch, or null when the file does not
   * exist yet. The comparison is only offered when it is present.
   */
  readonly publishedYaml = input<string | null>(null);

  /** Number of test cards currently configured. */
  readonly cardsCount = input<number>(0);

  /** Card validation errors to show in the blocked banner. */
  readonly cardErrors = input<readonly CardErrorSummary[]>([]);

  /**
   * Why the page cannot save when no card carries a field error to list (an empty class, empty
   * methods, weights that do not add up to 100): the banner then warns instead of saying "ready".
   */
  readonly blockedReason = input<string | null>(null);

  /** Execution target change, if modified compared to the saved target. */
  readonly targetChange = input<TargetChangeSummary | null>(null);

  /** Emitted when the user clicks "Revisar" in the error banner. */
  readonly review = output<void>();

  /** Id of the "compiled YAML" heading, unique per panel instance. */
  readonly yamlTitleId = `grading-yaml-panel-${nextPanelId}-yaml-title`;

  /** Id of the "changes" heading, unique per panel instance. */
  readonly diffTitleId = `grading-yaml-panel-${nextPanelId++}-diff-title`;

  /** Whether a published version exists, so the panel explains the difference. */
  readonly hasPublishedVersion = computed(() => this.publishedYaml() !== null);

  /** Added and removed line counts shown as text next to the comparison. */
  readonly lineSummary = computed(() =>
    summarizeGradingYamlDiff(this.publishedYaml(), this.compiledYaml()),
  );

  private readonly i18n = inject(I18nPort);

  /** The two counts as phrases that agree with their number ("1 línea agregada"), in the live language. */
  readonly lineTexts = computed(() => {
    this.i18n.lang();
    const { addedLines, removedLines } = this.lineSummary();
    const phrase = (kind: 'Added' | 'Removed', count: number): string =>
      count === 1
        ? this.i18n.t(`autoGrading.yamlPanel.lines${kind}One`)
        : this.i18n.t(`autoGrading.yamlPanel.lines${kind}Many`, { count });
    return { added: phrase('Added', addedLines), removed: phrase('Removed', removedLines) };
  });

  /** Whether there are differences between working copy and published version. */
  readonly hasYamlChanges = computed(() => {
    if (!this.hasPublishedVersion()) {
      return true;
    }
    return !this.lineSummary().identical;
  });

  /** Whether the execution target has changed. */
  readonly targetChanged = computed(() => this.targetChange() !== null);

  /** Whether any change exists in the YAML or the execution target. */
  readonly hasAnyChange = computed(() => this.hasYamlChanges() || this.targetChanged());

  /** State banner category driving tone and message. */
  readonly bannerState = computed<'danger' | 'warning-no-tests' | 'info' | 'success'>(() => {
    if (this.cardErrors().length > 0 || this.blockedReason()) {
      return 'danger';
    }
    if (this.cardsCount() === 0) {
      return 'warning-no-tests';
    }
    if (!this.hasAnyChange()) {
      return 'info';
    }
    return 'success';
  });

  /** Up to 5 card errors displayed directly in the banner. */
  readonly displayedErrors = computed(() => this.cardErrors().slice(0, 5));

  /** Remaining error count if more than 5 cards have errors. */
  readonly remainingErrorsCount = computed(() => Math.max(0, this.cardErrors().length - 5));
}
