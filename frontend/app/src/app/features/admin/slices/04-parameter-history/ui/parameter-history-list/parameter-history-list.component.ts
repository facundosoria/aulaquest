import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { GenericBadge, GenericTooltip } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { AppDateTimePipe } from '../../../../../../core/format';

import { ParameterValueComponent } from '../../../01-parameters-catalog/ui/parameter-value/parameter-value.component';
import { HistoryVersionView } from '../../data-access/parameter-history.model';
import { buildValueDiff, ValueDiff } from '../../data-access/parameter-value-diff';

/** A version with what changed in it, ready to render. */
interface VersionItem {
  readonly entry: HistoryVersionView;
  readonly initial: boolean;
  /** `null` when the value has a shape that cannot be compared property by property. */
  readonly diff: ValueDiff | null;
  readonly displayReason: string;
  readonly isReasonEmpty: boolean;
}

/**
 * Versions of a parameter, newest first: when and by whom each one was loaded, why, and
 * only the options that changed. Presentational: the history page and the catalog side
 * panel both show it.
 */
@Component({
  selector: 'app-parameter-history-list',
  standalone: true,
  imports: [AppDateTimePipe, GenericBadge, GenericTooltip, ParameterValueComponent, TPipe],
  templateUrl: './parameter-history-list.component.html',
  styleUrl: './parameter-history-list.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ParameterHistoryListComponent {
  private readonly i18n = inject(I18nPort);

  /** Versions sorted newest first, authors resolved; the first one is the value in force. */
  readonly versions = input.required<readonly HistoryVersionView[]>();

  /** Key of the parameter, e.g. "PAR-01"; selects the labels and units of its values. */
  readonly parameterKey = input.required<string>();

  protected readonly items = computed<VersionItem[]>(() => {
    this.i18n.lang();
    return this.versions().map(entry => {
      const initial = entry.version <= 1;
      const trimmedReason = entry.reason?.trim() ?? '';
      const isReasonEmpty = trimmedReason.length === 0;
      return {
        entry,
        initial,
        diff: buildValueDiff(
          this.parameterKey(),
          initial ? undefined : entry.previousValue,
          entry.value,
          this.i18n,
        ),
        displayReason: isReasonEmpty
          ? this.i18n.t('admin.backoffice.parameters.history.noReason')
          : entry.reason,
        isReasonEmpty,
      };
    });
  });
}
