import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  model,
  output,
  signal,
} from '@angular/core';

import { GenericConfirmModal, GenericSelect, GenericSelectOption } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../../../core/i18n';
import { TPipe } from '../../../../../../core/i18n/t.pipe';
import { SCORING_MODES, VISIBILITY_VALUES } from '../../data-access/cards/test-card.model';

@Component({
  selector: 'app-bulk-apply-dialog',
  standalone: true,
  imports: [GenericConfirmModal, GenericSelect, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './bulk-apply-dialog.component.html',
  styleUrl: './bulk-apply-dialog.component.css',
})
export class BulkApplyDialogComponent {
  private readonly i18n = inject(I18nPort);

  readonly open = model<boolean>(false);
  readonly kind = input<'mode' | 'vis'>('mode');
  readonly count = input<number>(0);
  readonly isFiltered = input<boolean>(false);

  readonly applied = output<{ kind: 'mode' | 'vis'; value: string }>();

  readonly selectedMode = signal<string>('proportional');
  readonly selectedVis = signal<string>('tests');

  readonly title = computed(() => {
    this.i18n.lang();
    return this.kind() === 'mode'
      ? this.i18n.t('autoGrading.listTools.bulkDialog.titleMode')
      : this.i18n.t('autoGrading.listTools.bulkDialog.titleVis');
  });

  readonly confirmLabel = computed(() => {
    this.i18n.lang();
    const count = this.count();
    if (count === 0) {
      return this.i18n.t('autoGrading.listTools.bulkDialog.okButtonEmpty');
    }
    const testLabel = this.i18n.t(
      count === 1
        ? 'autoGrading.listTools.bulkDialog.testSingular'
        : 'autoGrading.listTools.bulkDialog.testPlural',
    );
    return this.i18n.t('autoGrading.listTools.bulkDialog.okButton', {
      count,
      testLabel,
    });
  });

  readonly helpText = computed(() => {
    this.i18n.lang();
    return this.i18n.t(
      this.isFiltered()
        ? 'autoGrading.listTools.bulkDialog.helpModeFiltered'
        : 'autoGrading.listTools.bulkDialog.helpModeAll',
      { count: this.count() },
    );
  });

  readonly modeOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return SCORING_MODES.map(mode => ({
      value: mode,
      label: this.i18n.t(`autoGrading.cards.scoring.${mode}`),
    }));
  });

  readonly visOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return VISIBILITY_VALUES.map(vis => ({
      value: vis,
      label: this.i18n.t(`grading.visibility.options.${vis}`),
    }));
  });

  onConfirm(): void {
    const value = this.kind() === 'mode' ? this.selectedMode() : this.selectedVis();
    this.applied.emit({ kind: this.kind(), value });
  }

  onCancel(): void {
    this.open.set(false);
  }
}
