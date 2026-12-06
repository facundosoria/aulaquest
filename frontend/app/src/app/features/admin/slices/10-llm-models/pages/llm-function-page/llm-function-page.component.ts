import {
  ApplicationRef,
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  EnvironmentInjector,
  computed,
  effect,
  inject,
  linkedSignal,
  signal,
  viewChild,
} from '@angular/core';
import {
  ActivatedRoute,
  NavigationCancel,
  NavigationCancellationCode,
  NavigationEnd,
  NavigationError,
  Router,
} from '@angular/router';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { catchError, EMPTY, finalize, map, of, tap, type Observable } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericCheckbox,
  GenericConfirmModal,
  GenericDateTimeField,
  GenericDrawer,
  GenericModal,
  GenericNavTabs,
  GenericSkeleton,
  GenericSegmented,
  GenericSegmentedOption,
  GenericTextarea,
  type GenericNavTabItem,
  type GenericSelectOption,
} from '@2026-p4-fe/ui';

import { errorBody, errorStatus } from '../../../../../../core/http/user-error-message';
import { I18nPort, TPipe, type I18nParams } from '../../../../../../core/i18n';
import { OverlayFocusDirective } from '../../../../../../core/a11y/overlay-focus.directive';
import type { LeaveConfirmable } from '../../../../../../core/guards/unsaved-changes.guard';
import { BreadcrumbService } from '../../../../../../core/layout/breadcrumb/breadcrumb.service';
import { PageComponent } from '../../../../../../core/layout/page/page.component';
import { organizationPathPrefix } from '../../../../../../core/organization/organization-route.util';
import { lastPageIndex } from '../../../../../../core/pagination';
import {
  AdminCourseCatalogService,
  type CourseCatalogEntry,
} from '../../../../data-access/admin-course-catalog.service';
import { UserLookupService, type UserLookup } from '../../../../data-access/user-lookup.service';
import { reloadWhenDue } from '../../../../../../core/http/reload-when-due';
import { GLOBAL_SCOPE } from '../../../09-llm-providers/data-access/llm-provider.models';
import {
  functionHistoryRows,
  historyAuthorIds,
  type FunctionHistoryRow,
} from '../../data-access/function-history-rows';
import {
  COURSE_FUNCTIONS,
  FUNCTIONS,
  CHAIN_FUNCTIONS,
  SCHEDULED_MODES,
  isCourseWithoutException,
  type BulkCourseFunctionPolicyRemoval,
  type CourseFunctionPolicy,
  type FunctionMode,
  type FunctionPolicy,
  type FunctionPolicyHistoryEntry,
  type FunctionPolicyImpact,
  type LlmFunction,
} from '../../data-access/function-models.models';
import { FunctionModelsService } from '../../data-access/function-models.service';
import {
  cardBadge,
  shortDate,
  summarizePolicy,
} from '../../ui/llm-function-card/llm-function-policy-summary';
import { CoursePolicyTableComponent } from '../../ui/course-policy-table/course-policy-table.component';
import { FunctionHistoryTableComponent } from '../../ui/function-history-table/function-history-table.component';
import {
  COURSE_POLICY_FILTERS,
  type CoursePolicyBulkAction,
  type CoursePolicyFilter,
  type CoursePolicyRow,
} from '../../ui/course-policy-table/course-policy-table.models';
import { LlmFunctionPolicyComponent } from '../../ui/llm-function-card/llm-function-policy.component';
import type { PolicyChangeConfirmer } from '../../ui/llm-function-card/llm-function-policy.component';
import { GeneralPolicySummaryComponent } from '../../ui/general-policy-summary/general-policy-summary.component';
import { needsDependentsAcknowledge } from '../../ui/function-policy-impact/function-policy-impact.component';
import { openFunctionPolicyImpactDialog } from '../../ui/function-policy-impact-dialog/function-policy-impact-dialog.component';
import { LlmFunctionsPanelComponent } from '../llm-functions-panel/llm-functions-panel.component';
import { NotebookSettingsPanelComponent } from '../notebook-settings-panel/notebook-settings-panel.component';
import type { CoursePolicyRowAction } from '../../ui/course-policy-table/course-policy-table.models';
import { PracticalGraderModelsSectionComponent } from '../practical-grader-models-section/practical-grader-models-section.component';

/** What the policy drawer edits: the general credential, or the own rule of some courses. */
export type PolicyEditTarget =
  { readonly kind: 'general' } | { readonly kind: 'courses'; readonly ids: string[] };

const MAX_BULK_COURSES = 200;
const PAGE_SIZE = 10;
/** Anchor of the exceptions section: the old courses URLs scroll to it. */
export const COURSE_EXCEPTIONS_ID = 'course-exceptions';

/** Course names listed in the bulk drawer subtitle before "and N more". */
const MAX_SUBTITLE_NAMES = 3;

@Component({
  selector: 'app-llm-function-page',
  imports: [
    GenericBadge,
    PageComponent,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericCheckbox,
    GenericConfirmModal,
    GenericDateTimeField,
    GenericDrawer,
    GenericModal,
    GenericNavTabs,
    GenericSkeleton,
    GenericSegmented,
    GenericTextarea,
    OverlayFocusDirective,
    CoursePolicyTableComponent,
    FunctionHistoryTableComponent,
    GeneralPolicySummaryComponent,
    LlmFunctionPolicyComponent,
    LlmFunctionsPanelComponent,
    NotebookSettingsPanelComponent,
    PracticalGraderModelsSectionComponent,
    TPipe,
  ],
  providers: [UserLookupService],
  templateUrl: './llm-function-page.component.html',
  styleUrl: './llm-function-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LlmFunctionPageComponent implements LeaveConfirmable {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);
  protected readonly catalog = inject(AdminCourseCatalogService);
  private readonly models = inject(FunctionModelsService);
  private readonly userLookup = inject(UserLookupService);
  private readonly environment = inject(EnvironmentInjector);
  private readonly appRef = inject(ApplicationRef);
  private readonly destroyRef = inject(DestroyRef);
  private readonly breadcrumbs = inject(BreadcrumbService);
  readonly scope = GLOBAL_SCOPE;
  private readonly modelPanel = viewChild(LlmFunctionsPanelComponent);
  private readonly notebookPanel = viewChild(NotebookSettingsPanelComponent);
  /** Unsaved edits of the notebook tab of the course agent. */
  readonly notebookDirty = computed(() => this.notebookPanel()?.dirty() ?? false);
  private readonly exceptionsSection = viewChild('exceptionsSection', { read: ElementRef });
  private readonly pendingScroll = signal(false);
  protected readonly applyEditor = viewChild<LlmFunctionPolicyComponent>('applyEditor');
  readonly functionKey = signal<LlmFunction>('TUTOR');
  readonly activeTab = signal('settings');
  readonly query = signal('');
  /** Which courses the table shows: every one, those with their own rule, or the rest. */
  readonly courseFilter = signal<CoursePolicyFilter>('all');
  /** Courses ticked in the table: one form sets the same rule for all of them. */
  readonly selected = signal<string[]>([]);
  readonly page = signal(0);
  readonly pageSize = signal(PAGE_SIZE);
  /** What the open drawer edits; null when closed. The general and the course forms never overlap. */
  readonly editTarget = signal<PolicyEditTarget | null>(null);
  /** Courses whose own rule the open drawer edits (one) or sets (several); null otherwise. */
  readonly applyIds = computed<string[] | null>(() => {
    const target = this.editTarget();
    return target?.kind === 'courses' ? target.ids : null;
  });
  readonly applyCourseId = computed<string | null>(() => {
    const ids = this.applyIds();
    return ids?.length === 1 ? ids[0] : null;
  });
  readonly applyCourseIds = computed<string[] | null>(() => {
    const ids = this.applyIds();
    return ids && ids.length > 1 ? ids : null;
  });
  readonly generalEditOpen = computed(() => this.editTarget()?.kind === 'general');
  /** Courses the open dialog takes the own rule from; null when closed. */
  readonly removeIds = signal<string[] | null>(null);
  readonly reason = signal('');
  readonly removalEffectiveAt = signal('');
  readonly removalChoice = signal<'now' | 'default' | 'scheduled'>('default');
  readonly error = signal('');
  readonly notice = signal('');
  readonly saving = signal(false);
  readonly acknowledgeDependents = signal(false);
  readonly policy = this.models.policiesResource(() => true);
  /**
   * The policies for the model editor, which would otherwise read them a second time; null while
   * they cannot be read (`value()` throws in the error state).
   */
  readonly policyList = computed<readonly FunctionPolicy[] | null>(() =>
    this.policy.error() ? null : this.policy.value(),
  );
  /** The URL the router landed on: the tabs link to this same path, organization prefix included. */
  private readonly currentUrl = signal(this.router.url);
  /** Only functions with course overrides have the exceptions section. */
  readonly hasCourseSection = computed(() =>
    COURSE_FUNCTIONS.some(item => item.key === this.functionKey()),
  );
  readonly exceptions = this.models.coursePoliciesResource(
    () => this.functionKey(),
    () => this.hasCourseSection(),
  );
  /** The exceptions, or none while the list is unavailable: `value()` throws in the error state. */
  private readonly exceptionItems = computed<readonly CourseFunctionPolicy[]>(() =>
    this.exceptions.hasValue() ? this.exceptions.value() : [],
  );
  readonly history = this.models.policyHistoryResource(
    () => this.functionKey(),
    () => this.activeTab() === 'history',
  );
  readonly historyCourseId = signal('');
  readonly courseHistory = this.models.policyHistoryResource(
    () => this.functionKey(),
    () => this.activeTab() === 'history' && !!this.historyCourseId(),
    () => this.historyCourseId(),
  );
  /** A course that never had an exception answers 404: it is not a failure. */
  readonly courseHistoryMissing = computed(
    () => Boolean(this.historyCourseId()) && isCourseWithoutException(this.courseHistory.error()),
  );
  /** Organization history entries, empty while loading or in error (`value()` throws on error). */
  private readonly generalHistoryEntries = computed<readonly FunctionPolicyHistoryEntry[]>(() =>
    this.history.hasValue() && !this.history.error() ? (this.history.value() ?? []) : [],
  );
  /** Selected course history entries, empty when unselected, missing (404), loading, or failed. */
  private readonly courseHistoryEntries = computed<readonly FunctionPolicyHistoryEntry[]>(() =>
    this.historyCourseId() &&
    !this.courseHistoryMissing() &&
    !this.courseHistory.error() &&
    this.courseHistory.hasValue()
      ? (this.courseHistory.value() ?? [])
      : [],
  );
  /** Requests account names only for the non-system authors currently in the history entries. */
  private readonly lookUpHistoryAuthors = effect(() => {
    this.userLookup.request(
      historyAuthorIds([...this.generalHistoryEntries(), ...this.courseHistoryEntries()]),
    );
  });
  readonly historyLoading = computed<boolean>(
    () =>
      this.history.isLoading() ||
      (Boolean(this.historyCourseId()) && this.courseHistory.isLoading()),
  );
  readonly historyError = computed<boolean>(
    () =>
      Boolean(this.history.error()) ||
      (Boolean(this.historyCourseId()) &&
        Boolean(this.courseHistory.error()) &&
        !this.courseHistoryMissing()),
  );
  readonly historyRows = computed<FunctionHistoryRow[]>(() => {
    this.i18n.lang();
    const users = this.userLookup.users();
    const hasCourseHistory =
      Boolean(this.historyCourseId()) &&
      !this.courseHistoryMissing() &&
      !this.courseHistory.error() &&
      this.courseHistory.hasValue();
    return functionHistoryRows({
      general: this.generalHistoryEntries(),
      course: hasCourseHistory
        ? { name: this.historyCourseName(), entries: this.courseHistoryEntries() }
        : null,
      t: (key, params) => this.translateHistory(key, params),
      modeLabel: mode => this.historyModeLabel(mode),
      authorName: userId => this.resolvedAuthorName(users.get(userId)),
    });
  });
  /** Each cohort with its period: the same course name repeats from one cohort to the next. */
  readonly historyCourseOptions = computed<GenericSelectOption[]>(() =>
    this.catalog.entries().map(course => ({
      value: course.id,
      label: this.courseLabel(course),
    })),
  );
  readonly historyCourseName = computed(() => {
    const course = this.catalog.entries().find(item => item.id === this.historyCourseId());
    return course ? this.courseLabel(course) : this.i18n.t('admin.courseCatalog.unnamed');
  });
  /** The models page under the organization of the current URL (see `tabItems`). */
  readonly modelsPath = computed(
    () => `${organizationPathPrefix(this.currentUrl())}/admin/llm/models`,
  );
  readonly tabItems = computed<GenericNavTabItem[]>(() => {
    const key = this.functionKey();
    // The path the router is on, not the one without the organization: a link without `/o/<org>`
    // is redirected, and `?tab=` must change on the URL the person is looking at.
    const prefix = organizationPathPrefix(this.currentUrl());
    const base = `${prefix}/admin/llm/models/${key.toLowerCase()}`;
    const items: GenericNavTabItem[] = [
      {
        id: 'settings',
        label: this.i18n.t('admin.llm.functionPage.tabs.settings'),
        href: `${base}?tab=settings`,
        link: base,
        queryParams: { tab: 'settings' },
      },
    ];
    if (key === 'AGENT') {
      items.push({
        id: 'notebook',
        label: this.i18n.t('admin.llm.functionPage.tabs.notebook'),
        href: `${base}?tab=notebook`,
        link: base,
        queryParams: { tab: 'notebook' },
      });
    }
    if (key === 'PRACTICAL_GRADER') {
      items.push({
        id: 'grader-models',
        label: this.i18n.t('admin.llm.functionPage.tabs.graderModels'),
        href: `${base}?tab=grader-models`,
        link: base,
        queryParams: { tab: 'grader-models' },
      });
    }
    items.push({
      id: 'history',
      label: this.i18n.t('admin.llm.functionPage.tabs.history'),
      href: `${base}?tab=history`,
      link: base,
      queryParams: { tab: 'history' },
    });
    return items;
  });
  /** The course agent answers in the student notebook: only it has the notebook tab. */
  readonly hasNotebookTab = computed(() => this.functionKey() === 'AGENT');
  /** The models teachers may grade practicals with, using their own key: only the practical grader. */
  readonly hasPracticalGraderModels = computed(() => this.functionKey() === 'PRACTICAL_GRADER');
  /** Courses of the catalog, to name the ones with their own notebook values. */
  readonly notebookCourses = computed(() =>
    this.catalog.entries().map(course => ({ id: course.id, label: this.courseLabel(course) })),
  );
  readonly functionName = computed(() =>
    this.i18n.t(`admin.llm.functions.${this.functionKey()}.name`),
  );
  readonly usesModelSummary = computed(() => CHAIN_FUNCTIONS.includes(this.functionKey()));
  /** Header subtitle with the real general/customized course counts once loaded. */
  readonly headerSubtitle = computed(() => {
    this.i18n.lang();
    if (
      !this.hasCourseSection() ||
      this.catalog.state() !== 'ready' ||
      this.exceptions.isLoading() ||
      this.exceptions.error()
    ) {
      return '';
    }
    const general = this.otherCourses();
    const custom = this.exceptionCount();
    return this.i18n.t(
      custom === 1
        ? 'admin.llm.functionPage.subtitle.oneCustom'
        : 'admin.llm.functionPage.subtitle.many',
      { general, custom },
    );
  });
  /** The mode of the organization rule, as the card says it, for the badge next to the title. */
  readonly headerBadge = computed(() => this.modeBadgeOf(this.policyOfFunction()));
  /** The changes of the model editor: the only ones the bar and the review list. */
  readonly changes = computed(() => this.modelPanel()?.modelChanges() ?? []);
  readonly modelDirty = computed(() => this.modelPanel()?.modelDirty() ?? false);
  /** The mode of the stored general rule: the card names itself after it. */
  readonly policyMode = computed(() => summarizePolicy(this.policyOfFunction()).mode);
  readonly settingsDirty = computed(() => this.modelDirty());
  /** The policy could not be read: its editor would hold defaults, and saving them would overwrite it. */
  readonly policyUnreadable = computed(() => !!this.policy.error());
  readonly saveBlocked = computed(
    () => this.policyUnreadable() || (this.modelPanel()?.modelInvalid() ?? false),
  );
  /** The general credential is edited apart from the model: not while a save runs or the model is pending. */
  readonly generalEditDisabled = computed(
    () => this.policyUnreadable() || this.reviewSaving() || this.modelDirty(),
  );
  readonly barText = computed(() => {
    const changes = this.changes();
    const list = changes.map(change => change.label).join(', ');
    return this.i18n.t(
      changes.length === 1
        ? 'admin.llm.functionPage.saveBar.one'
        : 'admin.llm.functionPage.saveBar.many',
      { count: changes.length, list },
    );
  });
  readonly reviewOpen = signal(false);
  readonly reviewSaving = signal(false);
  readonly reviewError = signal('');
  readonly confirmingLeave = signal(false);
  private awaitingModelSave = false;
  private leaveDecision: ((leave: boolean) => void) | null = null;
  private lastRemovalSubmission: {
    readonly fingerprint: string;
    readonly key: string;
    readonly body: BulkCourseFunctionPolicyRemoval;
  } | null = null;
  /**
   * "Salir sin guardar" holds for the whole navigation: a link without the organization prefix is
   * redirected to `/o/<org>/…`, which is a second navigation, and asking again would trap the
   * user in the dialog. It ends with the navigation (landed, failed or cancelled, not redirected).
   */
  private leaveApproved = false;
  readonly policyOfFunction = computed<FunctionPolicy | null>(
    () => this.policyList()?.find(item => item.function === this.functionKey()) ?? null,
  );
  readonly organizationMode = computed(() => this.policyOfFunction()?.mode ?? 'ORGANIZATION');
  /** Every course that passes the filter and the search, the ones with their own rule first. */
  readonly tableRows = computed<CoursePolicyRow[]>(() => {
    const overrides = new Map(this.exceptionItems().map(item => [item.courseId, item]));
    const query = this.query().trim().toLocaleLowerCase();
    const filter = this.courseFilter();
    return this.catalog
      .entries()
      .filter(course => {
        const own = overrides.has(course.id);
        if ((filter === 'own' && !own) || (filter === 'general' && own)) return false;
        const text =
          `${course.name} ${course.subject ?? ''} ${this.periodOf(course)}`.toLocaleLowerCase();
        return !query || text.includes(query);
      })
      .map(course => this.courseRow(course, overrides.get(course.id)))
      .sort((a, b) => Number(b.customized) - Number(a.customized));
  });
  /** Current page clamped to the pages that exist for the filtered rows. */
  private readonly clampedPage = computed(() =>
    Math.min(Math.max(0, this.page()), lastPageIndex(this.tableRows().length, this.pageSize())),
  );
  /** The rows of the current page. */
  readonly courseRows = computed<CoursePolicyRow[]>(() => {
    const start = this.clampedPage() * this.pageSize();
    return this.tableRows().slice(start, start + this.pageSize());
  });
  /**
   * The courses of the catalog with their own rule. An exception of a course the catalog does not
   * list (closed, or of another scope) is not a row of the table, so it counts nowhere.
   */
  readonly exceptionCount = computed(() => {
    const listed = new Set(this.catalog.entries().map(course => course.id));
    return this.exceptionItems().filter(item => listed.has(item.courseId)).length;
  });
  /** The courses that follow the general configuration. */
  readonly otherCourses = computed(() =>
    Math.max(0, this.catalog.entries().length - this.exceptionCount()),
  );
  /** Selected course ids that currently have their own exception. */
  readonly selectedCustomizedIds = computed(() => {
    const own = new Set(this.exceptionItems().map(item => item.courseId));
    return this.selected().filter(id => own.has(id));
  });
  readonly customizedSelectedCount = computed(() => this.selectedCustomizedIds().length);
  /**
   * Why the table is empty. "Personalizados" with no course of its own rule is not a search that
   * found nothing: no course has a rule yet, and the way out is the list of every course.
   */
  readonly emptyCourses = computed(() => {
    const noneOwn =
      this.courseFilter() === 'own' && this.exceptionCount() === 0 && !this.query().trim();
    return noneOwn
      ? {
          title: this.i18n.t('admin.llm.functionPage.noOwnRulesTitle'),
          description: this.i18n.t('admin.llm.functionPage.noOwnRulesDescription'),
          action: this.i18n.t('admin.llm.functionPage.showAllCourses'),
        }
      : {
          title: this.i18n.t('admin.llm.functionPage.filteredEmptyTitle'),
          description: this.i18n.t('admin.llm.functionPage.filteredEmptyDescription'),
          action: this.i18n.t('common.actions.clearFilters'),
        };
  });
  /** Counts per course filter option, passed to `CoursePolicyTableComponent` as `[counts]`. */
  readonly filterOptions = computed<Record<CoursePolicyFilter, number>>(() => {
    const own = this.exceptionCount();
    const general = this.otherCourses();
    return {
      all: own + general,
      own,
      general,
    };
  });
  readonly removalTargets = computed(() =>
    (this.removeIds() ?? []).filter(id => this.exceptionItems().some(item => item.courseId === id)),
  );
  readonly removalNeedsDate = computed(
    () => this.removalTargets().length > 0 && SCHEDULED_MODES.includes(this.organizationMode()),
  );
  readonly removalEffectiveOptions = computed<GenericSegmentedOption[]>(() => [
    { value: 'now', label: this.i18n.t('admin.llm.policy.effectiveAt.now') },
    { value: 'default', label: this.i18n.t('admin.llm.policy.effectiveAt.default') },
    { value: 'scheduled', label: this.i18n.t('admin.llm.policy.effectiveAt.scheduled') },
  ]);
  readonly removalNeedsAcknowledge = computed(
    () => this.functionKey() === 'MODERATOR' && this.organizationMode() !== 'ORGANIZATION',
  );
  readonly removalSummary = computed(() => {
    const targets = this.removalTargets();
    const ids = targets.length ? targets : (this.removeIds() ?? []);
    const mode = this.i18n.t(`admin.llm.policy.mode.${this.organizationMode()}.name`);
    return ids.length === 1
      ? this.i18n.t('admin.llm.functionPage.removeDialog.one', {
          course: this.courseName(ids[0] ?? ''),
          mode,
        })
      : this.i18n.t('admin.llm.functionPage.removeDialog.many', {
          count: ids.length,
          mode,
        });
  });
  readonly applyTitle = computed(() => {
    if (this.generalEditOpen()) return this.i18n.t('admin.llm.functionPage.sections.general');
    const ids = this.applyIds() ?? [];
    return ids.length === 1
      ? this.i18n.t('admin.llm.functionPage.applyTitleOne', { course: this.courseName(ids[0]) })
      : this.i18n.t('admin.llm.functionPage.applyTitleMany', { count: ids.length });
  });
  /** Course detail (name · period) shown in the drawer header for a single course. */
  readonly applySubtitle = computed(() => {
    if (this.generalEditOpen()) return this.functionName();
    const ids = this.applyIds() ?? [];
    if (ids.length > 1) {
      const names = ids.slice(0, MAX_SUBTITLE_NAMES).map(id => this.courseName(id));
      if (ids.length > MAX_SUBTITLE_NAMES) {
        names.push(
          this.i18n.t('admin.llm.functionPage.applySubtitleMore', {
            count: ids.length - MAX_SUBTITLE_NAMES,
          }),
        );
      }
      return new Intl.ListFormat(this.i18n.lang(), { style: 'long', type: 'conjunction' }).format(
        names,
      );
    }
    if (ids.length !== 1) return '';
    const course = this.catalog.entries().find(item => item.id === ids[0]);
    if (!course) return '';
    return [course.name || this.i18n.t('admin.courseCatalog.unnamed'), this.periodOf(course)]
      .filter(Boolean)
      .join(' · ');
  });
  /**
   * The mode the drawer starts from: the general rule, the own rule of the single course edited, or
   * the general one for a course without exception and for a bulk selection.
   */
  private readonly impactBaseMode = computed<FunctionMode>(
    () => this.applyPolicy()?.mode ?? this.organizationMode(),
  );
  /**
   * Inline impact shown inside the drawer once the picked mode differs from the current one, for
   * every mode except Moderator dependents.
   */
  readonly showInlineImpact = computed(() => {
    const mode = this.applyEditor()?.mode();
    return (
      !!this.editTarget() &&
      !!mode &&
      mode !== this.impactBaseMode() &&
      !needsDependentsAcknowledge(this.functionKey(), mode)
    );
  });
  /**
   * Turning OFF more than one course — or the general policy when its impact could not be read —
   * asks for an acknowledgement.
   */
  readonly needsOffAcknowledge = computed(() => {
    if (!this.showInlineImpact() || this.applyEditor()?.mode() !== 'OFF') return false;
    return this.generalEditOpen()
      ? this.applyImpactError() || (this.applyImpact()?.coursesAffected ?? 0) > 1
      : (this.applyIds()?.length ?? 0) > 1;
  });
  readonly offAcknowledged = linkedSignal(() => {
    this.needsOffAcknowledge();
    this.editTarget();
    this.functionKey();
    return false;
  });
  readonly applyImpactResource = rxResource({
    params: () => {
      if (!this.showInlineImpact()) return undefined;
      const ids = this.applyIds();
      const mode = this.applyEditor()?.mode();
      if (!mode || (!ids?.length && !this.generalEditOpen())) return undefined;
      return { fn: this.functionKey(), ids, mode };
    },
    stream: ({ params: { fn, ids, mode } }) =>
      !ids?.length
        ? this.models.policyImpact(fn, mode)
        : ids.length === 1
          ? this.models.coursePolicyImpact(fn, ids[0], mode)
          : this.models.bulkCoursePolicyImpact(fn, ids, mode),
  });
  readonly applyImpact = computed<FunctionPolicyImpact | null>(() =>
    this.applyImpactResource.hasValue() ? (this.applyImpactResource.value() ?? null) : null,
  );
  readonly applyImpactLoading = computed(() => this.applyImpactResource.isLoading());
  readonly applyImpactError = computed(() => !!this.applyImpactResource.error());
  readonly applyImpactTone = computed<'warning' | 'info'>(() =>
    this.applyEditor()?.mode() === 'OFF' ? 'warning' : 'info',
  );
  // Fall back to the selected course count only when the impact failed to load.
  protected readonly applyImpactCount = computed(
    () => this.applyImpact()?.coursesAffected ?? this.applyIds()?.length ?? 0,
  );
  readonly applySaving = computed(() => this.applyEditor()?.saving() ?? false);
  readonly applyDirty = computed(() => this.applyEditor()?.dirty() ?? false);
  readonly applyNoChanges = computed(() => !this.applyDirty());
  readonly applyDisabled = computed(
    () =>
      this.applyNoChanges() ||
      this.applySaving() ||
      this.applyImpactLoading() ||
      (this.needsOffAcknowledge() && !this.offAcknowledged()),
  );
  /** The rule the drawer starts from: the general one, or the own rule of the course edited (null if none or several). */
  readonly applyPolicy = computed<FunctionPolicy | null>(() => {
    if (this.generalEditOpen()) return this.policyOfFunction();
    const ids = this.applyIds() ?? [];
    const exception =
      ids.length === 1 ? this.exceptionItems().find(item => item.courseId === ids[0]) : undefined;
    return exception ? this.asPolicy(exception) : null;
  });
  /** Baseline compared against when `applyPolicy` is null (courses without an exception or bulk). */
  readonly applyBaseline = computed<FunctionPolicy | null>(() =>
    this.editTarget()?.kind === 'courses' && !this.applyPolicy() ? this.policyOfFunction() : null,
  );
  readonly applyVersions = computed<Record<string, number>>(() =>
    Object.fromEntries(
      this.exceptionItems()
        .filter(item => (this.applyIds() ?? []).includes(item.courseId))
        .map(item => [item.courseId, item.version]),
    ),
  );
  /**
   * Inline impact skips the second modal for every mode except Moderator dependents, which still
   * opens the impact dialog before saving to collect dependent acknowledgement.
   */
  readonly confirmPolicyChange: PolicyChangeConfirmer = (fn, mode, courseId, courseIds) => {
    if (!needsDependentsAcknowledge(fn, mode)) {
      return of({ confirmed: true, acknowledgeDependents: false });
    }
    return openFunctionPolicyImpactDialog(
      { function: fn, mode, courseId, courseIds },
      this.environment,
      this.appRef,
    ).pipe(
      map(result => ({
        confirmed: result.confirmed,
        acknowledgeDependents: result.acknowledgeDependents,
      })),
    );
  };
  /** Words for a failed save of the dialog: names the courses involved and refreshes the list. */
  readonly applyErrorText = (error: unknown): string => this.requestErrorText(error);

  constructor() {
    // "Cambio programado" and the counters change by themselves once the date passes.
    reloadWhenDue(
      () => [
        this.policyOfFunction()?.pendingEffectiveAt,
        ...this.exceptionItems().map(item => item.pendingEffectiveAt),
      ],
      () => {
        this.policy.reload();
        if (this.hasCourseSection()) this.exceptions.reload();
      },
    );
    this.catalog.explainFailuresWhileOnDisplay(this.destroyRef);
    this.breadcrumbs.bindPageCrumbs(() => [{ label: this.functionName() }]);
    this.router.events.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(event => {
      const redirected =
        event instanceof NavigationCancel && event.code === NavigationCancellationCode.Redirect;
      if (
        !redirected &&
        (event instanceof NavigationEnd ||
          event instanceof NavigationCancel ||
          event instanceof NavigationError)
      ) {
        this.leaveApproved = false;
      }
      if (event instanceof NavigationEnd) {
        this.currentUrl.set(event.urlAfterRedirects);
      }
    });
    this.route.paramMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(params => {
      const raw = params.get('function')?.toUpperCase().replaceAll('-', '_');
      const match = FUNCTIONS.find(item => item.key === raw);
      if (!match) {
        void this.router.navigateByUrl(this.modelsPath(), { replaceUrl: true });
        return;
      }
      if (match.key !== this.functionKey()) {
        this.selected.set([]);
        this.courseFilter.set('all');
        this.query.set('');
        this.page.set(0);
        this.editTarget.set(null);
        this.removeIds.set(null);
        this.error.set('');
        this.notice.set('');
      }
      this.functionKey.set(match.key);
      this.historyCourseId.set('');
      // Switching function changes only the params: the catalog is asked for here too.
      if (this.hasCourseSection()) this.catalog.ensureLoaded();
    });
    // The catalog is read once per session: courses created or closed since then count too.
    if (this.hasCourseSection()) this.catalog.reload();
    this.route.queryParamMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(params => {
      // `models` and `policy` were two tabs before, and `courses` is now a section of the first
      // one: their old links land on Configuración (the courses one scrolls to its section).
      const tab = params.get('tab') ?? 'settings';
      // `notebook` exists only on the course agent; a link to it on another function would
      // leave the page blank, so it lands on Configuración like the other unknown tabs.
      const notebook = tab === 'notebook' && this.hasNotebookTab();
      // `grader-models` exists only on the practical grader, for the same reason.
      const graderModels = tab === 'grader-models' && this.hasPracticalGraderModels();
      this.activeTab.set(tab === 'history' || notebook || graderModels ? tab : 'settings');
      if (tab === 'courses') this.pendingScroll.set(true);
      if (this.hasCourseSection()) this.catalog.ensureLoaded();
    });
    this.route.fragment.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(fragment => {
      if (fragment === COURSE_EXCEPTIONS_ID) this.pendingScroll.set(true);
    });
    effect(() => {
      const section = this.exceptionsSection();
      if (!this.pendingScroll() || !section || this.activeTab() !== 'settings') return;
      this.pendingScroll.set(false);
      this.scrollTo(section);
    });
    effect(() => {
      this.clampPage();
    });
  }

  private clampPage(): void {
    if (
      this.catalog.state() !== 'ready' ||
      this.exceptions.isLoading() ||
      this.exceptions.error()
    ) {
      return;
    }
    const clamped = this.clampedPage();
    if (this.page() !== clamped) {
      this.page.set(clamped);
    }
  }

  /** The summary link: goes to the exceptions section without leaving the tab. */
  private scrollTo(section: ElementRef): void {
    const element = section.nativeElement as HTMLElement;
    element.scrollIntoView?.({ behavior: 'smooth', block: 'start' });
    element.querySelector<HTMLElement>('h2')?.focus({ preventScroll: true });
  }

  setSelected(ids: string[]): void {
    this.selected.set(ids);
  }
  setCourseFilter(value: string | number | boolean): void {
    const filter = COURSE_POLICY_FILTERS.find(item => item === value);
    if (!filter) return;
    this.courseFilter.set(filter);
    this.page.set(0);
  }
  setPage(value: number): void {
    this.page.set(value);
  }
  setPageSize(value: number): void {
    if (!Number.isFinite(value) || value <= 0) return;
    this.pageSize.set(value);
    this.page.set(0);
  }
  clearCourseFilters(): void {
    this.courseFilter.set('all');
    this.query.set('');
    this.page.set(0);
  }
  setRemovalChoice(value: string | number | boolean): void {
    if (value === 'now' || value === 'default' || value === 'scheduled')
      this.removalChoice.set(value);
  }
  setQuery(value: string): void {
    this.query.set(value);
    this.page.set(0);
  }
  /** "Personalizar" of the selection bar: one form for every ticked course. */
  customizeSelected(): void {
    this.openApply(this.selected());
  }
  onBulkAction(action: CoursePolicyBulkAction): void {
    if (action === 'clear') {
      this.setSelected([]);
      return;
    }
    if (action === 'customize') {
      this.customizeSelected();
      return;
    }
    const targets = this.selectedCustomizedIds();
    if (!targets.length) return;
    this.openRemoval(targets);
  }
  onRowAction(id: string, action: CoursePolicyRowAction): void {
    switch (action) {
      case 'remove':
        this.openRemoval([id]);
        return;
      case 'edit':
      case 'customize':
        this.openApply([id]);
        return;
    }
  }
  /** "Descartar": the model editor goes back to what is stored. */
  discardSettings(): void {
    this.modelPanel()?.discardModel();
    this.reviewError.set('');
  }
  openReview(): void {
    if (!this.settingsDirty() || this.saveBlocked()) return;
    this.reviewError.set('');
    this.reviewOpen.set(true);
  }
  closeReview(): void {
    if (this.reviewSaving()) return;
    this.reviewOpen.set(false);
    this.reviewError.set('');
  }
  /** Saves the model; the general credential is saved on its own, from its drawer. */
  confirmReview(): void {
    if (this.reviewSaving()) return;
    this.reviewError.set('');
    this.reviewSaving.set(true);
    this.awaitingModelSave = true;
    if (this.modelPanel()?.saveModel()) return;
    // The save did not start, so no `modelSaved` will come: the dialog must not stay saving.
    this.awaitingModelSave = false;
    this.reviewSaving.set(false);
    if (this.modelPanel() && !this.modelDirty()) {
      this.reviewOpen.set(false);
      return;
    }
    this.reviewError.set(this.i18n.t('admin.llm.functionPage.errors.modelCannotSave'));
  }
  onModelSaved(saved: boolean): void {
    if (!this.awaitingModelSave) {
      // Saved from the models drawer itself; a failure is already told by the card and the panel.
      if (saved) this.notice.set(this.i18n.t('admin.llm.functionPage.savedSettings'));
      return;
    }
    this.awaitingModelSave = false;
    this.reviewSaving.set(false);
    if (!saved) {
      this.reviewError.set(this.i18n.t('admin.llm.functionPage.errors.modelFailed'));
      return;
    }
    this.reviewOpen.set(false);
    this.notice.set(this.i18n.t('admin.llm.functionPage.savedSettings'));
  }
  /**
   * The leave guard: with unsaved edits, going to another page or another function asks first.
   * The tabs of this function share the edits, so another `?tab=` of the same path does not ask.
   */
  canLeave(targetUrl?: string): boolean | Promise<boolean> {
    if (!(this.settingsDirty() || this.notebookDirty()) || this.leaveApproved) return true;
    if (targetUrl && this.pathOf(targetUrl) === this.pathOf(this.router.url)) return true;
    // A second attempt while the dialog is open answers the first one as "stay".
    this.leaveDecision?.(false);
    return new Promise<boolean>(resolve => {
      this.leaveDecision = resolve;
      this.confirmingLeave.set(true);
    });
  }
  private pathOf(url: string): string {
    return url.split(/[?#]/)[0];
  }
  answerLeave(leave: boolean): void {
    if (leave && this.leaveDecision) this.leaveApproved = true;
    this.leaveDecision?.(leave);
    this.leaveDecision = null;
    this.confirmingLeave.set(false);
  }
  onLeaveOpenChange(open: boolean): void {
    // Esc or the backdrop: the same as staying.
    if (!open) queueMicrotask(() => this.answerLeave(false));
  }
  minEffectiveAt(): string {
    const now = new Date();
    const pad = (value: number): string => String(value).padStart(2, '0');
    return `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}T${pad(now.getHours())}:${pad(now.getMinutes())}`;
  }
  /** Opens the policy form, once, for these courses: one reason, one date, one confirmation. */
  openApply(ids: string[]): void {
    if (!this.withinLimit(ids)) return;
    this.notice.set('');
    this.error.set('');
    this.editTarget.set({ kind: 'courses', ids });
  }
  /** "Editar" of the general credential: the same drawer, on the organization rule. */
  openGeneralEdit(): void {
    if (this.generalEditDisabled()) return;
    this.notice.set('');
    this.error.set('');
    this.editTarget.set({ kind: 'general' });
  }
  closeApply(): void {
    this.editTarget.set(null);
    this.offAcknowledged.set(false);
    this.error.set('');
  }
  /** Callout title for the inline impact preview inside the customize drawer. */
  protected applyImpactTitle(impact: FunctionPolicyImpact, mode: FunctionMode): string {
    if (mode !== 'OFF') {
      return this.i18n.t('admin.llm.policy.impact.title');
    }
    const ids = this.applyIds() ?? [];
    const fn = this.functionName();
    if (impact.coursesAffected === 0) {
      return this.i18n.t('admin.llm.functionPage.impact.noCoursesOff', { function: fn });
    }
    if (ids.length === 1) {
      return this.i18n.t('admin.llm.functionPage.impact.oneCourseOff', {
        course: this.courseName(ids[0]),
        function: fn,
      });
    }
    return impact.coursesAffected === 1
      ? this.i18n.t('admin.llm.functionPage.impact.singleCourseOff', { function: fn })
      : this.i18n.t('admin.llm.functionPage.impact.manyCoursesOff', {
          count: impact.coursesAffected,
          function: fn,
        });
  }
  /** Impact summary headline for non-OFF modes inside the customize drawer callout. */
  protected applyImpactHeadline(mode: FunctionMode): string {
    return this.i18n.t('admin.llm.policy.impact.body', {
      function: this.functionName(),
      mode: this.i18n.t(`admin.llm.policy.mode.${mode}.name`),
    });
  }
  protected impactSummaryText(impact: FunctionPolicyImpact): string {
    const courses =
      impact.coursesAffected === 1
        ? this.i18n.t('admin.llm.functionPage.impact.summary.coursesOne')
        : this.i18n.t('admin.llm.functionPage.impact.summary.coursesMany', {
            count: impact.coursesAffected,
          });
    const keys = impact.teacherKeysAffected;
    if (keys === null || keys === undefined) return courses;
    const keysText =
      keys === 1
        ? this.i18n.t('admin.llm.functionPage.impact.summary.keysOne')
        : this.i18n.t('admin.llm.functionPage.impact.summary.keysMany', { count: keys });
    const noticesText =
      keys === 0
        ? this.i18n.t('admin.llm.functionPage.impact.summary.noticesNone')
        : keys === 1
          ? this.i18n.t('admin.llm.functionPage.impact.summary.noticesOne')
          : this.i18n.t('admin.llm.functionPage.impact.summary.noticesMany', { count: keys });
    return `${courses} · ${keysText} · ${noticesText}`;
  }
  /** The server rejected a stale version (409): read the general rule and the exceptions again. */
  onPolicyStale(): void {
    this.policy.reload();
    if (this.hasCourseSection()) this.exceptions.reload();
  }

  onApplySaved(saved: boolean): void {
    if (!saved) return;
    if (this.generalEditOpen()) {
      this.closeApply();
      this.policy.reload();
      this.notice.set(this.i18n.t('admin.llm.functionPage.savedSettings'));
      return;
    }
    this.closeApply();
    this.selected.set([]);
    this.notice.set(this.i18n.t('admin.llm.functionPage.saved'));
    this.exceptions.reload();
  }
  /** Opens the removal dialog: the selected courses go back to the general configuration. */
  openRemoval(ids: string[]): void {
    if (!ids.length || !this.withinLimit(ids)) return;
    this.notice.set('');
    this.error.set('');
    this.reason.set('');
    this.removalChoice.set('default');
    this.removalEffectiveAt.set('');
    this.acknowledgeDependents.set(false);
    this.lastRemovalSubmission = null;
    this.removeIds.set(ids);
  }
  closeRemoval(): void {
    this.removeIds.set(null);
    this.lastRemovalSubmission = null;
    this.error.set('');
  }
  confirmRemoval(): void {
    const selected = this.removalTargets();
    if (!selected.length) {
      this.removeIds.set(null);
      this.error.set(this.i18n.t('admin.llm.functionPage.errors.noTargets'));
      this.exceptions.reload();
      return;
    }
    if (!this.withinLimit(selected)) {
      return;
    }
    const reason = this.reason().trim();
    if (!reason) {
      this.error.set(this.i18n.t('admin.llm.functionPage.reasonRequired'));
      return;
    }
    if (
      this.removalNeedsDate() &&
      this.removalChoice() === 'scheduled' &&
      !this.removalEffectiveAt()
    ) {
      this.error.set(this.i18n.t('admin.llm.functionPage.dateRequired'));
      return;
    }
    let effectiveAt: string | undefined;
    if (this.removalNeedsDate()) {
      if (this.removalChoice() === 'now') {
        effectiveAt = new Date().toISOString();
      } else if (this.removalChoice() === 'scheduled') {
        const scheduledAt = new Date(this.removalEffectiveAt());
        if (Number.isNaN(scheduledAt.getTime())) {
          this.error.set(this.i18n.t('admin.llm.functionPage.dateRequired'));
          return;
        }
        effectiveAt = scheduledAt.toISOString();
      }
    }
    this.error.set('');
    const versions = Object.fromEntries(
      this.exceptionItems()
        .filter(item => selected.includes(item.courseId))
        .map(item => [item.courseId, item.version]),
    );
    const acknowledge = this.acknowledgeDependents() ? { acknowledgeDependents: true } : {};
    let operation: Observable<unknown>;
    if (selected.length === 1) {
      operation = this.models.removeCoursePolicy(this.functionKey(), selected[0], {
        reason,
        effectiveAt,
        ...acknowledge,
        version: versions[selected[0]] ?? 0,
      });
    } else {
      const submission = this.removalSubmission({
        courseIds: selected,
        reason,
        effectiveAt,
        versions,
        ...acknowledge,
      });
      operation = this.models.removeCoursePolicies(
        this.functionKey(),
        submission.body,
        submission.key,
      );
    }
    this.saving.set(true);
    operation
      .pipe(
        tap(() => {
          const removed = new Set(selected);
          this.lastRemovalSubmission = null;
          this.removeIds.set(null);
          this.selected.update(ids => ids.filter(id => !removed.has(id)));
          this.notice.set(this.i18n.t('admin.llm.functionPage.removed'));
          this.exceptions.reload();
        }),
        catchError(error => {
          this.error.set(this.requestErrorText(error));
          return EMPTY;
        }),
        finalize(() => this.saving.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe();
  }
  private removalSubmission(next: BulkCourseFunctionPolicyRemoval): {
    readonly key: string;
    readonly body: BulkCourseFunctionPolicyRemoval;
  } {
    // "Now" stamps the instant of each attempt: it is not part of what the admin decided, so a
    // retry keeps the first body and its key and the server replays the first answer.
    const fingerprint = JSON.stringify({
      fn: this.functionKey(),
      courseIds: next.courseIds,
      reason: next.reason,
      effectiveAt:
        this.removalNeedsDate() && this.removalChoice() === 'now' ? 'now' : next.effectiveAt,
      versions: next.versions,
      ...(next.acknowledgeDependents ? { acknowledgeDependents: true } : {}),
    });
    if (this.lastRemovalSubmission?.fingerprint === fingerprint) {
      return this.lastRemovalSubmission;
    }
    const submission = { fingerprint, key: crypto.randomUUID(), body: next };
    this.lastRemovalSubmission = submission;
    return submission;
  }
  private withinLimit(ids: string[]): boolean {
    if (ids.length <= MAX_BULK_COURSES) return true;
    this.error.set(
      this.i18n.t('admin.llm.functionPage.errors.selectionLimit', { count: MAX_BULK_COURSES }),
    );
    return false;
  }
  /**
   * The words for a failed request; a stale list is reloaded so the next try starts from the truth.
   * A `problem+json` answer arrives as an `ApiError` (auth interceptor), not as the raw
   * `HttpErrorResponse`: the status and body are read through the shared helpers, or a 409 of a
   * stale version read as "check your connection".
   */
  requestErrorText(error: unknown): string {
    const status = errorStatus(error);
    if (status === 422) {
      // Only `detail`: the body's `message` can be generic or technical text.
      const detail = errorBody(error)?.['detail'];
      return typeof detail === 'string' && detail.trim()
        ? detail
        : this.i18n.t('admin.llm.functionPage.errors.generic');
    }
    if (status === 409) {
      this.exceptions.reload();
      return this.i18n.t('admin.llm.functionPage.errors.conflict', {
        courses: this.courseNames(error),
      });
    }
    if (status === 404) {
      this.exceptions.reload();
      return this.i18n.t('admin.llm.functionPage.errors.coursesMissing', {
        courses: this.courseNames(error),
      });
    }
    return this.i18n.t('admin.llm.functionPage.errors.generic');
  }
  private courseName(id: string): string {
    const name = this.catalog.entries().find(course => course.id === id)?.name;
    if (name) return name;
    return this.i18n.t('admin.courseCatalog.unnamed');
  }
  private courseNames(error: unknown): string {
    const details = errorBody(error) as {
      course_ids?: unknown;
      courseIds?: unknown;
      extensions?: { course_ids?: unknown; courseIds?: unknown };
    } | null;
    const raw =
      details?.courseIds ??
      details?.course_ids ??
      details?.extensions?.courseIds ??
      details?.extensions?.course_ids;
    const ids = Array.isArray(raw)
      ? raw.map(String)
      : (this.removeIds() ?? this.applyIds() ?? this.selected());
    return ids
      .map(
        id =>
          this.catalog.entries().find(course => course.id === id)?.name ??
          this.i18n.t('admin.llm.functionPage.unnamedCourse'),
      )
      .join(', ');
  }
  /** A cohort as a single line: its name and, when the catalog knows it, when it runs. */
  private courseLabel(course: CourseCatalogEntry): string {
    const name = course.name || this.i18n.t('admin.courseCatalog.unnamed');
    const period = this.periodOf(course);
    return period ? `${name} · ${period}` : name;
  }

  retryHistory(): void {
    if (this.history.error()) {
      this.history.reload();
    }
    if (this.historyCourseId() && this.courseHistory.error() && !this.courseHistoryMissing()) {
      this.courseHistory.reload();
    }
    this.userLookup.retryFailed();
  }

  private translateHistory(key: string, params?: Record<string, unknown>): string {
    if (!params) {
      return this.i18n.t(key);
    }
    const i18nParams: I18nParams = {};
    for (const [name, value] of Object.entries(params)) {
      if (typeof value === 'string' || typeof value === 'number') {
        i18nParams[name] = value;
      }
    }
    return this.i18n.t(key, i18nParams);
  }

  private historyModeLabel(mode: FunctionMode): string {
    return this.i18n.t(`admin.llm.policy.mode.${mode}.name`);
  }

  private resolvedAuthorName(user: UserLookup | undefined): string | null {
    if (!user) {
      return null;
    }
    const fullName = [user.firstNames, user.lastNames]
      .map(part => part.trim())
      .filter(Boolean)
      .join(' ');
    return fullName || null;
  }

  /** The distinguishing line of a cohort: when it runs, as the catalog knows it. */
  private periodOf(course: CourseCatalogEntry): string {
    const format = (value: string): string => {
      const date = new Date(value);
      return Number.isNaN(date.getTime())
        ? ''
        : date.toLocaleDateString(this.i18n.lang(), { month: 'short', year: 'numeric' });
    };
    const from = format(course.startDate);
    const to = format(course.endDate);
    if (from && to) return `${from} – ${to}`;
    return from || to;
  }
  private asPolicy(exception: CourseFunctionPolicy): FunctionPolicy {
    return { ...exception, function: this.functionKey(), isDefault: false };
  }
  /** Mode text and tone of a policy: "Key de la organización", "Key del docente · …", "Apagada". */
  private modeBadgeOf(policy: FunctionPolicy | null): {
    tone: 'primary' | 'secondary' | 'neutral';
    text: string;
    pendingChip: string | null;
  } {
    const summary = summarizePolicy(policy);
    const badge = cardBadge(summary, (key, params) => this.i18n.t(key, params));
    return {
      tone: badge.tone,
      text:
        summary.mode === 'ORGANIZATION'
          ? this.i18n.t('admin.llm.functionPage.modes.ORGANIZATION')
          : badge.text,
      pendingChip: badge.pendingChip,
    };
  }
  private courseRow(
    course: CourseCatalogEntry,
    exception: CourseFunctionPolicy | undefined,
  ): CoursePolicyRow {
    const rowPolicy = exception ? this.asPolicy(exception) : this.policyOfFunction();
    const badge = this.modeBadgeOf(rowPolicy);
    const shortMode = this.i18n.t(`admin.llm.policy.segment.${summarizePolicy(rowPolicy).mode}`);
    const pending = exception?.pendingRemoval
      ? this.i18n.t('admin.llm.functionPage.scheduledRemoval', {
          date: exception.pendingEffectiveAt ? shortDate(exception.pendingEffectiveAt) : '',
        })
      : (badge.pendingChip ?? '');
    return {
      id: course.id,
      course: course.name || this.i18n.t('admin.courseCatalog.unnamed'),
      subject: course.subject ?? '',
      period: this.periodOf(course),
      modeLabel: pending ? `${shortMode} · ${pending}` : shortMode,
      customized: !!exception,
    };
  }
}
