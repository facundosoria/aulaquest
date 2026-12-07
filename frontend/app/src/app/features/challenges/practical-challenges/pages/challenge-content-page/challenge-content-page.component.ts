import { NgTemplateOutlet } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  DestroyRef,
  OnDestroy,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { rxResource, takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import {
  NonNullableFormBuilder,
  ReactiveFormsModule,
  ValidatorFn,
  Validators,
} from '@angular/forms';
import { ActivatedRoute, Router, RouterLink, UrlTree } from '@angular/router';

import { Observable, Subscription, catchError, of, switchMap, tap } from 'rxjs';

import {
  GenericButton,
  GenericButtonStyle,
  GenericSelect,
  GenericCallout,
  GenericConfirmModal,
  GenericEmptyState,
  GenericIcon,
  GenericInput,
  GenericCard,
  GenericTabItem,
  GenericTabs,
  GenericTextarea,
  GenericTitle,
  GenericPageLoading,
  GenericSpinner,
  ThemeService,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { ToastService } from '../../../../../core/services/toast.service';
import {
  BreadcrumbService,
  ParentCrumb,
} from '../../../../../core/layout/breadcrumb/breadcrumb.service';
import { LeaveConfirmable } from '../../../../../core/guards/unsaved-changes.guard';
import { CoursesService } from '../../../../courses/data-access/courses.service';
import { cohortDisplayName } from '../../../../courses/data-access/cohort-settings.models';

import { reconcileBaseline } from '../../data-access/authoring-baseline-reconcile';
import {
  CHALLENGE_PROVISIONING_PROBLEM,
  isChallengeProvisioningError,
} from '../../data-access/challenge-authoring.models';
import { isValidAuthoringPath } from '../../data-access/authoring-file-templates';
import { TemplateFileKind, isTestKind } from '../../data-access/java-setup-templates';
import {
  ChallengeComposition,
  toChallengeComposition,
} from '../../data-access/technology-selection.models';
import { TechnologySelectionStore } from '../../data-access/technology-selection.store';
import { TechnologySelectorComponent } from '../../ui/technology-selector/technology-selector.component';
import { TechnologyCompositionSummaryComponent } from '../../ui/technology-composition-summary/technology-composition-summary.component';
import { WebStackCatalogNoticeComponent } from '../../ui/web-stack-catalog-notice/web-stack-catalog-notice.component';
import { WebStackSelectorComponent } from '../../ui/web-stack-selector/web-stack-selector.component';
import { LanguageCatalogService } from '../../data-access/language-catalog.service';
import {
  isLanguageTestPath,
  monacoLanguageForPath,
  validLanguageTestPath,
} from '../../data-access/language-registry';
import {
  TeachingDestination,
  validTeachingDestination,
} from '../../../data-access/teaching-options.models';
import { TeachingOptionsService } from '../../../data-access/teaching-options.service';
import { LanguageCatalogNoticeComponent } from '../../ui/language-catalog-notice/language-catalog-notice.component';
import { TeachingDestinationPickerComponent } from '../../ui/teaching-destination-picker/teaching-destination-picker.component';
import { httpStatus, isWellFormedIdentifier } from '../../data-access/attempt-workspace.state';
import {
  ChallengeProvisioningPoller,
  isChallengeProvisioningConflict,
} from '../../data-access/challenge-provisioning.poller';
import {
  AUTHORING_DRAFT_VERSION,
  clearAuthoringDraft,
  readAuthoringDraft,
  writeAuthoringDraft,
} from '../../data-access/authoring-draft.store';
import {
  ChallengeAuthoringService,
  ChallengeAuthoringWriteError,
} from '../../data-access/challenge-authoring.service';
import { ChallengeType, WorkspaceFileDto } from '../../data-access/practical-challenges.models';
import { supportsStatementPreview } from '../../data-access/statement-preview';
import {
  describeWriteHttpError,
  describeWriteHttpResponseError,
} from '../../data-access/write-http-error';
import { DRAFT_STORAGE, diffFiles } from '../../data-access/workspace-draft.store';
import {
  ANSWER_KEY_PATH,
  answerKeyProblems,
  AnswerKeyDraft,
  INLINE_README_PATH,
  INLINE_SOURCE_PATH,
  emptyAnswerKey,
  fromAnswerKeyFile,
  syncBlanksWithSource,
  toAnswerKeyFile,
} from '../../data-access/inline-answer-key';
import { isInlineType, isKeyAuthoredType } from '../../data-access/inline-attempt.models';
import {
  SQL_STARTER_PATH,
  SqlAnswerKeyDraft,
  emptySqlAnswerKey,
  fromSqlAnswerKeyFile,
  toSqlAnswerKeyFile,
} from '../../data-access/sql-answer-key';
import { InlineAuthoringWorkbenchComponent } from '../../ui/inline-authoring-workbench/inline-authoring-workbench.component';
import { ReviewAuthoringWorkbenchComponent } from '../../ui/review-authoring-workbench/review-authoring-workbench.component';
import {
  ChallengeDefinitionUnavailableError,
  injectChallengeTitleEditor,
} from '../../data-access/challenge-definition-editor';
import { challengeMutationErrorKey } from '../../../data-access/challenge-page-errors';
import { SqlSetupIssue, sqlSetupProblems, sqlServerProblems } from '../../data-access/sql-setup';
import { VPCR_ENABLED } from '../../data-access/vpcr.flag';
import { SqlSetupWizardComponent } from '../../ui/sql-setup-wizard/sql-setup-wizard.component';
import {
  authoringParentCrumbs,
  nodeHandBackState,
  returnsToNode,
  readChallengeAuthoringContext,
} from '../../../utils/challenge-authoring-context.util';
import { MarkdownViewerComponent } from '../../ui/markdown-viewer/markdown-viewer.component';
import { MonacoEditorComponent } from '../../ui/monaco/monaco-editor.component';
import { injectHeldNavigation } from '../../../data-access/held-navigation';

const isChallengeType = (value: string | undefined): value is ChallengeType =>
  Object.values(ChallengeType).includes(value as ChallengeType);

/**
 * Pause in typing, in milliseconds, before the statement preview is refreshed.
 */
/**
 * The name of a file to add is only asked for a test: README, the descriptor and Main have a fixed
 * path, and their name input is hidden, so requiring it would keep "Add" disabled for good.
 */
const nameRequiredForTests: ValidatorFn = control => {
  const kind: unknown = control.parent?.get('kind')?.value;
  const blank = String(control.value ?? '').trim() === '';
  return typeof kind === 'string' && isTestKind(kind as TemplateFileKind) && blank
    ? { required: true }
    : null;
};

const PREVIEW_DEBOUNCE_MS = 400;

/**
 * Kind of template file the professor can add. It decides the repository
 * directory (the layout lives in one place here, mirroring the backend rule)
 * and, for tests, the visibility the case carries.
 */
/**
 * Tells whether a template path lives under the tests tree.
 * @param path the repository relative path of a template file
 * @returns whether the file is a test source
 */

/**
 * Repository path of the statement file. It is authored in its own editor and
 * derived by the backend, so it never appears as an authorable code file or is
 * sent back on a content save.
 */
const STATEMENT_FILE_PATH = 'consigna.md';

/**
 * Temporary user-authorized commit text for this setup page, whose message field has not been
 * designed yet. It is not UI copy: /practical/edit collects the professor's real message.
 */
const SETUP_COMMIT_MESSAGE = 'Update challenge content';

/**
 * Tells whether a template path is the statement file.
 * @param path the repository relative path of a template file
 * @returns whether the file is the statement
 */
const isStatementFile = (path: string): boolean => path === STATEMENT_FILE_PATH;

/**
 * Base name of a template file, used as its tab label.
 * @param path the repository relative path of a template file
 * @returns the file name
 */
const fileNameOf = (path: string): string => path.split('/').pop() ?? path;

/**
 * Turns a missing backend piece into a friendly phrase.
 * @param i18n translation port, read in the active language
 * @param piece the missing piece reported by the backend
 * @returns the friendly phrase
 */
const friendlyMissingPiece = (i18n: I18nPort, piece: string): string => {
  if (piece === ANSWER_KEY_PATH) {
    return i18n.t('contentPage.missing.answerKey');
  }
  if (piece.startsWith(`${ANSWER_KEY_PATH}: `)) {
    return i18n.t('contentPage.missing.answerKeyProblem', {
      problem: piece.slice(ANSWER_KEY_PATH.length + 2),
    });
  }
  if (piece.includes('consigna')) {
    return i18n.t('contentPage.missing.statement');
  }
  if (piece === 'src/main/java/ar/edu/utn/Main.java') {
    return i18n.t('contentPage.missing.main');
  }
  if (piece === 'pom.xml') {
    return i18n.t('contentPage.missing.pom');
  }
  if (piece === 'README.md') {
    return i18n.t('contentPage.missing.readme');
  }
  if (piece.startsWith('frontend/')) {
    return i18n.t('contentPage.missing.frontendFile', { path: piece });
  }
  if (piece.includes('/visible') || piece.includes('tests/public')) {
    return i18n.t('contentPage.missing.publicTestsOptional');
  }
  if (piece.includes('/hidden') || piece.includes('tests/private')) {
    return i18n.t('contentPage.missing.hiddenTests');
  }
  return `"${piece}"`;
};

/**
 * Builds a friendly sentence listing the content pieces that are still missing.
 * @param i18n translation port, read in the active language
 * @param pieces the missing pieces reported by the backend
 * @returns the sentence, empty when nothing is missing
 */
const friendlyMissing = (i18n: I18nPort, pieces: readonly string[]): string =>
  pieces.length > 0
    ? i18n.t('contentPage.missing.prefix', {
        pieces: pieces.map(piece => friendlyMissingPiece(i18n, piece)).join(', '),
      })
    : '';

/**
 * Storage keys of the two resizable editor panes, so a chosen height survives a
 * reload. One for the editor of the selected file and one for the add-file one.
 */
const FILE_EDITOR_HEIGHT_KEY = 'practical-challenge:editor-height:file';
const ADD_EDITOR_HEIGHT_KEY = 'practical-challenge:editor-height:add';

/**
 * Smallest height a resized editor pane is persisted with, in pixels.
 */
const MIN_EDITOR_PANE_HEIGHT = 96;

/**
 * Reads the persisted height of an editor pane.
 * @param key storage key of the pane
 * @returns the stored height in pixels, or undefined when absent or unreadable
 */
const readEditorHeight = (key: string): number | undefined => {
  try {
    const raw = globalThis.localStorage?.getItem(key);
    if (!raw) {
      return undefined;
    }
    const value = Number(raw);
    return Number.isFinite(value) && value >= MIN_EDITOR_PANE_HEIGHT ? value : undefined;
  } catch {
    return undefined;
  }
};

/**
 * Persists the height of an editor pane.
 * @param key storage key of the pane
 * @param height height in pixels
 */
const writeEditorHeight = (key: string, height: number): void => {
  try {
    globalThis.localStorage?.setItem(key, String(Math.round(height)));
  } catch {
    // Storage can be unavailable (private mode): resizing still works, it is just not remembered.
  }
};

/**
 * Container page for the professor authoring flow (el equipo del módulo): edit the template
 * content of a challenge. The project and test files are edited
 * as a working copy: the professor adds or retires files, and saves an edited
 * file with Guardar cambios, which only updates the local draft. The backend
 * receives everything at once through Guardar contenido. Adding a file only asks
 * for its kind and name, so the professor never types the layout path — and can
 * use the "Usar ejemplo" button to skip deciding what to write from scratch.
 */
@Component({
  selector: 'app-challenge-content-page',
  imports: [
    NgTemplateOutlet,
    ReactiveFormsModule,
    RouterLink,
    GenericButton,
    GenericButtonStyle,
    GenericSelect,
    GenericCallout,
    GenericConfirmModal,
    GenericEmptyState,
    GenericIcon,
    GenericInput,
    GenericCard,
    GenericTabs,
    GenericTextarea,
    GenericTitle,
    InlineAuthoringWorkbenchComponent,
    SqlSetupWizardComponent,
    ReviewAuthoringWorkbenchComponent,
    GenericPageLoading,
    GenericSpinner,
    MarkdownViewerComponent,
    MonacoEditorComponent,
    TeachingDestinationPickerComponent,
    LanguageCatalogNoticeComponent,
    TechnologySelectorComponent,
    TechnologyCompositionSummaryComponent,
    WebStackCatalogNoticeComponent,
    WebStackSelectorComponent,
    TPipe,
  ],
  template: `
    <section class="content">
      <ng-template #repositoryNotice>
        @if (provisioning.status() === 'FAILED') {
          <generic-callout tone="danger" [title]="'challengeProvisioning.failedTitle' | t">
            <p>
              {{
                (provisioning.retryable()
                  ? 'contentPage.repositoryFailedBody'
                  : 'contentPage.repositoryFailedFinal'
                ) | t
              }}
            </p>
            @if (provisioning.errorCode(); as code) {
              <p>{{ 'challengeProvisioning.errorCode' | t: { code: code } }}</p>
            }
            @if (provisioning.retryFailed()) {
              <p>{{ 'challengeProvisioning.retryFailed' | t }}</p>
            }
            @if (provisioning.retryable()) {
              <generic-button
                variant="ghost"
                size="sm"
                [disabled]="provisioning.retrying()"
                (click)="provisioning.retry()"
              >
                {{
                  (provisioning.retrying()
                    ? 'challengeProvisioning.retrying'
                    : 'challengeProvisioning.retry'
                  ) | t
                }}
              </generic-button>
            }
          </generic-callout>
        } @else {
          <generic-callout tone="info" [title]="'challengeProvisioning.creatingTitle' | t">
            <p>{{ 'contentPage.repositoryCreatingBody' | t }}</p>
          </generic-callout>
        }
      </ng-template>
      <ng-template #backControl>
        <a
          genericButton
          variant="ghost"
          size="md"
          [routerLink]="backTarget()"
          [state]="backState()"
          class="content__back"
        >
          <generic-icon name="arrow-left" [size]="16" />
          {{ backLabelKey() | t }}
        </a>
      </ng-template>
      <!-- The SQL wizard uses the shell breadcrumb as its back navigation. -->
      @if (!sqlWizard() && !showsContentHeader()) {
        <ng-container [ngTemplateOutlet]="backControl" />
      }

      <generic-page-loading
        [loading]="pageLoading()"
        [title]="(ensuring() ? 'contentPage.preparingRepository' : 'contentPage.preparing') | t"
        [description]="ensuring() ? ('contentPage.preparingHint' | t) : ''"
      />

      @if (needsCourse()) {
        <section class="card">
          <h2>{{ 'contentPage.courseQuestion' | t }}</h2>
          <p class="add__hint">{{ 'contentPage.courseHint' | t }}</p>
          <form [formGroup]="courseForm" (ngSubmit)="chooseCourse()">
            @if (teaching.enabled()) {
              <app-teaching-destination-picker
                [options]="teaching.options()"
                [loading]="teaching.loading()"
                [failed]="!!teaching.error()"
                [(selection)]="destination"
                (retry)="teaching.reload()"
              />
              @if (invalidDestinationContext()) {
                <p role="status">{{ 'teachingDestination.invalidContext' | t }}</p>
              }
            } @else {
              <p>{{ 'teachingDestination.manual' | t }}</p>
              <generic-input
                [label]="'contentPage.course' | t"
                [value]="courseForm.controls.course.value"
                (valueChange)="
                  courseForm.controls.course.setValue($event);
                  courseForm.controls.course.markAsDirty()
                "
                [placeholder]="'contentPage.coursePlaceholder' | t"
              />
              <generic-input
                [label]="'contentPage.cohortOptional' | t"
                [value]="courseForm.controls.cohort.value"
                (valueChange)="
                  courseForm.controls.cohort.setValue($event);
                  courseForm.controls.cohort.markAsDirty()
                "
                [placeholder]="'contentPage.cohortPlaceholder' | t"
              />
            }
            <generic-select
              [label]="'contentPage.challengeType' | t"
              [options]="typeSelectOptions()"
              [disabled]="ensuring()"
              [value]="courseForm.controls.type.value"
              (valueChange)="chooseType($event)"
            />
            <app-technology-selector
              [options]="selection.options()"
              [selection]="selection.selection()"
              [reasons]="technologyReasons()"
              [unavailable]="selection.notStandaloneIds()"
              [disabled]="ensuring()"
              [single]="selection.singleTechnology()"
              (toggled)="selection.toggle($event.id, $event.checked)"
            />
            @if (selection.droppedNames()) {
              <generic-callout tone="info" density="compact" [live]="true">
                <p>{{ 'technologySelector.dropped' | t: { names: selection.droppedNames() } }}</p>
              </generic-callout>
            }
            @if (selection.h2RemovedWithJava()) {
              <generic-callout tone="info" density="compact" [live]="true">
                <p>{{ 'technologySelector.h2RemovedWithJava' | t }}</p>
              </generic-callout>
            }
            @if (selection.typeMoved(); as moved) {
              <generic-callout tone="info" density="compact" [live]="true">
                <p>
                  {{
                    'technologySelector.typeMoved'
                      | t
                        : {
                            from: 'contentPage.type.' + moved.from | t,
                            to: 'contentPage.type.' + moved.to | t,
                          }
                  }}
                </p>
              </generic-callout>
            }
            @if (!selection.singleTechnology() && selection.stackOptions().length) {
              <app-web-stack-selector
                [stacks]="selection.stackOptions()"
                [value]="selection.chosenStackId()"
                [disabled]="ensuring()"
                (chosen)="selection.chooseStack($event)"
              />
            }
            <app-web-stack-catalog-notice
              [state]="selection.stacksState()"
              [count]="selection.stackOptions().length"
              (retry)="selection.retryStacks()"
            />
            <app-language-catalog-notice
              [state]="languageCatalog.state()"
              [availableCount]="availableTechnologyCount()"
              [unavailable]="[]"
              (retry)="languageCatalog.reload()"
            />
            <app-technology-composition-summary
              [state]="selection.state()"
              [result]="selection.result()"
              [options]="selection.options()"
              [questions]="selection.questions()"
              [asksFunction]="selection.asksFunction()"
              [chosenFunction]="selection.chosenFunction()"
              [blockedFunctions]="selection.functionBlocks()"
              [inline]="selection.singleTechnology()"
              (functionChosen)="selection.chooseFunction($event)"
              (technologyChosen)="selection.answerWithTechnology($event)"
              (retry)="selection.retry()"
            />
            <generic-button
              variant="primary"
              size="sm"
              type="submit"
              [disabled]="
                !compositionValid() ||
                (teaching.enabled()
                  ? !destination()?.courseId || teaching.loading() || !!teaching.error()
                  : courseForm.invalid)
              "
            >
              {{ 'contentPage.prepare' | t }}
            </generic-button>
          </form>
        </section>
      } @else if (pageLoading()) {
        <!-- The loading status stays mounted above so assistive technology can observe updates. -->
      } @else if (ensureError(); as message) {
        <generic-callout tone="danger" [title]="'contentPage.prepareFailedTitle' | t">
          <p>{{ message }}</p>
          @if (destination()) {
            <p>{{ 'teachingDestination.preview' | t: { destination: destinationLabel() } }}</p>
          }
          <generic-button variant="ghost" size="sm" (click)="retryEnsure()">
            {{ 'contentPage.retry' | t }}
          </generic-button>
          @if (teaching.enabled()) {
            <generic-button variant="ghost" size="sm" (click)="changeDestination()">
              {{ 'teachingDestination.change' | t }}
            </generic-button>
          }
        </generic-callout>
      } @else if (repositoryPending()) {
        <!-- The inline editor needs the repository files, so nothing is editable until it exists. -->
        <ng-container [ngTemplateOutlet]="repositoryNotice" />
      } @else if (loadFailed()) {
        <generic-callout tone="danger" [title]="'contentPage.loadFailedTitle' | t">
          <p>{{ 'contentPage.loadFailedBody' | t }}</p>
          <generic-button variant="ghost" size="sm" (click)="service.reload()">
            {{ 'contentPage.retry' | t }}
          </generic-button>
        </generic-callout>
      } @else if (reviewWizard()) {
        <app-review-authoring-workbench [challengeId]="challengeId()!" (back)="returnToOrigin()" />
      } @else if (sqlWizard()) {
        <app-sql-setup-wizard
          [exerciseName]="sqlTitle()"
          [statement]="statement()"
          [keyDraft]="sqlKey()"
          [starter]="sqlStarter()"
          [saving]="savingContent()"
          [saveError]="contentError() ?? ''"
          [fieldIssues]="sqlRemoteIssues()"
          (exerciseNameChange)="onSqlTitle($event)"
          (statementChange)="onStatementChange($event)"
          (keyChange)="onSqlKey($event)"
          (starterChange)="onSqlStarter($event)"
          (save)="saveSqlSetup()"
        />
      } @else if (challengeDetail(); as detail) {
        @if (!isInline()) {
          <header class="content__header">
            <ng-container [ngTemplateOutlet]="backControl" />
            <h1>{{ detail.title }}</h1>
          </header>
        }

        @if (statusFailed()) {
          <generic-callout tone="danger" [title]="'contentPage.statusFailedTitle' | t">
            <p>{{ 'contentPage.loadFailedBody' | t }}</p>
            <generic-button variant="ghost" size="sm" (click)="contentStatus.reload()">
              {{ 'contentPage.retry' | t }}
            </generic-button>
          </generic-callout>
        }

        @if (editorWait()) {
          <!-- A save found the repository being created: the content stays, the editors wait. -->
          <ng-container [ngTemplateOutlet]="repositoryNotice" />
        }

        <ng-template #statementPanel>
          <generic-card
            class="statement-card"
            stack
            [attr.tabindex]="isInline() ? 0 : null"
            [attr.role]="isInline() ? 'region' : null"
            [attr.aria-label]="isInline() ? ('contentPage.statement' | t) : null"
          >
            <section
              class="statement"
              [attr.aria-label]="isInline() ? null : ('contentPage.statement' | t)"
            >
              @if (editingStatement()) {
                <generic-textarea
                  [label]="'contentPage.statement' | t"
                  [placeholder]="'contentPage.statementPlaceholder' | t"
                  [error]="statementError() ?? ''"
                  [required]="true"
                  [disabled]="savingContent()"
                  [rows]="6"
                  [value]="statement()"
                  (valueChange)="onStatementChange($event)"
                />
                <div class="statement__actions">
                  <generic-button
                    variant="secondary"
                    size="sm"
                    [disabled]="savingContent()"
                    (click)="saveStatement()"
                  >
                    {{ (savingContent() ? 'contentPage.saving' : 'contentPage.saveStatement') | t }}
                  </generic-button>
                </div>
              } @else {
                <header class="statement__header">
                  <generic-title [level]="2">{{ 'contentPage.statement' | t }}</generic-title>
                  <generic-button
                    #editStatementButton
                    variant="ghost"
                    size="sm"
                    [disabled]="savingContent()"
                    (click)="setStatementEditing(true)"
                  >
                    {{ 'contentPage.editStatement' | t }}
                  </generic-button>
                </header>
                <app-markdown-viewer [source]="statement()" />
              }
              @if (editingStatement() && showStatementPreview()) {
                <section
                  class="preview"
                  [attr.aria-label]="'contentPage.statementPreviewLabel' | t"
                >
                  <h3>{{ 'contentPage.statementPreviewTitle' | t }}</h3>
                  @if (previewSource().trim()) {
                    <app-markdown-viewer [source]="previewSource()" />
                  } @else {
                    <p class="add__hint">{{ 'contentPage.statementPreviewEmpty' | t }}</p>
                  }
                </section>
              }
            </section>
          </generic-card>
        </ng-template>

        @if (isInline()) {
          @if (inlineKeyEditable()) {
            <app-inline-authoring-workbench
              [challengeTitle]="detail.title"
              [type]="inlineType()"
              [languageLabel]="language().label"
              [monacoLanguage]="language().monacoId"
              [monacoTheme]="monacoTheme()"
              [fileName]="inlineFileName()"
              [source]="inlineSource()"
              [keyDraft]="inlineKey()"
              [statement]="statement()"
              [saving]="savingContent()"
              [statementError]="statementError() ?? ''"
              [statementSaves]="statementSaves()"
              [saved]="contentSaved()"
              [dirty]="hasLocalChanges()"
              [saveLabel]="saveAndReturnLabelKey() | t"
              [editorWait]="editorWait()"
              (sourceChange)="onInlineSource($event)"
              (keyChange)="onInlineKey($event)"
              (statementSave)="saveInlineStatement($event)"
              (save)="saveAndReturnToCatalog()"
            />
          } @else {
            <header class="content__header">
              <ng-container [ngTemplateOutlet]="backControl" />
              <h1>{{ detail.title }}</h1>
            </header>
            <ng-container [ngTemplateOutlet]="statementPanel" />
            <generic-callout tone="warning" [title]="'inlineAuthoring.handWrittenTitle' | t">
              <p>{{ 'inlineAuthoring.handWrittenBody' | t }}</p>
            </generic-callout>
          }
        } @else {
          <ng-container [ngTemplateOutlet]="statementPanel" />
          @if (isSql()) {
            <section class="card">
              <generic-callout tone="warning" [title]="'inlineAuthoring.handWrittenTitle' | t">
                <p>{{ 'inlineAuthoring.handWrittenBody' | t }}</p>
              </generic-callout>
              <div class="save-area">
                @if (contentSaved()) {
                  <p class="add__hint">{{ 'contentPage.contentSaved' | t }}</p>
                }
                <!-- One action: the save writes the code and the answer key and goes back. -->
                <generic-button
                  variant="primary"
                  size="md"
                  [disabled]="savingContent()"
                  (click)="saveAndReturnToCatalog()"
                >
                  {{ (savingContent() ? 'contentPage.saving' : saveAndReturnLabelKey()) | t }}
                </generic-button>
              </div>
            </section>
          } @else {
            <section class="card">
              <header class="template-heading">
                <h2>{{ 'contentPage.projectTitle' | t }}</h2>
                <pre
                  class="tree"
                  [attr.aria-label]="'contentPage.projectStructureAria' | t"
                ><code>{{ language().code === 'JAVA' ? ('contentPage.projectStructure' | t: { privateTestsPath: templatePaths()['test-private'] }) : scaffoldPaths() }}</code></pre>
              </header>

              @if (draft().length === 0) {
                <generic-empty-state
                  [title]="'contentPage.noFilesTitle' | t"
                  [description]="'contentPage.noFilesDescription' | t"
                />
              } @else {
                <generic-tabs
                  #groupTabsRef
                  [attr.aria-label]="'contentPage.fileGroups' | t"
                  [tabs]="groupTabs()"
                  [activeId]="mainTab()"
                  (tabChange)="setMainTab($event.id === 'tests' ? 'tests' : 'code')"
                />
                <div
                  role="tabpanel"
                  [id]="groupTabsRef.panelId(mainTab())"
                  [attr.aria-labelledby]="groupTabsRef.tabId(mainTab())"
                >
                  <generic-tabs
                    #fileTabsRef
                    [attr.aria-label]="'contentPage.groupFiles' | t"
                    [tabs]="fileTabs()"
                    [activeId]="selectedFile()?.path ?? ''"
                    (tabChange)="selectFile($event.id)"
                  />

                  @if (filesOfMainTab().length === 0) {
                    <generic-empty-state
                      [title]="
                        (mainTab() === 'tests'
                          ? 'contentPage.noTestsTitle'
                          : 'contentPage.noCodeTitle'
                        ) | t
                      "
                      [description]="'contentPage.emptyGroupDescription' | t"
                    />
                  } @else if (selectedFile(); as file) {
                    <!-- The panel of the file tab: the kit points its aria-controls here. -->
                    <div
                      role="tabpanel"
                      [id]="fileTabsRef.panelId(file.path)"
                      [attr.aria-labelledby]="fileTabsRef.tabId(file.path)"
                    >
                      <div class="editor-pane" #filePane>
                        @if (editorWait(); as wait) {
                          <div
                            class="files__editor-loading"
                            data-testid="editor-repository-wait"
                            [attr.aria-busy]="wait === 'loading' ? 'true' : null"
                          >
                            @if (wait === 'loading') {
                              <generic-page-loading
                                [title]="'practicalAuthoringV2.editorWait.loadingTitle' | t"
                                [description]="'practicalAuthoringV2.editorWait.loadingBody' | t"
                                [level]="3"
                              />
                            } @else {
                              <p role="status">
                                {{ 'practicalAuthoringV2.editorWait.unavailable' | t }}
                              </p>
                            }
                          </div>
                        } @else {
                          @defer {
                            <app-monaco-editor
                              class="files__editor"
                              [value]="file.content"
                              (valueChange)="onFileContent(file.path, $event)"
                              [language]="languageForPath(file.path)"
                              [theme]="monacoTheme()"
                            />
                          } @placeholder {
                            <div class="files__editor-loading">
                              <generic-spinner
                                size="sm"
                                [label]="'contentPage.loadingEditor' | t"
                              />
                            </div>
                          } @loading {
                            <div class="files__editor-loading">
                              <generic-spinner
                                size="sm"
                                [label]="'contentPage.loadingEditor' | t"
                              />
                            </div>
                          }
                        }
                      </div>
                      <div class="file__actions">
                        @if (modifiedPaths().includes(file.path)) {
                          <span class="add__hint">{{ 'contentPage.unsavedChanges' | t }}</span>
                        }
                        <generic-button
                          variant="ghost"
                          size="sm"
                          destructive
                          (click)="requestRemoval(file.path)"
                        >
                          {{ 'contentPage.removeFile' | t }}
                        </generic-button>
                      </div>
                    </div>
                  }
                </div>
              }

              <div class="save-area">
                @if (contentSaved()) {
                  <p class="add__hint">{{ 'contentPage.contentSaved' | t }}</p>
                }
                @if (missingHint()) {
                  <p class="add__hint add__hint--warn">{{ missingHint() }}</p>
                }
                <generic-button
                  variant="secondary"
                  size="md"
                  [disabled]="savingContent()"
                  (click)="saveContent()"
                >
                  {{ (savingContent() ? 'contentPage.saving' : 'contentPage.saveContent') | t }}
                </generic-button>
                <generic-button
                  variant="primary"
                  size="md"
                  [disabled]="savingContent()"
                  (click)="saveAndReturnToCatalog()"
                >
                  {{ (savingContent() ? 'contentPage.saving' : 'contentPage.saveAndReturn') | t }}
                </generic-button>
              </div>
            </section>

            <section class="card">
              <h2>{{ 'contentPage.addProjectFileTitle' | t }}</h2>
              <form [formGroup]="addForm" (ngSubmit)="addFile()" class="add">
                <div class="add__row">
                  <label for="kind">{{ 'contentPage.fileKind' | t }}</label>
                  <select id="kind" formControlName="kind" (change)="onKindChange()">
                    <option value="readme">{{ 'contentPage.kindReadme' | t }}</option>
                    <option value="pom">
                      {{
                        language().code === 'JAVA'
                          ? ('contentPage.kindPom' | t)
                          : language().descriptor
                      }}
                    </option>
                    <option value="main">{{ 'contentPage.kindMain' | t }}</option>
                    <option value="test-public">{{ 'contentPage.kindPublicTest' | t }}</option>
                    <option value="test-private">{{ 'contentPage.kindPrivateTest' | t }}</option>
                  </select>
                  @if (isTestSelected()) {
                    <generic-input
                      [ariaLabel]="'contentPage.testFileNameAria' | t"
                      [placeholder]="testPlaceholder()"
                      [value]="addForm.controls.name.value"
                      (valueChange)="
                        addForm.controls.name.setValue($event); addForm.controls.name.markAsDirty()
                      "
                    />
                  }
                </div>
                <p class="add__hint">
                  {{ 'contentPage.filePath' | t }}
                  <code>{{ addPreview() }}</code>
                  @if (isTestSelected()) {
                    {{
                      (language().code === 'JAVA'
                        ? 'contentPage.testsInJava'
                        : 'autoGrading.languageFileTests'
                      ) | t
                    }}
                    {{
                      addValue().kind === 'test-private'
                        ? ('contentPage.privateTestHint' | t)
                        : ('contentPage.publicTestHint' | t)
                    }}.
                  }
                </p>
                <generic-button variant="ghost" size="sm" type="button" (click)="insertExample()">
                  {{ 'contentPage.useExample' | t }}
                </generic-button>
                <div class="editor-pane" #addPane>
                  @defer {
                    <app-monaco-editor
                      class="files__editor"
                      [value]="addContent()"
                      (valueChange)="onAddContentChange($event)"
                      [language]="addLanguage()"
                      [theme]="monacoTheme()"
                    />
                  } @placeholder {
                    <div class="files__editor-loading">
                      <generic-spinner size="sm" [label]="'contentPage.loadingEditor' | t" />
                    </div>
                  } @loading {
                    <div class="files__editor-loading">
                      <generic-spinner size="sm" [label]="'contentPage.loadingEditor' | t" />
                    </div>
                  }
                </div>
                @if (addError(); as message) {
                  <p class="add__error">{{ message }}</p>
                }
                <div class="add__actions">
                  <generic-button
                    variant="primary"
                    size="sm"
                    type="submit"
                    [disabled]="addForm.invalid"
                  >
                    {{ 'contentPage.add' | t }}
                  </generic-button>
                </div>
              </form>
            </section>
          }
        }
      } @else {
        <generic-empty-state
          [title]="'contentPage.notFoundTitle' | t"
          [description]="'contentPage.notFoundDescription' | t"
        />
      }

      @if (pendingRemoval(); as path) {
        <generic-confirm-modal
          destructive
          [open]="true"
          [title]="'contentPage.removeConfirm.title' | t: { name: fileName(path) }"
          [message]="'contentPage.removeConfirm.message' | t: { path: path }"
          [confirmLabel]="'contentPage.removeConfirm.confirm' | t"
          [cancelLabel]="'contentPage.removeConfirm.cancel' | t"
          (confirmed)="confirmRemoval()"
          (cancelled)="cancelRemoval()"
        >
          <p>{{ 'contentPage.removeConfirm.warning' | t }}</p>
        </generic-confirm-modal>
      }
      @if (pendingLeave()) {
        <generic-confirm-modal
          destructive
          [open]="true"
          [title]="'contentPage.unsavedLeave.title' | t"
          [message]="'contentPage.unsavedLeave.message.' + leaveScope() | t"
          [confirmLabel]="'contentPage.unsavedLeave.confirm' | t"
          [cancelLabel]="'contentPage.unsavedLeave.stay' | t"
          (confirmed)="confirmLeave()"
          (cancelled)="cancelLeave()"
        >
          <p>{{ 'contentPage.unsavedLeave.warning.' + leaveScope() | t }}</p>
        </generic-confirm-modal>
      }
    </section>
  `,
  styles: [
    `
      :host {
        display: block;
      }

      .content {
        display: grid;
        gap: var(--page-gap);
      }

      .statement-card {
        min-width: 0;
      }

      .statement-card:focus-visible {
        outline: 2px solid var(--tpi-primary);
        outline-offset: 2px;
      }

      .content__back {
        justify-self: start;
      }

      .content__header {
        display: flex;
        flex-wrap: wrap;
        align-items: center;
        justify-content: flex-start;
        gap: var(--space-3);
      }

      .content__header h1 {
        margin: 0;
      }

      .content__meta {
        display: flex;
        flex-wrap: wrap;
        gap: var(--space-2);
      }

      .card {
        display: grid;
        gap: 0.75rem;
        padding: 1rem;
        border: 1px solid var(--tpi-border, #e5e7eb);
        border-radius: var(--tpi-radius-md);
        background: var(--tpi-surface, #ffffff);
      }

      .template-heading {
        display: grid;
        gap: 0.5rem;
      }

      .statement {
        display: grid;
        gap: 0.75rem;
        min-width: 0;
        overflow-wrap: anywhere;
      }

      .statement__header {
        display: flex;
        flex-wrap: wrap;
        align-items: center;
        justify-content: space-between;
        gap: 1rem;
      }

      .statement__actions {
        justify-self: end;
      }

      .tree {
        margin: 0;
        max-width: 100%;
        overflow-x: auto;
        padding: 0.875rem 1rem;
        border: 1px solid var(--tpi-border, #e5e7eb);
        border-radius: var(--tpi-radius-sm, 4px);
        background: var(--tpi-bg, #f8fafc);
        color: var(--tpi-text, #111827);
        font-size: 0.8125rem;
        line-height: 1.7;
      }

      form {
        display: grid;
        gap: 0.75rem;
        justify-items: start;
      }

      /* A size container has no intrinsic width, so it takes the whole row instead of shrinking to 0. */
      app-technology-selector {
        justify-self: stretch;
      }

      input,
      select {
        padding: 0.5rem;
        border: 1px solid var(--tpi-border, #ccc);
        border-radius: 4px;
        font: inherit;
      }

      .preview {
        display: grid;
        gap: 0.5rem;
        padding-top: 0.75rem;
        border-top: 1px dashed var(--tpi-border);
      }

      .preview h3 {
        margin: 0;
        color: var(--tpi-text-secondary);
        font-size: var(--fs-small);
      }

      .editor-pane {
        width: 100%;
        height: 12rem;
        min-height: 8rem;
        max-height: 70vh;
        resize: vertical;
        overflow: hidden;
        border: 1px solid var(--tpi-border, #e5e7eb);
        border-radius: 0.375rem;
      }

      .files__editor {
        display: block;
        width: 100%;
        height: 100%;
      }

      .files__editor-loading {
        display: grid;
        place-items: center;
        height: 100%;
        border: 1px dashed var(--tpi-border, #e5e7eb);
        border-radius: 0.375rem;
        color: var(--tpi-text-secondary, #6b7280);
        font-size: 0.875rem;
      }

      .add {
        width: 100%;
      }

      .add__row {
        display: flex;
        flex-wrap: wrap;
        gap: 0.5rem;
        width: 100%;
      }

      .add__field {
        display: flex;
        flex-direction: column;
        gap: 0.25rem;
        flex: 1 1 12rem;
      }

      .add__row input {
        flex: 1;
        min-width: 12rem;
      }

      .add__hint {
        margin: 0;
        color: var(--tpi-text-secondary, #6b7280);
        font-size: 0.8125rem;
      }

      .add__hint code {
        font-family: monospace;
      }

      .add__error {
        margin: 0;
        color: var(--tpi-danger, #b91c1c);
        font-size: 0.8125rem;
      }

      .add__actions {
        display: flex;
        justify-content: flex-end;
        gap: 0.5rem;
        width: 100%;
      }

      .file__actions {
        display: flex;
        align-items: center;
        justify-content: space-between;
        gap: 0.5rem;
      }

      /* The save closes the page: at the right, as every action of the app. */
      .save-area {
        display: flex;
        flex-direction: column;
        align-items: flex-end;
        gap: 0.5rem;
      }

      .add__hint--warn {
        color: var(--tpi-warning, #b45309);
      }
    `,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  providers: [ChallengeAuthoringService, ChallengeProvisioningPoller, TechnologySelectionStore],
})
export class ChallengeContentPageComponent implements OnDestroy, LeaveConfirmable {
  /**
   * Service that loads and edits the challenge content, exposed for the template.
   */
  readonly service = inject(ChallengeAuthoringService);
  readonly teaching = inject(TeachingOptionsService);
  private readonly i18n = inject(I18nPort);
  private readonly injector = inject(Injector);
  private readonly toast = inject(ToastService);
  private readonly vpcrFlag = inject(VPCR_ENABLED);
  readonly destination = signal<TeachingDestination | undefined>(undefined);
  readonly destinationLabel = computed(() => {
    const chosen = this.destination();
    const options = this.teaching.options();
    return (
      options.cohorts.find(cohort => cohort.value === chosen?.cohortId)?.label ??
      options.courses.find(course => course.value === chosen?.courseId)?.label ??
      ''
    );
  });
  readonly invalidDestinationContext = computed(
    () =>
      this.teaching.enabled() &&
      !this.teaching.loading() &&
      (Boolean(this.courseId()) || Boolean(this.cohortId())) &&
      !validTeachingDestination(this.teaching.options(), this.courseId(), this.cohortId()),
  );

  private readonly fb = inject(NonNullableFormBuilder);

  private readonly router = inject(Router);

  private readonly route = inject(ActivatedRoute);

  private readonly storage = inject(DRAFT_STORAGE);
  private readonly destroyRef = inject(DestroyRef);

  private readonly themeService = inject(ThemeService);
  private readonly courses = inject(CoursesService);
  private readonly breadcrumbs = inject(BreadcrumbService);

  readonly effectiveCourseCohortId = computed(() => {
    return this.cohortId() ?? this.authoringContext().courseCohortId ?? this.courseId() ?? null;
  });

  private readonly crumbCourse = rxResource({
    params: () => this.effectiveCourseCohortId() ?? undefined,
    stream: ({ params }) =>
      this.courses.getCohortById(params).pipe(catchError(() => of(undefined))),
  });

  readonly parentCrumb = computed<ParentCrumb>(() => {
    const courseId = this.effectiveCourseCohortId();
    if (courseId) {
      const course = this.crumbCourse.hasValue() ? this.crumbCourse.value() : undefined;
      const courseLabel = course ? cohortDisplayName(course) : null;
      return authoringParentCrumbs(
        courseId,
        courseLabel,
        this.authoringContext().returnUrl,
        this.i18n,
      );
    }
    return null;
  });

  /** Query parameters of the entry URL, so the authoring context stays current. */
  private readonly queryParams = toSignal(this.route.queryParamMap, {
    initialValue: this.route.snapshot.queryParamMap,
  });

  /** Course context carried by the entry link (`origin=course`). */
  private readonly authoringContext = computed(() =>
    readChallengeAuthoringContext(this.queryParams()),
  );

  /** Back destination: the safe course return URL, or the catalog standalone. */
  readonly backTarget = computed<readonly string[] | UrlTree>(() => {
    const returnUrl = this.authoringContext().returnUrl;
    if (returnUrl) {
      return this.router.parseUrl(returnUrl);
    }
    const cohortId = this.effectiveCourseCohortId();
    return cohortId ? this.router.createUrlTree(['/courses', cohortId, 'general']) : ['/courses'];
  });

  /** Hands the challenge back to the roadmap node editor that opened the flow, if any. */
  readonly backState = computed(() =>
    nodeHandBackState(this.authoringContext(), this.challengeId()),
  );

  /** Translation key of the back link, which names the course it returns to. */
  readonly backLabelKey = computed(() => {
    const context = this.authoringContext();
    if (context.returnTo === 'content') return 'contentPage.backToContent';
    if (returnsToNode(context)) return 'challengeForm.backToNode';
    return context.returnUrl ? 'challengeForm.backToCourse' : 'contentPage.back';
  });

  /** Whether the screen renders `.content__header`, which hosts the back link to the left of `h1`. */
  readonly showsContentHeader = computed(
    () =>
      !this.needsCourse() &&
      !this.pageLoading() &&
      !this.ensureError() &&
      !this.repositoryPending() &&
      !this.loadFailed() &&
      !this.reviewWizard() &&
      !this.sqlWizard() &&
      !!this.challengeDetail() &&
      (!this.isInline() || !this.inlineKeyEditable()),
  );

  /**
   * Translation key of the save, which names where it returns: the unit the roadmap wizard adds the
   * challenge to (the wizard ends by itself once the content is saved), the roadmap node that
   * opened it, the course or the catalog.
   */
  readonly saveAndReturnLabelKey = computed(() => {
    const context = this.authoringContext();
    if (context.returnTo === 'content') return 'contentPage.saveAndReturnToUnit';
    if (returnsToNode(context)) return 'contentPage.saveAndReturnToNode';
    return context.returnUrl
      ? 'contentPage.saveAndReturnToCourse'
      : 'contentPage.saveAndReturnToCatalog';
  });

  /**
   * Challenge identifier carried by the route parameter.
   */
  readonly challengeId = input<string>();

  /**
   * Course carried by the route query parameters, when the hand-off knows it.
   */
  readonly courseId = input<string>();

  /**
   * Course cohort (comisión) carried by the route query parameters, when the
   * entry knows it. It resolves the Git configuration ahead of the course.
   */
  readonly cohortId = input<string>();

  /**
   * Practical challenge type carried by the route query parameters, when the
   * entry link already knows the professor's choice. When absent the default
   * (algorithms with automatic tests) is used, and the professor can still
   * change it in the course form when the entry did not carry a course.
   */
  readonly type = input<string>();

  /**
   * Course the professor is authoring the challenge for. It travels with the
   * Motor hand-off and resolves the Git configuration of the template, so the
   * page asks for it when the route did not carry one.
   */
  readonly courseChosen = signal<string | undefined>(undefined);

  /**
   * Course cohort (comisión) the professor is authoring the challenge for,
   * optional. When present it wins over the course to resolve the Git
   * configuration; absent, the backend falls back to the course.
   */
  readonly cohortChosen = signal<string | undefined>(undefined);

  /**
   * Practical challenge type the professor chose for the hand-off. It defaults
   * to algorithms with automatic tests, the service's default when none travels.
   */
  readonly typeChosen = signal<ChallengeType>(ChallengeType.AlgorithmsWithAutomaticTests);

  /** Repository locations displayed in the project tree and used for new files. */
  readonly languageCatalog = inject(LanguageCatalogService);
  readonly language = computed(() =>
    this.languageCatalog.definition(this.challengeDetail()?.language ?? 'JAVA'),
  );
  readonly templatePaths = computed(() => this.language().setupPaths);
  readonly testPlaceholder = computed(() => this.language().setupExamples['test-public']);

  /**
   * Known modalities; the backend resolver decides availability for the selected technologies.
   */
  readonly typeOptions = computed(() => Object.values(ChallengeType));
  readonly typeSelectOptions = computed(() => {
    this.i18n.lang();
    return this.typeOptions().map(value => ({
      value,
      label: this.i18n.t('contentPage.type.' + value),
    }));
  });

  /** Whether the challenge is solved in the browser (bug hunting or code completion). */
  readonly isInline = computed(() => isInlineType(this.challengeDetail()?.type));

  /** Repository path of the code of an inline challenge: the main source of its language. */
  readonly inlineSourcePath = computed(() => this.language().mainSource || INLINE_SOURCE_PATH);

  /** Name of the file of the code of an inline challenge, shown above its editor. */
  readonly inlineFileName = computed(() => fileNameOf(this.inlineSourcePath()));

  /** Code the student of an inline challenge reads. */
  readonly inlineSource = computed(
    () => this.draft().find(file => file.path === this.inlineSourcePath())?.content ?? '',
  );

  /** Content of the answer key file of an inline challenge, if any. */
  private readonly inlineKeyFile = computed(
    () => this.draft().find(file => file.path === ANSWER_KEY_PATH)?.content,
  );

  /** Type of the inline challenge being authored. */
  readonly inlineType = computed(() => this.challengeDetail()?.type ?? ChallengeType.BugHunting);

  /** Whether the answer key can be edited in the form (it is absent or JSON). */
  readonly inlineKeyEditable = computed(() => {
    const file = this.inlineKeyFile();
    return !file?.trim() || fromAnswerKeyFile(file, this.inlineType()) !== undefined;
  });

  /**
   * The answer key as the professor edits it, empty options included: the
   * file drops them, so reading the key back from it would lose a new empty
   * option the moment it is added.
   */
  private readonly editedInlineKey = signal<AnswerKeyDraft | undefined>(undefined);

  /** Answer key of the inline challenge, with one blank per marker of the code. */
  readonly inlineKey = computed<AnswerKeyDraft>(() => {
    const type = this.inlineType();
    const file = this.inlineKeyFile();
    const edited = this.editedInlineKey();
    const key =
      edited?.type === type
        ? edited
        : ((file?.trim() ? fromAnswerKeyFile(file, type) : undefined) ?? emptyAnswerKey(type));
    return type === ChallengeType.CodeCompletion
      ? syncBlanksWithSource(key, this.inlineSource())
      : key;
  });

  /** Whether the challenge is an SQL query, authored with its answer key and no project. */
  readonly isSql = computed(() => this.challengeDetail()?.type === ChallengeType.SqlQuery);

  /** Whether the challenge is a virtual peer code review, authored through the VPCR workbench. */
  readonly isReview = computed(
    () => this.vpcrFlag && this.challengeDetail()?.type === ChallengeType.VirtualPeerCodeReview,
  );

  /** Whether the VPCR authoring workbench takes the page. */
  readonly reviewWizard = computed(() => this.isReview() && !!this.challengeDetail());

  /** Child workbench used when authoring VPCR content. */
  readonly reviewWorkbench = viewChild(ReviewAuthoringWorkbenchComponent);

  /** Content of the SQL answer key file, if any. */
  private readonly sqlKeyFile = computed(
    () => this.draft().find(file => file.path === ANSWER_KEY_PATH)?.content,
  );

  /** Whether the SQL answer key can be edited in the form (it is absent or JSON). */
  readonly sqlKeyEditable = computed(() => {
    const file = this.sqlKeyFile();
    return !file?.trim() || fromSqlAnswerKeyFile(file) !== undefined;
  });

  /** The SQL key as the professor edits it, so a half typed value survives until it is saved. */
  private readonly editedSqlKey = signal<SqlAnswerKeyDraft | undefined>(undefined);

  /** Answer key of the SQL challenge. */
  readonly sqlKey = computed<SqlAnswerKeyDraft>(() => {
    const file = this.sqlKeyFile();
    const edited = this.editedSqlKey();
    // A baseline refresh can replace the draft file under the cache: the file wins then.
    const pending = edited && file === toSqlAnswerKeyFile(edited) ? edited : undefined;
    return (
      pending ?? (file?.trim() ? fromSqlAnswerKeyFile(file) : undefined) ?? emptySqlAnswerKey()
    );
  });

  /** Text the SQL editor of the student starts with. */
  readonly sqlStarter = computed(
    () => this.draft().find(file => file.path === SQL_STARTER_PATH)?.content ?? '',
  );

  /**
   * Replaces the answer key of the SQL challenge.
   * @param key the answer key
   */
  onSqlKey(key: SqlAnswerKeyDraft): void {
    this.sqlRemoteIssues.set([]);
    this.contentError.set(undefined);
    this.editedSqlKey.set(key);
    this.upsertDraftFile(ANSWER_KEY_PATH, toSqlAnswerKeyFile(key));
  }

  /**
   * Replaces the starter of the SQL challenge. An empty starter removes the file: it is optional.
   * @param content the starter text
   */
  onSqlStarter(content: string): void {
    if (content.trim()) this.upsertDraftFile(SQL_STARTER_PATH, content);
    else this.removeFile(SQL_STARTER_PATH);
  }

  /** Whether the SQL setup wizard takes the page: an SQL challenge whose key the form can edit. */
  readonly sqlWizard = computed(() => this.isSql() && this.sqlKeyEditable());

  /** Reads and saves the name of the SQL challenge, which lives in the engine definition. */
  private readonly titleEditor = injectChallengeTitleEditor(() =>
    this.isSql() ? this.challengeId() : undefined,
  );

  /** Name the SQL challenge has: the engine's once it answered, the detail's until then. */
  private readonly loadedSqlTitle = computed(
    () => this.titleEditor.title() ?? this.challengeDetail()?.title ?? '',
  );

  /** Whether the professor typed a name since the last save, which no late read may replace. */
  private readonly sqlTitleTyped = signal(false);

  /**
   * Name of the SQL challenge as the professor edits it. A new loaded name (the engine answering
   * after the detail, or a save) starts it again, unless the professor already typed one.
   */
  readonly sqlTitle = linkedSignal<string, string>({
    source: this.loadedSqlTitle,
    computation: (loaded, previous) =>
      previous && untracked(this.sqlTitleTyped) ? previous.value : loaded,
  });

  /** Whether the edited name differs from the saved one. */
  readonly sqlTitleDirty = computed(() => this.sqlTitle().trim() !== this.loadedSqlTitle().trim());

  /**
   * Replaces the name of the SQL challenge. It is saved with the rest of the setup.
   * @param title the name typed in the wizard
   */
  onSqlTitle(title: string): void {
    this.sqlTitleTyped.set(true);
    this.sqlTitle.set(title);
    this.contentSaved.set(false);
  }

  /** Saves the whole SQL setup (name, statement, key and starter) and returns to the origin. */
  saveSqlSetup(): void {
    if (this.savingContent()) return;
    this.savingContent.set(true);
    this.commitContent(() => {
      this.toast.success(this.i18n.t('sqlSetup.savedToast'));
      this.returnToOrigin();
    });
  }

  /**
   * Replaces the code of an inline challenge and, for code completion, keeps
   * one blank per marker in the answer key.
   * @param content the code
   */
  onInlineSource(content: string): void {
    this.upsertDraftFile(this.inlineSourcePath(), content);
    if (this.inlineType() === ChallengeType.CodeCompletion && this.inlineKeyEditable()) {
      this.upsertDraftFile(
        ANSWER_KEY_PATH,
        toAnswerKeyFile(this.inlineKey(), this.inlineSourcePath()),
      );
    }
  }

  /**
   * Replaces the answer key of an inline challenge.
   * @param key the answer key
   */
  onInlineKey(key: AnswerKeyDraft): void {
    this.editedInlineKey.set(key);
    this.upsertDraftFile(ANSWER_KEY_PATH, toAnswerKeyFile(key, this.inlineSourcePath()));
  }

  /**
   * Writes a file of the working copy, adding it when it is absent.
   * @param path repository relative path
   * @param content file content
   */
  private upsertDraftFile(path: string, content: string): void {
    this.draft.update(files =>
      files.some(file => file.path === path)
        ? files.map(file => (file.path === path ? { ...file, content } : file))
        : [...files, { path, content }],
    );
    this.persistDraft();
  }

  /**
   * An inline template needs a README derived from the title and statement.
   * Synchronize generated content before saving, preserving manual edits.
   */
  private ensureInlineReadme(): void {
    if (!this.isInline() && !this.isSql()) return;
    const detail = this.challengeDetail();
    const current = this.draft().find(file => file.path === INLINE_README_PATH);
    // Only synchronize a README that still matches the previously generated content.
    if (current && current.content !== `# ${detail?.title ?? ''}\n\n${detail?.statement ?? ''}\n`)
      return;
    this.upsertDraftFile(
      INLINE_README_PATH,
      `# ${detail?.title ?? ''}\n\n${(this.statement().trim() ? this.statement() : detail?.statement) ?? ''}\n`,
    );
  }

  /**
   * Whether the app is on the dark theme, so the embedded editors match it.
   */
  readonly isDarkMode = computed(() => this.themeService.theme() === 'dark');

  /**
   * Monaco theme of the embedded editors, following the app theme.
   */
  readonly monacoTheme = computed(() => (this.isDarkMode() ? 'vs-dark' : 'vs'));

  /**
   * Repository provisioning of the selected challenge: practical answers a challenge as soon as
   * it is prepared and creates its repository in the background.
   */
  readonly provisioning = inject(ChallengeProvisioningPoller);

  /**
   * Whether the challenge already exists in practical: prepared from the creation screen, or
   * on an earlier visit. Such a challenge skips the hand-off form.
   */
  readonly alreadyPrepared = computed(() => {
    const id = this.challengeId();
    return isWellFormedIdentifier(id) && this.challengeDetail()?.id === id;
  });

  /** Whether the page is still finding out if the challenge was already prepared. */
  private readonly checkingPrepared = computed(
    () =>
      isWellFormedIdentifier(this.challengeId()) &&
      !this.courseChosen() &&
      !this.alreadyPrepared() &&
      this.challenge.isLoading(),
  );

  /**
   * Whether the page still needs the course before it can prepare anything: only a challenge
   * practical does not have yet.
   */
  readonly needsCourse = computed(
    () =>
      !this.courseChosen() &&
      !this.alreadyPrepared() &&
      !this.checkingPrepared() &&
      (!this.challenge.error() || httpStatus(this.challenge.error()) === 404),
  );

  /**
   * Whether the prepared challenge is still waiting for its repository. A `null` status is not an
   * answer yet: the poller reports it until an authoring source provides one, so the page shows
   * the content instead of a repository that nobody said is being created.
   */
  readonly repositoryPending = computed(() => {
    if (this.isReview()) return false;
    const status = this.provisioning.status();
    return (
      this.alreadyPrepared() &&
      !this.saveFoundProvisioning() &&
      ((status !== null && status !== 'READY') ||
        isChallengeProvisioningConflict(this.filesResource.error()))
    );
  });

  /**
   * Whether a save was refused because the repository is being created again. The content
   * already loaded stays on screen, but no code editor opens until the repository is ready.
   */
  readonly saveFoundProvisioning = signal(false);

  /**
   * Why the code editors hold a notice instead of Monaco after such a refused save, or null when
   * they are shown: `loading` while the repository is created, `unavailable` when it failed.
   */
  readonly editorWait = computed<'loading' | 'unavailable' | null>(() => {
    if (!this.saveFoundProvisioning()) return null;
    const status = this.provisioning.status();
    if (status === 'READY') return null;
    return status === 'FAILED' ? 'unavailable' : 'loading';
  });

  /**
   * Whether the challenge or its template could not be read. A repository still being created
   * is not a failure: the page waits for it.
   */
  readonly loadFailed = computed(() => {
    const filesError = this.filesResource.error();
    return (
      !!this.challenge.error() || (!!filesError && !isChallengeProvisioningConflict(filesError))
    );
  });

  /**
   * Form the professor uses to choose the course, the optional course cohort
   * and the challenge type when the entry did not carry a course.
   */
  readonly courseForm = this.fb.group({
    course: ['', [Validators.required]],
    cohort: [''],
    type: [ChallengeType.AlgorithmsWithAutomaticTests, [Validators.required]],
  });

  readonly selection = inject(TechnologySelectionStore);
  private readonly selectedType = toSignal(this.courseForm.controls.type.valueChanges, {
    initialValue: this.courseForm.controls.type.value,
  });
  readonly compositionValid = computed(
    () =>
      this.languageCatalog.ready() &&
      this.selection.resolved() &&
      this.selection.challengeType() === this.selectedType(),
  );
  readonly technologyReasons = computed(() =>
    Object.fromEntries(
      this.selection.options().map(option => [option.id, this.selection.disabledReason(option)]),
    ),
  );
  readonly availableTechnologyCount = computed(
    () => this.selection.options().filter(option => option.available).length,
  );

  chooseType(value: string): void {
    if (isChallengeType(value)) this.courseForm.controls.type.setValue(value);
  }

  /**
   * Challenge detail resource, exposed for the template.
   */
  readonly challenge = this.service.challenge;

  /**
   * Template files resource, exposed for the template.
   */
  readonly filesResource = this.service.templateFiles;

  /**
   * Content readiness resource, exposed for the template.
   */
  readonly contentStatus = this.service.contentStatus;

  /**
   * Challenge detail, or undefined while the resource has no value.
   */
  readonly challengeDetail = computed(() =>
    this.challenge.hasValue() ? this.challenge.value() : undefined,
  );

  /**
   * Content readiness, or undefined while the resource has no value.
   */
  readonly status = computed(() =>
    this.contentStatus.hasValue() ? this.contentStatus.value() : undefined,
  );

  /**
   * Whether the readiness read failed for a reason the user should know about. The transient 409
   * `challenge-provisioning` (repository still being created) is an expected state, so it is
   * treated as pending. This read skips the global error toast, so the page owns every other
   * failure.
   */
  readonly statusFailed = computed(() => {
    const error = this.contentStatus.error();
    return !!error && !isChallengeProvisioningError(error);
  });

  /**
   * Friendly sentence of the pieces still missing, shown as a small hint next
   * to the save button instead of a prominent banner on entry.
   */
  readonly missingHint = computed(() => {
    this.i18n.lang();
    return friendlyMissing(this.i18n, this.status()?.missing ?? []);
  });

  /**
   * Base name of a template file, the label of its tab.
   * @param path the repository relative path of a template file
   * @returns the file name
   */
  fileName(path: string): string {
    return fileNameOf(path);
  }

  /**
   * Working copy of the template files the professor edits. It is seeded from
   * the loaded files and never clobbers edits on a background refresh.
   */
  readonly draft = signal<WorkspaceFileDto[]>([]);

  /**
   * Paths the template had when it was loaded, used to tell a removal (a path
   * that disappears) from a file that was only added in this session.
   */
  readonly originalPaths = signal<ReadonlySet<string>>(new Set());

  /** Snapshot of the server files that the current draft started from. */
  readonly originalFiles = signal<WorkspaceFileDto[]>([]);

  /**
   * Form used to add a new file: its kind, its name and its content, so it is
   * created in a single step. The professor never types the layout path.
   */
  readonly addForm = this.fb.group({
    kind: ['readme' as TemplateFileKind, [Validators.required]],
    name: ['', [nameRequiredForTests]],
    content: [''],
  });

  /**
   * Live value of the add form, so the path preview stays reactive.
   */
  protected readonly addValue = toSignal(this.addForm.valueChanges, {
    initialValue: this.addForm.getRawValue(),
  });

  /**
   * Whether the add form currently targets a test case.
   */
  readonly isTestSelected = computed(() => {
    const kind = this.addValue().kind;
    return kind !== undefined && isTestKind(kind);
  });

  /**
   * Live content of the add form, exposed to the embedded editor.
   */
  readonly addContent = computed(() => this.addValue().content ?? '');

  /**
   * Monaco language of the content being added: Java for source and tests.
   */
  readonly scaffoldPaths = computed(() =>
    this.language()
      .scaffolding.map(file => file.path)
      .join('\n'),
  );
  readonly languageForPath = monacoLanguageForPath;
  readonly addLanguage = computed(() => monacoLanguageForPath(this.addPreview()));

  /**
   * Preview of the repository path the add form would create.
   */
  readonly addPreview = computed(() => {
    const kind = this.addValue().kind ?? 'readme';
    const name = (this.addValue().name ?? '').trim();
    return this.language().setupPath(kind, name);
  });

  /**
   * Message of the last add attempt (for example, a duplicate path).
   */
  readonly addError = signal<string | undefined>(undefined);

  /**
   * Path of the file the editor must open, set to the file that was just added
   * or selected, so it opens without an extra click.
   */
  readonly selectedFilePath = signal<string | undefined>(undefined);

  /**
   * Main tab of the template browser: the Maven project group or tests
   * group. Below it, one tab per file of the group.
   */
  readonly mainTab = signal<'code' | 'tests'>('code');

  /**
   * Project files of the working copy, without the statement file: the
   * consigna is authored in its own editor, not as a code file.
   */
  readonly codeFiles = computed(() =>
    this.draft().filter(
      file => !isLanguageTestPath(file.path, this.language()) && !isStatementFile(file.path),
    ),
  );

  /** Public tests are optional for a complete challenge template. */
  readonly publicTestFiles = computed(() =>
    this.draft().filter(file => file.path.startsWith(`${this.templatePaths()['test-public']}/`)),
  );

  /** Hidden tests are mandatory and must not be exposed to students. */
  readonly hiddenTestFiles = computed(() =>
    this.draft().filter(file => file.path.startsWith(`${this.templatePaths()['test-private']}/`)),
  );

  /**
   * Test files of the working copy.
   */
  readonly testFiles = computed(() =>
    this.draft().filter(file => isLanguageTestPath(file.path, this.language())),
  );

  /**
   * Files of the active main tab, as file tabs.
   */
  readonly filesOfMainTab = computed(() =>
    this.mainTab() === 'code' ? this.codeFiles() : this.testFiles(),
  );

  /** The two groups of the template browser, as kit tabs. */
  readonly groupTabs = computed<GenericTabItem[]>(() => {
    this.i18n.lang();
    return [
      { id: 'code', label: this.i18n.t('contentPage.tabProject') },
      { id: 'tests', label: this.i18n.t('contentPage.tabTests') },
    ];
  });

  /** One kit tab per file of the active group; a file with unsaved changes says so in its name. */
  readonly fileTabs = computed<GenericTabItem[]>(() => {
    this.i18n.lang();
    const modified = this.modifiedPaths();
    return this.filesOfMainTab().map(file => ({
      id: file.path,
      label: modified.includes(file.path)
        ? `${this.fileName(file.path)} · ${this.i18n.t('contentPage.unsavedChanges')}`
        : this.fileName(file.path),
    }));
  });

  /** The open file of the group, or none while the group is empty. */
  readonly selectedFile = computed(() => {
    const files = this.filesOfMainTab();
    return files.find(file => file.path === this.selectedFilePath()) ?? files.at(0);
  });

  /**
   * Paths of the working copy whose content differs from the saved template
   * (including files added in this session), flagged in the explorer.
   */
  readonly modifiedPaths = computed(() => {
    if (!this.filesResource.hasValue()) {
      return [];
    }
    return diffFiles(this.filesResource.value() ?? [], this.draft())
      .filter(diff => diff.kind !== 'removed')
      .map(diff => diff.path);
  });

  /**
   * Whether the working copy differs from the template the backend returned,
   * i.e. there are local changes not yet saved. Drives the local-draft
   * persistence and the discard affordance.
   */
  readonly hasLocalChanges = computed(() => {
    if (!this.filesResource.hasValue()) {
      return false;
    }
    return diffFiles(this.filesResource.value() ?? [], this.draft()).length > 0;
  });

  /**
   * Whether a content save is in flight.
   */
  readonly savingContent = signal(false);

  /**
   * Message of the last content save failure, or undefined once it succeeds.
   */
  readonly contentError = signal<string | undefined>(undefined);
  readonly sqlRemoteIssues = signal<readonly SqlSetupIssue[]>([]);

  /**
   * Whether the last content save succeeded.
   */
  readonly contentSaved = signal(false);

  /**
   * Whether the Motor hand-off is being materialized before selecting the
   * challenge.
   */
  readonly ensuring = signal(false);
  readonly pageLoading = computed(
    () =>
      !this.needsCourse() &&
      (this.ensuring() ||
        this.checkingPrepared() ||
        ((isKeyAuthoredType(this.typeChosen()) || this.isInline() || this.isSql()) &&
          // Only the first read: the reload after a save keeps the editor and what it shows.
          ((this.challenge.isLoading() && !this.challenge.hasValue()) ||
            (this.filesResource.isLoading() && !this.filesResource.hasValue())))),
  );

  /**
   * Message of the last Motor hand-off failure, or undefined once it succeeds.
   */
  readonly ensureError = signal<string | undefined>(undefined);

  /**
   * Statement draft the professor edits, seeded from the loaded challenge.
   */
  readonly statement = signal('');
  readonly editingStatement = signal(true);
  private readonly savedStatement = signal('');
  private readonly editStatementButton = viewChild<GenericButton>('editStatementButton');
  private manualStatementHeight = 0;
  private lastAutoStatementHeight = 0;

  /**
   * Debounced copy of the statement draft that feeds the live preview, so a
   * Mermaid diagram is not re-rendered on every keystroke.
   */
  readonly previewSource = signal('');

  /**
   * Whether the live statement preview is enabled for the type of the loaded
   * challenge.
   */
  readonly showStatementPreview = computed(() =>
    supportsStatementPreview(this.challengeDetail()?.type),
  );

  /**
   * Whether the edited statement differs from the loaded one.
   */
  readonly statementDirty = computed(
    () => this.statement().trim() !== this.savedStatement().trim(),
  );

  /**
   * Inline error of the statement field, shown when a save is attempted with
   * an empty statement; undefined otherwise.
   */
  readonly statementError = signal<string | undefined>(undefined);

  /**
   * Statement saves that ended well, so the inline workbench closes its dialog even when the save
   * had nothing to send and ended at once.
   */
  readonly statementSaves = signal(0);

  /**
   * Challenge id the per-challenge state was prepared for, so a route change
   * to another challenge resets it.
   */
  private preparedChallengeId: string | undefined;

  /** Last repository state seen, so only a change to READY reloads the reads it refused. */
  private previousProvisioningStatus: string | null | undefined;

  /** Challenge already sent to the template editor, so the redirect runs once. */
  private redirectedToEditor: string | undefined;

  /** Challenge whose creation language was already applied to the form. */
  private languageAppliedFor: string | undefined;

  /**
   * Resizable panes that host the embedded Monaco editors.
   */
  private readonly filePane = viewChild<ElementRef<HTMLElement>>('filePane');
  private readonly addPane = viewChild<ElementRef<HTMLElement>>('addPane');
  private readonly statementField = viewChild<GenericTextarea, ElementRef<HTMLElement>>(
    GenericTextarea,
    {
      read: ElementRef,
    },
  );

  /**
   * Observers that persist each editor pane height while it is resized.
   */
  private readonly paneObservers: ResizeObserver[] = [];

  /**
   * Panes already wired, so an effect never observes the same element twice.
   */
  private readonly observedPanes = new Set<HTMLElement>();

  /**
   * Pending debounce timers of the pane height persistence, per storage key.
   */
  private readonly paneSaveTimers = new Map<string, ReturnType<typeof setTimeout>>();

  /**
   * Generation of the in-flight Motor hand-off, so a late response for a
   * previous challenge never selects over the current one.
   */
  private ensureGeneration = 0;
  private ensureSubscription?: Subscription;

  /**
   * Challenge id whose statement draft was already seeded.
   */
  private seededStatementId: string | undefined;

  /**
   * Challenge id whose working copy was already seeded. Gates the local-draft
   * persistence so it never clears a stored draft before the copy is loaded.
   */
  private seededWorkingCopyId: string | undefined;

  /** File whose removal is waiting for confirmation, or null. */
  readonly pendingRemoval = signal<string | null>(null);

  /** Holds the navigation that leaves the page while its confirmation is open. */
  private readonly leave = injectHeldNavigation();

  /** Navigation held back by the leave guard while its confirmation is open. */
  readonly pendingLeave = this.leave.pending;

  /** What the leave confirmation says is at stake. */
  readonly leaveScope = signal<'statement' | 'saving' | 'review'>('statement');

  constructor() {
    this.breadcrumbs.bindParentCrumb(() => this.parentCrumb());
    this.teaching.load();

    // The web stacks the platform offers are only read while this screen is creating: the editor
    // of an existing challenge never shows the selector, so it never pays for the read.
    effect(() => {
      if (this.needsCourse()) this.selection.openStacks();
    });

    // The browser asks before the tab is closed or reloaded with work that is only in memory.
    // In-app navigation is covered by the leave guard.
    effect(onCleanup => {
      if (!this.hasUnsavedWork() || typeof window === 'undefined') return;
      const handler = (event: BeforeUnloadEvent): void => {
        event.preventDefault();
        event.returnValue = '';
      };
      window.addEventListener('beforeunload', handler);
      onCleanup(() => window.removeEventListener('beforeunload', handler));
    });
    // Angular reuses this instance when only the route parameter changes (for
    // example, browser back and forward between two authoring URLs), so the
    // per-challenge state resets first, before anything runs with the previous
    // challenge's data.
    effect(() => {
      const id = this.challengeId();
      if (this.preparedChallengeId === id) {
        return;
      }
      if (this.preparedChallengeId !== undefined) this.selection.replace([]);
      this.preparedChallengeId = id;
      this.ensureGeneration++;
      this.ensureSubscription?.unsubscribe();
      this.provisioning.stop();
      this.ensuring.set(false);
      this.ensureError.set(undefined);
      this.courseChosen.set(undefined);
      this.cohortChosen.set(undefined);
      this.destination.set(undefined);
      this.typeChosen.set(ChallengeType.AlgorithmsWithAutomaticTests);
      this.courseForm.reset({
        course: '',
        cohort: '',
        type: ChallengeType.AlgorithmsWithAutomaticTests,
      });
      this.addForm.reset({ kind: 'readme' as TemplateFileKind, name: '', content: '' });
      this.addError.set(undefined);
      this.contentSaved.set(false);
      this.contentError.set(undefined);
      this.saveFoundProvisioning.set(false);
      this.sqlRemoteIssues.set([]);
      this.savingContent.set(false);
      this.sqlTitleTyped.set(false);
      this.statement.set('');
      this.savedStatement.set('');
      this.editingStatement.set(true);
      this.editedInlineKey.set(undefined);
      this.editedSqlKey.set(undefined);
      this.previewSource.set('');
      this.statementError.set(undefined);
      // Reads the challenge right away: one practical already has (prepared from the creation
      // screen) skips the hand-off form; a missing one answers 404 and the form asks for it.
      if (isWellFormedIdentifier(id)) {
        untracked(() => this.service.select(id));
      }
    });

    // Learns the repository state from the challenge detail, the create response or a template
    // read refused while it is being created. The poller only polls while it is not ready.
    effect(() => {
      const id = this.challengeId();
      const detail = this.challengeDetail();
      const hint = this.service.provisioningHint();
      const filesError = this.filesResource.error();
      if (!isWellFormedIdentifier(id) || detail?.id !== id) return;
      untracked(() => {
        if (detail?.id === id && detail.provisioningStatus) {
          this.provisioning.observe(id, detail.provisioningStatus, detail.provisioningErrorCode);
        } else if (hint?.challengeId === id) {
          this.provisioning.observe(id, hint.status, hint.errorCode);
        } else if (isChallengeProvisioningConflict(filesError)) {
          // The refusal is also answered for a FAILED repository: it only decides when nothing
          // else reported the state, and the polling then reads the real one.
          this.provisioning.markProvisioning(id);
        }
      });
    });

    // Once the repository is ready, reads the challenge, its template and its readiness again:
    // the reads refused while it was being created are not retried on their own.
    effect(() => {
      const status = this.provisioning.status();
      untracked(() => {
        const previous = this.previousProvisioningStatus;
        this.previousProvisioningStatus = status ?? undefined;
        if (status === 'READY' && previous !== undefined && previous !== 'READY') {
          this.saveFoundProvisioning.set(false);
          this.service.reload();
        }
      });
    });

    // A repository challenge already prepared is authored in the template editor; only the
    // inline, SQL and VPCR challenges keep their authoring flow here.
    effect(() => {
      const id = this.challengeId();
      const detail = this.challengeDetail();
      if (
        !isWellFormedIdentifier(id) ||
        detail?.id !== id ||
        isKeyAuthoredType(detail.type) ||
        this.isReview() ||
        this.courseChosen() ||
        this.redirectedToEditor === id
      ) {
        return;
      }
      this.redirectedToEditor = id;
      untracked(() => {
        const context = this.authoringContext();
        void this.leave.runUnguarded(() =>
          this.router.navigate(['/challenges/practical/edit', id], {
            replaceUrl: true,
            ...(Object.keys(context).length ? { queryParams: { ...context } } : {}),
          }),
        );
      });
    });

    // A route language may prefill a catalog id, never manufacture a composition or default Java.
    effect(() => {
      const id = this.challengeId();
      const language = this.authoringContext().language;
      if (!language || !this.languageCatalog.ready() || this.languageAppliedFor === id) return;
      this.languageAppliedFor = id;
      const matches = this.selection.options().filter(option => option.language === language);
      if (matches.length === 1) this.selection.replace([matches[0].id]);
    });

    effect(() => {
      this.selection.challengeType.set(this.selectedType());
    });
    // The type is the author's: the store only reads it, and no pick writes it back to the form.

    // Prefill route context without submitting: authors confirm the complete multi-pick.
    effect(() => {
      this.challengeId();
      const courseId = this.courseId();
      if (!this.teaching.enabled() && courseId?.trim() && !untracked(this.courseChosen)) {
        this.courseForm.controls.course.setValue(courseId.trim());
      }
      const cohortId = this.cohortId();
      if (!this.teaching.enabled() && cohortId?.trim() && !untracked(this.cohortChosen)) {
        this.courseForm.controls.cohort.setValue(cohortId.trim());
      }
      const typeFromRoute = this.type();
      if (isChallengeType(typeFromRoute)) {
        this.typeChosen.set(typeFromRoute);
        this.courseForm.controls.type.setValue(typeFromRoute);
      }
    });

    // Prefill only after authoritative options arrive; preparation still needs confirmation.
    effect(() => {
      const options = this.teaching.options();
      if (!this.teaching.enabled() || this.teaching.loading() || this.destination()) return;
      if (validTeachingDestination(options, this.courseId(), this.cohortId())) {
        this.destination.set({ courseId: this.courseId()!, cohortId: this.cohortId() ?? '' });
      } else if (!this.courseId() && !this.cohortId() && options.cohorts.length === 1) {
        this.destination.set({
          courseId: options.cohorts[0].courseId,
          cohortId: options.cohorts[0].value,
        });
      }
    });

    // Seeds the statement draft once, per challenge, from the loaded detail, so
    // a background refresh never clobbers what the professor is typing. The
    // detail must belong to the selected challenge: a reused instance may still
    // hold the previous challenge's value while the new one loads.
    effect(() => {
      const id = this.challengeId();
      const detail = this.challengeDetail();
      if (
        !isWellFormedIdentifier(id) ||
        detail?.id !== id ||
        this.challenge.isLoading() ||
        this.seededStatementId === id
      ) {
        return;
      }
      this.seededStatementId = id;
      this.statement.set(detail.statement ?? '');
      this.savedStatement.set(detail.statement ?? '');
      // The first preview must not wait for the debounce.
      this.previewSource.set(detail.statement ?? '');
    });

    // Copies the statement draft into the preview after a short pause in typing.
    effect(onCleanup => {
      const draft = this.statement();
      if (draft === untracked(this.previewSource)) {
        return;
      }
      const timer = setTimeout(() => this.previewSource.set(draft), PREVIEW_DEBOUNCE_MS);
      onCleanup(() => clearTimeout(timer));
    });

    // Seeds the working copy once, per challenge, from the loaded template. A
    // local draft from a previous visit wins, so unsaved edits survive a reload.
    effect(() => {
      const id = this.challengeId();
      const detail = this.challengeDetail();
      if (
        !isWellFormedIdentifier(id) ||
        detail?.id !== id ||
        this.challenge.isLoading() ||
        this.filesResource.isLoading() ||
        !this.filesResource.hasValue() ||
        this.seededWorkingCopyId === id
      ) {
        return;
      }
      this.seededWorkingCopyId = id;
      const serverFiles = this.filesResource.value() ?? [];
      const local = readAuthoringDraft(this.storage, id);
      // A stored draft written against older server files is re-based onto what the server
      // serves now: the refs adopted below belong to `serverFiles`, so the editor baseline has
      // to be those files, never the older ones the draft started from.
      const files = local
        ? reconcileBaseline(local.originalFiles, serverFiles, local.files).files
        : [...serverFiles];
      this.draft.set(files);
      this.originalPaths.set(new Set(serverFiles.map(file => file.path)));
      this.originalFiles.set(serverFiles.map(file => ({ ...file })));
      this.service.adoptBaselineRefs(this.service.templateResourceRefs());
      const first = files.find(file => file.path === this.templatePaths().main) ?? files[0];
      if (first) {
        this.mainTab.set(isLanguageTestPath(first.path, this.language()) ? 'tests' : 'code');
        this.selectedFilePath.set(first.path);
      }
    });

    // Wires the resizable editor panes once they exist, restoring and
    // persisting their chosen height.
    effect(() => {
      const pane = this.filePane()?.nativeElement;
      if (pane) {
        this.initPane(pane, FILE_EDITOR_HEIGHT_KEY);
      }
    });
    effect(() => {
      const pane = this.addPane()?.nativeElement;
      if (pane) {
        this.initPane(pane, ADD_EDITOR_HEIGHT_KEY);
      }
    });
  }

  ngOnDestroy(): void {
    this.paneObservers.forEach(observer => observer.disconnect());
    this.paneObservers.length = 0;
    this.paneSaveTimers.forEach(timer => clearTimeout(timer));
    this.paneSaveTimers.clear();
  }

  /**
   * Restores the persisted height of an editor pane and starts persisting any
   * resize. Safe in environments without {@link ResizeObserver} (jsdom): the
   * stored height is still applied at least.
   * @param element the resizable pane
   * @param key storage key of the pane
   */
  private initPane(element: HTMLElement, key: string): void {
    if (this.observedPanes.has(element)) {
      return;
    }
    this.observedPanes.add(element);
    const stored = readEditorHeight(key);
    if (stored !== undefined) {
      element.style.height = `${stored}px`;
    }
    if (typeof ResizeObserver === 'undefined') {
      return;
    }
    const observer = new ResizeObserver(entries => {
      const entry = entries[0];
      if (!entry) {
        return;
      }
      const height = Math.round(entry.contentRect.height);
      const existing = this.paneSaveTimers.get(key);
      if (existing) {
        clearTimeout(existing);
      }
      this.paneSaveTimers.set(
        key,
        setTimeout(() => writeEditorHeight(key, height), 200),
      );
    });
    observer.observe(element);
    this.paneObservers.push(observer);
  }

  /**
   * Pre-fills the content with the template of the chosen kind when the kind changes.
   */
  onKindChange(): void {
    // Only a test file takes a name: README, the descriptor and Main have a fixed path.
    this.addForm.controls.name.updateValueAndValidity();
    this.addForm.controls.content.setValue(
      this.language().setupContent(this.addForm.controls.kind.value),
    );
  }

  /**
   * Fills the add form with a ready-to-use example for the selected kind. Only
   * fills the name when the professor hasn't typed one yet.
   */
  insertExample(): void {
    const kind = this.addForm.controls.kind.value;
    if (!this.addForm.controls.name.value) {
      this.addForm.controls.name.setValue(this.language().setupExamples[kind]);
    }
    this.addForm.controls.content.setValue(this.language().setupExampleContent(kind));
  }

  /**
   * Adds a file to the working copy, composing the path from its kind and name.
   */
  addFile(): void {
    if (this.addForm.invalid) {
      return;
    }
    const { kind, name, content } = this.addForm.getRawValue();
    const path = this.language().setupPath(kind, name);
    if (
      this.language().code !== 'JAVA' &&
      (!isValidAuthoringPath(path) || !validLanguageTestPath(path, this.language()))
    ) {
      this.addError.set(this.i18n.t('practicalAuthoringV2.invalidLanguageTestPath'));
      return;
    }
    if (this.draft().some(file => file.path === path)) {
      this.addError.set(this.i18n.t('contentPage.duplicatePath'));
      return;
    }
    this.addError.set(undefined);
    this.draft.update(files => [...files, { path, content }]);
    this.persistDraft();
    this.selectedFilePath.set(path);
    this.mainTab.set(isTestKind(kind) ? 'tests' : 'code');
    this.addForm.controls.name.reset('');
    this.addForm.controls.content.setValue(this.language().setupContent(kind));
  }

  /**
   * Writes or drops the local draft so it mirrors the current working copy:
   * stored while it differs from the loaded template, removed once it matches
   * again. It is called from every mutation, so persistence never depends on a
   * background effect.
   */
  private persistDraft(): void {
    const id = this.challengeId();
    if (!isWellFormedIdentifier(id) || this.seededWorkingCopyId !== id) {
      return;
    }
    if (!this.hasLocalChanges()) {
      clearAuthoringDraft(this.storage, id);
      return;
    }
    writeAuthoringDraft(this.storage, {
      version: AUTHORING_DRAFT_VERSION,
      challengeId: id,
      savedAt: new Date().toISOString(),
      files: this.draft(),
      originalPaths: [...this.originalPaths()],
      originalFiles: this.originalFiles().map(file => ({ ...file })),
    });
  }

  /**
   * Removes a file from the working copy. If it was already committed, the next
   * save retires it from the template (the branch history keeps it).
   * @param path repository relative path
   */
  removeFile(path: string): void {
    this.draft.update(files => files.filter(file => file.path !== path));
    this.persistDraft();
  }

  /**
   * Asks before removing a file: a file added in this draft loses what was written in it, and a
   * saved one is retired from the template on the next save.
   * @param path repository relative path
   */
  requestRemoval(path: string): void {
    if (this.draft().some(file => file.path === path)) this.pendingRemoval.set(path);
  }

  /** Removes the file the confirmation named. */
  confirmRemoval(): void {
    const path = this.pendingRemoval();
    this.pendingRemoval.set(null);
    if (path) this.removeFile(path);
  }

  /** Keeps the file; focus returns to its Quitar archivo button. */
  cancelRemoval(): void {
    this.pendingRemoval.set(null);
  }

  /**
   * Work that leaving the page would lose. The files survive in the local draft, but the
   * statement lives only in memory until Guardar contenido, and a save in flight may not finish.
   */
  private hasUnsavedWork(): boolean {
    // The review workbench owns its edits and its save of its own: the browser has to ask about
    // them too, or closing or reloading the tab loses what the local draft had not written yet.
    if (this.isReview()) {
      const workbench = this.reviewWorkbench();
      return workbench !== undefined && !workbench.canLeave();
    }
    const statementEdited = this.seededStatementId === this.challengeId() && this.statementDirty();
    return this.savingContent() || statementEdited || (this.isSql() && this.sqlTitleDirty());
  }

  /**
   * Asked by the route guard before any navigation leaves the page. An edited statement or a
   * save in flight holds it back and opens the confirmation. The page's own redirects pass.
   * @param targetUrl the URL the router was heading to
   */
  canLeave(targetUrl: string): boolean {
    if (this.isReview()) {
      // The review workbench keeps its own edits: they are lost with the page,
      // so the same confirmation holds the navigation back.
      const workbench = this.reviewWorkbench();
      if (!workbench || workbench.canLeave()) return true;
      if (this.leave.isBypassed()) return true;
      if (this.leave.hold(targetUrl)) {
        this.leaveScope.set('review');
      }
      return false;
    }
    if (this.leave.isBypassed() || !this.hasUnsavedWork()) return true;
    if (this.leave.hold(targetUrl)) {
      this.leaveScope.set(this.savingContent() ? 'saving' : 'statement');
    }
    return false;
  }

  /** Leaves through the held-back navigation, dropping the unsaved statement. */
  confirmLeave(): void {
    this.leave.confirm();
  }

  /** Stays on the page; nothing that was edited is touched. */
  cancelLeave(): void {
    this.leave.cancel();
  }

  /**
   * Replaces the content of a file in the working copy and persists the local
   * draft. This is the handler of the editor's Guardar cambios: it updates the
   * local copy only, never the repository.
   * @param path repository relative path
   * @param content new content emitted by the embedded editor
   */
  onFileContent(path: string, content: string): void {
    this.draft.update(files =>
      files.map(file => (file.path === path ? { ...file, content } : file)),
    );
    this.persistDraft();
  }

  /**
   * Replaces the content the add form is composing.
   * @param content new content emitted by the embedded editor
   */
  onAddContentChange(content: string): void {
    this.addForm.controls.content.setValue(content);
  }

  /**
   * Commits the template content of the working copy.
   */
  saveContent(): void {
    if (this.savingContent()) return;
    this.savingContent.set(true);
    this.commitContent();
  }

  /**
   * Commits the template content and, when the save succeeds, returns to the
   * course the flow came from, or to the challenge catalog when standalone.
   */
  saveAndReturnToCatalog(): void {
    if (this.savingContent()) return;
    this.savingContent.set(true);
    this.commitContent(() => {
      // The page is left at once, so the saved hint would never be seen: the toast says it.
      this.toast.success(this.i18n.t('contentPage.contentSaved'));
      this.returnToOrigin();
    });
  }

  /**
   * Saves the statement edited in the dialog of the inline workbench. The dialog closes once the
   * save ends without an error.
   * @param statement the statement typed
   */
  saveInlineStatement(statement: string): void {
    this.onStatementChange(statement);
    this.saveStatement();
  }

  /**
   * Goes back to the course the flow came from, or to the catalog when standalone. Everything was
   * just saved, but the statement only reads as clean once the detail reloads, so the return skips
   * the leave guard. The challenge travels back saved: the roadmap wizard waiting for it adds its
   * node and lands on the unit by itself, while the back link only reopens its «Contenido».
   */
  private returnToOrigin(): void {
    const returnUrl = this.authoringContext().returnUrl;
    const navigate = (): Promise<boolean> =>
      returnUrl
        ? this.router.navigateByUrl(returnUrl, {
            state: nodeHandBackState(this.authoringContext(), this.challengeId(), true),
          })
        : this.router.navigate(['/courses']);
    // The review workbench keeps unsaved edits that only it holds: it asks
    // before leaving, so the navigation runs guarded and the guard holds it.
    const workbench = this.reviewWorkbench();
    if (workbench && !workbench.canLeave()) {
      void navigate();
      return;
    }
    void this.leave.runUnguarded(navigate);
  }

  /**
   * Commits the statement, when it changed, and then the template content of
   * the working copy, as one save. The statement goes first: the backend
   * derives the statement file of the template from it and checks it when the
   * content is committed. An empty statement stops the save with an inline
   * error on its field. A file that was present when the template was loaded
   * and is gone now is retired from the template. The backend rejects a save
   * that would leave the content incomplete with a 400, which is surfaced as a
   * clear message. Anything else the caller needs once the content is saved is
   * run through {@code onSaved}.
   * @param onSaved callback run after a successful commit
   */
  /**
   * Reports why the content could not be saved, once: the SQL wizard shows it in its danger
   * callout, and the inline editor, which has no such place, in a toast. The requests of the save
   * do not toast it themselves.
   * @param message what stopped the save
   */
  private failContent(message: string): void {
    this.contentError.set(message);
    if (!this.sqlWizard()) {
      this.toast.error(this.i18n.t('contentPage.contentFailedTitle'), message);
    }
  }

  private commitContent(onSaved?: () => void): void {
    this.contentError.set(undefined);
    this.contentSaved.set(false);
    const statement = this.statement().trim();
    if (this.sqlWizard()) {
      this.sqlRemoteIssues.set([]);
      const problems = sqlSetupProblems(this.sqlKey(), statement, this.sqlTitle());
      if (problems.length > 0) {
        this.savingContent.set(false);
        this.failContent(problems.map(issue => this.i18n.t(issue.key)).join(' '));
        return;
      }
    }
    if (!statement) {
      // The field says it and takes the focus: no toast repeats it.
      this.savingContent.set(false);
      this.statementError.set(this.i18n.t('contentPage.statementRequired'));
      this.setStatementEditing(true);
      return;
    }
    this.statementError.set(undefined);
    if (
      this.isInline() &&
      this.inlineKeyEditable() &&
      answerKeyProblems(this.inlineKey(), this.inlineSource()).length > 0
    ) {
      // The workbench lists the problems and takes the professor to each one: no toast.
      this.savingContent.set(false);
      return;
    }
    this.ensureInlineReadme();
    // The statement is derived by the backend from the challenge row, so the
    // consigna.md of the working copy is neither sent nor treated as deleted.
    const submittedDraft = this.draft().map(file => ({ ...file }));
    const submittedStatement = this.statement();
    const submittedTitle = this.sqlTitle();
    const submittedId = this.challengeId();
    const files = submittedDraft.filter(file => !isStatementFile(file.path));
    const currentPaths = new Set(files.map(file => file.path));
    const deletedPaths = [...this.originalPaths()]
      .filter(path => !isStatementFile(path))
      .filter(path => !currentPaths.has(path));
    // Names the step that failed, so the message says what could not be saved.
    let step: 'saveTitle' | 'saveStatement' | 'saveContent' = 'saveTitle';
    // The name of an SQL challenge lives in the engine, so it goes first and on its own. The engine
    // rejects an empty name; the SQL validation above keeps an invalid title out of this write.
    const titleSaved: Observable<unknown> =
      this.isSql() && this.sqlTitleDirty() && !!this.sqlTitle().trim()
        ? this.titleEditor.rename(this.sqlTitle().trim())
        : of(undefined);
    const statementSaved: Observable<unknown> = this.statementDirty()
      ? this.service.updateStatement(statement).pipe(
          tap(() => {
            this.savedStatement.set(statement);
            this.challenge.reload();
          }),
        )
      : of(undefined);
    // An isolated statement/title edit stays a PATCH: it must not create an artificial file save.
    const original = this.originalFiles().filter(file => !isStatementFile(file.path));
    const contentChanged =
      files.length !== original.length ||
      files.some(
        file =>
          original.find(originalFile => originalFile.path === file.path)?.content !== file.content,
      );
    const saved = titleSaved.pipe(
      switchMap(() => {
        step = 'saveStatement';
        return statementSaved;
      }),
      switchMap(() => {
        if (!contentChanged && deletedPaths.length === 0) return of(undefined);
        step = 'saveContent';
        return this.service.syncTemplate(files, deletedPaths, SETUP_COMMIT_MESSAGE);
      }),
    );
    saved.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => {
        if (submittedId !== this.challengeId()) return;
        const changedDuringSave =
          this.isSql() &&
          (this.statement() !== submittedStatement ||
            this.sqlTitle() !== submittedTitle ||
            JSON.stringify(this.draft()) !== JSON.stringify(submittedDraft));
        this.savingContent.set(false);
        this.contentSaved.set(!changedDuringSave);
        // The saved name is the loaded one from now on: the next read may bring it in.
        if (this.sqlTitle() === submittedTitle) this.sqlTitleTyped.set(false);
        // The saved copy is now the baseline for future removals, and the local
        // draft is redundant.
        const baseline = this.isSql() ? submittedDraft : this.draft();
        this.originalPaths.set(new Set(baseline.map(file => file.path)));
        this.originalFiles.set(baseline.map(file => ({ ...file })));
        const id = this.challengeId();
        if (isWellFormedIdentifier(id)) {
          if (!changedDuringSave) clearAuthoringDraft(this.storage, id);
          this.refreshBaselineAfterSave(id);
        }
        this.filesResource.reload();
        this.contentStatus.reload();
        if (!changedDuringSave) onSaved?.();
      },
      error: (error: unknown) => {
        if (submittedId !== this.challengeId()) return;
        this.savingContent.set(false);
        if (isWellFormedIdentifier(submittedId) && this.isProvisioningRefusal(error)) {
          // The repository is being created: not a failure. The page stays, the editors wait for
          // it and the draft is kept in this browser until it can be saved.
          this.saveFoundProvisioning.set(true);
          // The first status read waits what the backend asked for, as in the template editor.
          this.provisioning.markProvisioning(submittedId, this.retryAfterSecondsOf(error));
          this.toast.info(this.i18n.t('challengeProvisioning.saveRefused'));
          return;
        }
        if (
          this.isSql() &&
          error instanceof ChallengeAuthoringWriteError &&
          (error.code === 'PRACTICAL_CHALLENGE_CONTENT_INCOMPLETE' ||
            error.type?.includes('incomplete-challenge-content'))
        ) {
          this.sqlRemoteIssues.set(sqlServerProblems(error.detail));
          this.failContent(this.i18n.t('sqlSetup.validation.rejected'));
          return;
        }
        this.failContent(
          step === 'saveTitle'
            ? this.describeTitleError(error)
            : this.describeWriteError(error, step),
        );
      },
    });
  }

  /**
   * Whether a write was refused because the challenge repository is being created
   * (`409 challenge-provisioning`).
   * @param error the caught error
   * @returns whether the refusal is the provisioning one
   */
  private isProvisioningRefusal(error: unknown): boolean {
    return (
      isChallengeProvisioningError(error) ||
      (error instanceof ChallengeAuthoringWriteError &&
        error.status === 409 &&
        !!error.type?.endsWith(CHALLENGE_PROVISIONING_PROBLEM))
    );
  }

  /**
   * Seconds the backend asked to wait before reading the repository state again, from the
   * `Retry-After` header of a refused write.
   * @param error the caught error
   * @returns the seconds to wait, or undefined when the header is missing or not a number
   */
  private retryAfterSecondsOf(error: unknown): number | undefined {
    const header =
      error instanceof ChallengeAuthoringWriteError
        ? error.retryAfter
        : error instanceof HttpErrorResponse
          ? (error.headers?.get('Retry-After') ?? undefined)
          : undefined;
    const seconds = Number(header);
    return header && Number.isFinite(seconds) ? seconds : undefined;
  }

  /**
   * Builds the message of a name the engine did not save.
   * @param error the caught error
   * @returns the message shown to the professor
   */
  private describeTitleError(error: unknown): string {
    if (error instanceof ChallengeDefinitionUnavailableError) {
      return this.i18n.t('sqlSetup.errors.titleUnavailable');
    }
    return this.i18n.t(challengeMutationErrorKey(error, 'challengeForm.errors.update'));
  }

  /**
   * Reads what the repository serves after a save and incorporates it into the working copy, so
   * the refs of the next save never get ahead of the files the editor holds. Changes another
   * writer committed in between are merged into the draft. When the read fails the previous
   * refs stay: the next save is rejected as stale instead of overwriting unseen content.
   */
  private refreshBaselineAfterSave(id: string): void {
    this.service
      .readTemplateBaseline(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: read => {
          if (id !== this.challengeId()) return;
          const merged = reconcileBaseline(this.originalFiles(), read.files, this.draft());
          this.draft.set(merged.files);
          this.originalPaths.set(new Set(read.files.map(file => file.path)));
          this.originalFiles.set(read.files.map(file => ({ ...file })));
          this.service.adoptBaselineRefs(read.refs);
        },
        error: () => undefined,
      });
  }

  /**
   * Materializes the challenge Motor hands over and selects it once the import
   * answers. A failure keeps the selection untouched, so the page never reads a
   * challenge that does not exist in this service yet.
   * @param id challenge identifier carried by the route
   * @param course course the professor is authoring the challenge for
   * @param type practical challenge type chosen by the professor
   * @param cohort optional course cohort (comisión) that resolves the Git
   *        configuration ahead of the course
   */
  private ensureFromMotor(id: string, course: string, type: ChallengeType, cohort?: string): void {
    const generation = ++this.ensureGeneration;
    this.ensuring.set(true);
    this.ensureError.set(undefined);
    this.ensureSubscription?.unsubscribe();
    this.ensureSubscription = this.service
      .ensureFromMotor(id, course, type, cohort, ...this.creationArguments())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: created => {
          if (generation !== this.ensureGeneration) {
            return;
          }
          this.ensuring.set(false);
          if (cohort && created.courseCohortId !== cohort) {
            this.ensureError.set(this.i18n.t('teachingDestination.conflict'));
            return;
          }
          this.service.select(id);
          // The challenge was read on entry, when practical did not have it yet: read it again.
          this.service.reload();
          // Inline and SQL challenges keep their answer key editor on this page, and a VPCR
          // authors its review content here too: the template editor has no repository to show.
          if (!isKeyAuthoredType(type) && type !== ChallengeType.VirtualPeerCodeReview) {
            const context = this.authoringContext();
            void this.leave.runUnguarded(() =>
              Object.keys(context).length
                ? this.router.navigate(['/challenges/practical/edit', id], {
                    replaceUrl: true,
                    queryParams: { ...context },
                  })
                : this.router.navigate(['/challenges/practical/edit', id], { replaceUrl: true }),
            );
          }
        },
        error: (error: unknown) => {
          if (generation !== this.ensureGeneration) {
            return;
          }
          this.ensuring.set(false);
          this.ensureError.set(this.describeEnsureError(error));
        },
      });
  }

  /** The resolver owns every creation field; an unresolved pick can never reach this request. */
  private creationArguments(): [string, string | undefined, ChallengeComposition] {
    const answer = this.selection.result();
    if (!this.compositionValid() || !answer?.language)
      throw new Error('Unresolved technology selection');
    return [
      answer.language,
      answer.frontendKind ?? undefined,
      toChallengeComposition(answer, this.selection.chosenStackId()),
    ];
  }

  /**
   * Takes the course, the optional course cohort and the challenge type chosen
   * by the professor and starts the Motor hand-off with them.
   */
  chooseCourse(): void {
    const id = this.challengeId();
    if (
      !isWellFormedIdentifier(id) ||
      !this.compositionValid() ||
      this.alreadyPrepared() ||
      this.challenge.isLoading() ||
      this.ensuring() ||
      (this.challenge.error() && httpStatus(this.challenge.error()) !== 404)
    )
      return;
    const choice = this.destination();
    if (
      this.teaching.enabled() &&
      (!choice ||
        this.teaching.loading() ||
        this.teaching.error() ||
        !validTeachingDestination(this.teaching.options(), choice.courseId, choice.cohortId))
    )
      return;
    const course = this.teaching.enabled()
      ? choice!.courseId
      : this.courseForm.controls.course.value.trim();
    if (!course) {
      return;
    }
    this.courseChosen.set(course);
    const cohort = this.teaching.enabled()
      ? choice!.cohortId
      : this.courseForm.controls.cohort.value.trim();
    this.cohortChosen.set(cohort || undefined);
    this.typeChosen.set(this.courseForm.controls.type.value);
    this.rememberCourseInUrl(course, this.cohortChosen());
    this.ensureFromMotor(id, course, this.typeChosen(), this.cohortChosen());
  }

  changeDestination(): void {
    this.ensureGeneration++;
    this.ensureSubscription?.unsubscribe();
    this.courseChosen.set(undefined);
    this.cohortChosen.set(undefined);
    this.ensureError.set(undefined);
    this.ensuring.set(false);
  }

  /**
   * Persists the chosen course (and the optional cohort) as query parameters of
   * the current URL, keeping the authoring context. A reload prefills the destination
   * but still requires confirmation of a newly resolved composition.
   * @param course the chosen course id
   * @param cohort the chosen cohort id, or undefined
   */
  private rememberCourseInUrl(course: string, cohort: string | undefined): void {
    const nextQueryParams = {
      ...this.authoringContext(),
      courseId: course,
      ...(cohort ? { cohortId: cohort } : {}),
    };
    void this.leave.runUnguarded(() =>
      this.router.navigate([], { queryParams: nextQueryParams, replaceUrl: true }),
    );
  }

  /**
   * Retries the Motor hand-off after a failure.
   */
  retryEnsure(): void {
    const id = this.challengeId();
    const course = this.courseChosen();
    if (
      isWellFormedIdentifier(id) &&
      course &&
      this.compositionValid() &&
      !this.alreadyPrepared() &&
      !this.ensuring() &&
      !this.challenge.isLoading()
    ) {
      this.ensureFromMotor(id, course, this.typeChosen(), this.cohortChosen());
    }
  }

  /**
   * Switches the main tab of the template browser (code or tests).
   * @param tab the tab to show
   */
  setMainTab(tab: 'code' | 'tests'): void {
    this.mainTab.set(tab);
    const first = this.filesOfMainTab()[0];
    if (first) {
      this.selectedFilePath.set(first.path);
    }
  }

  /**
   * Selects a template file to open in the editor.
   * @param path repository relative path of the file
   */
  selectFile(path: string): void {
    this.selectedFilePath.set(path);
  }

  setStatementEditing(editing: boolean): void {
    if (editing) {
      this.manualStatementHeight = 0;
      this.lastAutoStatementHeight = 0;
    }
    this.editingStatement.set(editing);
    afterNextRender(
      () => {
        if (editing) {
          this.statementField()?.nativeElement.querySelector('textarea')?.focus();
        } else {
          this.editStatementButton()?.focus();
        }
      },
      { injector: this.injector },
    );
  }

  saveStatement(): void {
    if (this.savingContent()) return;
    const statement = this.statement().trim();
    if (!statement) {
      this.statementError.set(this.i18n.t('contentPage.statementRequired'));
      this.setStatementEditing(true);
      return;
    }
    this.statementError.set(undefined);
    this.savingContent.set(true);
    const saved: Observable<unknown> = this.statementDirty()
      ? this.service.updateStatement(statement)
      : of(undefined);
    saved.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => {
        this.savingContent.set(false);
        this.savedStatement.set(statement);
        this.statementSaves.update(saves => saves + 1);
        this.setStatementEditing(false);
      },
      error: (error: unknown) => {
        this.savingContent.set(false);
        this.statementError.set(this.describeWriteError(error, 'saveStatement'));
      },
    });
  }

  /** Updates the draft; either statement save or content save persists it. */
  onStatementChange(statement: string): void {
    this.statement.set(statement);
    this.contentSaved.set(false);
    const textarea = this.statementField()?.nativeElement.querySelector('textarea');
    if (textarea) {
      const currentHeight = textarea.getBoundingClientRect().height;
      if (
        this.lastAutoStatementHeight > 0 &&
        Math.abs(currentHeight - this.lastAutoStatementHeight) > 2
      ) {
        this.manualStatementHeight = currentHeight;
      }
      textarea.style.height = 'auto';
      const styles = getComputedStyle(textarea);
      const borderHeight = parseFloat(styles.borderTopWidth) + parseFloat(styles.borderBottomWidth);
      this.lastAutoStatementHeight = Math.max(
        textarea.scrollHeight + borderHeight,
        parseFloat(styles.minHeight),
      );
      textarea.style.height = `${Math.max(
        this.lastAutoStatementHeight,
        this.manualStatementHeight,
      )}px`;
    }
    if (statement.trim()) {
      this.statementError.set(undefined);
    }
  }

  /**
   * Builds a user-facing message for a failed Motor hand-off.
   * @param error the caught error
   * @returns the message shown to the professor
   */
  private describeEnsureError(error: unknown): string {
    const action = this.i18n.t('contentPage.action.ensure');
    if (error instanceof ChallengeAuthoringWriteError) {
      const details = describeWriteHttpError(
        this.i18n,
        error,
        this.i18n.t('contentPage.error.cannot', { action }),
      );
      if (
        details &&
        (error.code || error.title || error.detail || error.type || error.retryAfter)
      ) {
        return details;
      }
      if (error.status === 403) {
        return this.i18n.t('contentPage.error.ensureForbidden');
      }
      if (error.status === 503) {
        return this.i18n.t('contentPage.error.ensureUnavailable');
      }
      return details ?? this.i18n.t('contentPage.error.http', { action });
    }
    return (
      describeWriteHttpResponseError(this.i18n, error, action) ??
      this.i18n.t('contentPage.error.connection', { action })
    );
  }

  /**
   * Builds a user-facing message for a failed authoring write.
   * @param error the caught error
   * @param actionKey the action that failed (`contentPage.action.<key>`)
   * @returns the message shown to the professor
   */
  private describeWriteError(error: unknown, actionKey: 'saveContent' | 'saveStatement'): string {
    const action = this.i18n.t(`contentPage.action.${actionKey}`);
    if (error instanceof ChallengeAuthoringWriteError) {
      if (error.type?.includes('incomplete-challenge-content')) {
        return this.describeIncompleteContent(error, action);
      }
      const details = describeWriteHttpError(
        this.i18n,
        error,
        this.i18n.t('contentPage.error.cannot', { action }),
      );
      if (
        details &&
        (error.code || error.title || error.detail || error.type || error.retryAfter)
      ) {
        return details;
      }
      if (error.status === 400) {
        return this.i18n.t('contentPage.error.wouldBeIncomplete', { action });
      }
      return details ?? this.i18n.t('contentPage.error.http', { action });
    }
    return (
      describeWriteHttpResponseError(this.i18n, error, action) ??
      this.i18n.t('contentPage.error.connection', { action })
    );
  }

  /**
   * Builds a friendly message for an incomplete-challenge-content rejection,
   * turning the missing technical pieces into a human sentence.
   * @param error the write error carrying the missing-pieces detail
   * @param action the translated action that failed
   * @returns the message shown to the professor
   */
  private describeIncompleteContent(error: ChallengeAuthoringWriteError, action: string): string {
    const detail = typeof error.detail === 'string' ? error.detail : '';
    const raw = detail.includes('it is missing:') ? (detail.split('it is missing:')[1] ?? '') : '';
    const pieces = raw
      .split(',')
      .map(piece => piece.trim())
      .filter(Boolean);
    const joined = friendlyMissing(this.i18n, pieces);
    return joined
      ? this.i18n.t('contentPage.error.incomplete', { action, missing: joined })
      : this.i18n.t('contentPage.error.incompleteGeneric', { action });
  }
}
