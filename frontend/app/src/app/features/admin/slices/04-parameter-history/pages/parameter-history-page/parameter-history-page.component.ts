import { ChangeDetectionStrategy, Component, computed, effect, inject, input } from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericEmptyState,
  GenericSkeleton,
  GenericTitle,
  GenericSubtitle,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';

import { UserLookupService } from '../../../../data-access/user-lookup.service';
import {
  parameterCode,
  parameterDisplayName,
} from '../../../01-parameters-catalog/data-access/global-parameter.model';
import { ParametersService } from '../../../01-parameters-catalog/data-access/parameters.service';
import { historyLoadErrorMessage } from '../../data-access/history-load-error';
import { ParameterHistoryEntry } from '../../data-access/parameter-history.model';
import { ParameterHistoryService } from '../../data-access/parameter-history.service';
import { historyAuthorIds, withHistoryAuthors } from '../../data-access/parameter-history.view';
import { PARAMETER_HISTORY_HELP_TOPICS } from '../../help-topics';
import { ParameterHistoryListComponent } from '../../ui/parameter-history-list/parameter-history-list.component';

/**
 * Change history of a single parameter (Slice 04, HU01). The `key` route
 * parameter arrives as an input (`withComponentInputBinding`), so navigating
 * from one history to another reloads the data without leaving the page.
 */
@Component({
  selector: 'app-parameter-history-page',
  standalone: true,
  imports: [
    GenericSubtitle,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericEmptyState,
    GenericSkeleton,
    GenericTitle,
    HelpHintComponent,
    ParameterHistoryListComponent,
    TPipe,
  ],
  providers: [UserLookupService],
  templateUrl: './parameter-history-page.component.html',
  styleUrl: './parameter-history-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ParameterHistoryPageComponent {
  private readonly historyService = inject(ParameterHistoryService);
  private readonly userLookup = inject(UserLookupService);
  private readonly i18n = inject(I18nPort);

  /** Help beside the page heading (HC-06); it replaces the line that described the screen. */
  protected readonly help = PARAMETER_HISTORY_HELP_TOPICS;

  /** Parameter key from the `parameters/:key/history` route. */
  readonly key = input('');

  readonly historyResource = this.historyService.historyResource(() => this.key());

  /** The catalog, read once, only to call the parameter by the name it declares. */
  private readonly catalog = inject(ParametersService).parametersResource();
  /**
   * What the title and the empty state call the parameter: its catalog name, else its key (also
   * while the catalog loads or when it cannot be read), like the history drawer of the catalog.
   */
  readonly displayName = computed(() => {
    const key = this.key();
    const parameters = this.catalog.hasValue() ? (this.catalog.value() ?? []) : [];
    return parameterDisplayName(parameters.find(parameter => parameter.key === key) ?? { key });
  });
  /** `PAR-`/`SYS-` code beside the title; a dynamic key is not a code, so it shows none. */
  readonly code = computed(() => parameterCode(this.key()));

  // value() throws while a resource is in error, so it is only read once hasValue() says so.
  readonly historyEntries = computed<ParameterHistoryEntry[]>(() =>
    this.historyResource.hasValue() ? (this.historyResource.value() ?? []) : [],
  );
  /**
   * Asks users-service only for the authors of this history, one id each, instead of the whole
   * directory. The lookup skips the ids it already asked for, so a reload or another key only
   * sends what is new. It is optional: an author that cannot be read keeps its identifier.
   */
  private readonly lookUpAuthors = effect(() => {
    this.userLookup.request(historyAuthorIds(this.historyEntries()));
  });

  /** Newest version first with its author resolved; the first one is the value in force. */
  readonly versions = computed(() => {
    this.i18n.lang();
    return withHistoryAuthors(
      this.historyEntries(),
      {
        users: this.userLookup.users(),
        unknown: this.userLookup.unknown(),
        failed: this.userLookup.failed(),
      },
      {
        loading: this.i18n.t('admin.backoffice.parameters.history.authorLoading'),
        unknown: this.i18n.t('admin.backoffice.parameters.history.authorUnknown'),
      },
    );
  });

  readonly errorMessage = computed(() => {
    this.i18n.lang();
    const error = this.historyResource.error();
    return error ? historyLoadErrorMessage(error, this.i18n) : null;
  });

  /**
   * Reads the history again. The names already resolved are kept; the authors whose lookup failed
   * (e.g. a network error) are asked for again, so a transient failure does not leave them by id.
   */
  reload(): void {
    this.historyResource.reload();
    this.userLookup.retryFailed();
  }
}
