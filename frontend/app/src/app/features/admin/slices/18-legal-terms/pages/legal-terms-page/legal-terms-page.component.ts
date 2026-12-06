import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  ElementRef,
  inject,
  linkedSignal,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { Observable } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericConfirmModal,
  GenericDisclosure,
  GenericDrawer,
  GenericDropdown,
  GenericEmptyState,
  GenericIcon,
  GenericInput,
  GenericListItem,
  GenericMenuItem,
  GenericModal,
  GenericPagination,
  GenericSegmented,
  GenericSegmentedOption,
  GenericSelect,
  GenericSelectOption,
  GenericSkeleton,
  GenericSubtitle,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { AnnouncePaginationDirective } from '../../../../../../core/a11y/pagination-announcer.directive';
import { RegionalFormatService } from '../../../../../../core/format';
import { OverlayFocusDirective } from '../../../../../../core/a11y/overlay-focus.directive';
import { FillDrawerHeightDirective } from '../../../../../../core/ui/fill-drawer-height/fill-drawer-height.directive';
import { HelpHintBesideTitleDirective } from '../../../../../../core/ui/help-hint/help-hint-beside-title.directive';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import { LegalTextComponent } from '../../../../../../core/ui/legal-text/legal-text.component';
import { valueOr } from '../../../../../../core/http';
import {
  I18nParams,
  I18nPort,
  LangCode,
  SUPPORTED_LANGS,
  TPipe,
} from '../../../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../../../core/pagination';
import { Role } from '../../../../../../core/models/auth.model';
import { ApiError } from '../../../../../../core/models/problem-details.model';
import { ToastService } from '../../../../../../core/services/toast.service';
import { AdminTermsService } from '../../data-access/admin-terms.service';
import { LocalePickerComponent } from '../../ui/locale-picker/locale-picker.component';
import { TermsAuditComponent } from '../../ui/terms-audit/terms-audit.component';
import {
  AdminTermsSections,
  AdminTermsVersion,
  emptySections,
  LocalizedText,
} from '../../data-access/admin-terms.model';

const ROLES: Role[] = ['STUDENT', 'PROFESSOR', 'GESTOR', 'ADMIN'];

/** What the reading drawer shows: one role's text, or all of them together. */
type ReadingRole = Role | 'ALL';

/** Longest a draft's name gets in a picker, so a long summary never pushes the list off screen. */
const DRAFT_LABEL_MAX = 40;

/**
 * What a version code may look like: X and Y one digit, Z up to two. Nothing here ever needs more,
 * and a code like 1.0.5555555 can only be a typo. The backend enforces the same shape.
 */
const VERSION_CODE_FORMAT = /^v?\d\.\d\.\d{1,2}$/;

/** A draft counts as edited once its last change is this much later than its creation. */
const EDITED_AFTER_MS = 1000;

/** When a draft was last touched, as a sortable number (0 when the backend did not say). */
function touchedAt(version: AdminTermsVersion): number {
  const at = Date.parse(version.updatedAt ?? version.createdAt ?? '');
  return Number.isNaN(at) ? 0 : at;
}

/** What a section drawer edits: the change summary, or the text of one role. */
type EditingSection = 'summary' | Role;

interface Draft {
  id: string | null;
  /** Admin-chosen public identifier - required by the backend on create, empty until typed. */
  versionCode: string;
  changeSummary: LocalizedText;
  sections: AdminTermsSections;
}

/**
 * The text of a draft in a form that compares equal when nothing was really changed: a blank text
 * is the same as no text (the backend stores neither), and the order of the keys does not matter.
 */
function contentKey(draft: Draft): string {
  const clean = (texts: LocalizedText): [string, string][] =>
    Object.entries(texts)
      .filter((entry): entry is [string, string] => !!entry[1]?.trim())
      .sort(([a], [b]) => a.localeCompare(b));
  return JSON.stringify({
    summary: clean(draft.changeSummary),
    sections: ROLES.map(role => [role, clean(draft.sections[role])]),
  });
}

function emptyDraft(): Draft {
  return { id: null, versionCode: '', changeSummary: {}, sections: emptySections() };
}

function draftFrom(version: AdminTermsVersion): Draft {
  return {
    id: version.id,
    versionCode: version.versionCode ?? '',
    changeSummary: { ...version.changeSummary },
    sections: {
      STUDENT: { ...version.sections.STUDENT },
      PROFESSOR: { ...version.sections.PROFESSOR },
      GESTOR: { ...version.sections.GESTOR },
      ADMIN: { ...version.sections.ADMIN },
    },
  };
}

/**
 * A fresh draft (`id: null`) seeded with another version's text, for "new from active".
 * The version code is NOT copied - it is the active version's own code, and a new
 * version needs its own, distinct one (the backend rejects a duplicate).
 */
function draftCopyOf(version: AdminTermsVersion): Draft {
  return { ...draftFrom(version), id: null, versionCode: '' };
}

/**
 * Converts a `date` input value (`YYYY-MM-DD`, no time of day) to a UTC ISO instant
 * (that calendar day's UTC midnight - a plain date input never carries a timezone, and
 * a `date`-only string is itself parsed as UTC midnight, so no local/UTC conversion is
 * needed here, unlike `datetime-local`). A native date picker closes as soon as a day
 * is picked, unlike `datetime-local`'s, which stays open for the time-of-day step.
 */
function dateInputToUtcIso(value: string): string | null {
  if (!value) return null;
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? null : date.toISOString();
}

/** Formats a `Date` as the value a `date` input expects, using its UTC calendar day. */
function formatUtcDateInput(date: Date): string {
  const pad = (n: number): string => String(n).padStart(2, '0');
  return `${date.getUTCFullYear()}-${pad(date.getUTCMonth() + 1)}-${pad(date.getUTCDate())}`;
}

/** Converts a UTC ISO instant to the value a `date` input expects, keeping the same calendar day. */
function utcIsoToDateInput(value: string | null): string {
  if (!value) return '';
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? '' : formatUtcDateInput(date);
}

/** `date` value for the current UTC day, shifted by `days` whole days (UTC calendar arithmetic). */
function dateInputDaysFromNow(days: number): string {
  const date = new Date();
  date.setUTCDate(date.getUTCDate() + days);
  return formatUtcDateInput(date);
}

/**
 * `date` value for a UTC ISO instant, shifted by `days` whole days, rounded UP to the next
 * whole day whenever the instant itself isn't already UTC midnight. UTC calendar arithmetic
 * on purpose: reading it with the local calendar would land a day early west of UTC (in
 * UTC-3, `2026-10-01T00:00Z` is still Sep 30). The round-up on top of that covers the one
 * version whose `effectiveFrom` isn't admin-picked (and so isn't UTC midnight): the DEC-T08
 * seed, stamped with the exact migration instant. A version scheduled from this same picker
 * is always already UTC midnight, so the round-up is a no-op for every later reschedule -
 * this only ever trims a day off the one-time seed edge case, never off normal use.
 */
function dateInputDaysAfterIso(iso: string, days: number): string {
  const date = new Date(iso);
  const hadTimeOfDay =
    date.getUTCHours() !== 0 ||
    date.getUTCMinutes() !== 0 ||
    date.getUTCSeconds() !== 0 ||
    date.getUTCMilliseconds() !== 0;
  date.setUTCHours(0, 0, 0, 0);
  date.setUTCDate(date.getUTCDate() + days + (hadTimeOfDay ? 1 : 0));
  return formatUtcDateInput(date);
}

/** Where a status sits in the published list: scheduled, then active, then the rest. */
function statusRank(status: string): number {
  if (status === 'SCHEDULED') return 0;
  return status === 'ACTIVE' ? 1 : 2;
}

/** The page index (0-based) kept inside what the list still has. */
function clampPage(page: number, total: number, size: number): number {
  return Math.min(page, Math.max(0, Math.ceil(total / size) - 1));
}

function pageOf<T>(list: readonly T[], page: number, size: number): T[] {
  return list.slice(page * size, (page + 1) * size);
}

/** A parsed semantic version (`major.minor.patch`). */
interface SemVer {
  major: number;
  minor: number;
  patch: number;
}

/**
 * Parses a version code into `{major, minor, patch}`. Accepts the full `vX.Y.Z` form
 * (the "v" prefix is optional on input - the UI always supplies it) and, for backward
 * compatibility with versions created before this format existed, a bare `vN` as `N.0.0`.
 */
function parseSemVer(code: string): SemVer | null {
  const trimmed = code.trim();
  const full = /^v?(\d+)\.(\d+)\.(\d+)$/.exec(trimmed);
  if (full) {
    return { major: Number(full[1]), minor: Number(full[2]), patch: Number(full[3]) };
  }
  const legacy = /^v?(\d+)$/i.exec(trimmed);
  return legacy ? { major: Number(legacy[1]), minor: 0, patch: 0 } : null;
}

/** Negative when `a` < `b`, positive when `a` > `b`, 0 when equal. */
function compareSemVer(a: SemVer, b: SemVer): number {
  return a.major - b.major || a.minor - b.minor || a.patch - b.patch;
}

function formatSemVer(v: SemVer): string {
  return `v${v.major}.${v.minor}.${v.patch}`;
}

/** The version code as a comparable number; a code that is not semver sorts as `v0.0.0`. */
function semVerOf(code: string | null | undefined): SemVer {
  return (code ? parseSemVer(code) : null) ?? { major: 0, minor: 0, patch: 0 };
}

/**
 * TyC admin panel (DEC-T07): platform only, behind `manageTerms`, mounted under
 * `/platform/legal/terms`. Create/edit a draft with every role's text in every supported
 * locale, schedule/cancel it (scenario 7c: only one `SCHEDULED` at a time), delete a draft
 * that never left `DRAFT`.
 */
@Component({
  selector: 'app-legal-terms-page',
  standalone: true,
  imports: [
    AnnouncePaginationDirective,
    OverlayFocusDirective,
    FillDrawerHeightDirective,
    HelpHintBesideTitleDirective,
    HelpHintComponent,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericConfirmModal,
    GenericDisclosure,
    GenericDrawer,
    GenericEmptyState,
    GenericIcon,
    GenericInput,
    GenericDropdown,
    GenericListItem,
    GenericModal,
    GenericPagination,
    GenericSegmented,
    GenericSelect,
    GenericSkeleton,
    LegalTextComponent,
    LocalePickerComponent,
    TermsAuditComponent,
    GenericTextarea,
    TPipe,
    GenericSubtitle,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './legal-terms-page.component.html',
  styleUrl: './legal-terms-page.component.css',
})
export class LegalTermsPageComponent {
  private readonly format = inject(RegionalFormatService);
  private readonly adminTerms = inject(AdminTermsService);
  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);

  protected readonly roles = ROLES;
  protected readonly supportedLangs = SUPPORTED_LANGS;

  protected readonly versionsResource = this.adminTerms.versionsResource();
  protected readonly versions = computed(() => valueOr(this.versionsResource, undefined) ?? []);
  protected readonly scheduledVersion = computed(
    () => this.versions().find(version => version.status === 'SCHEDULED') ?? null,
  );
  /** The drafts, the one touched last first: what was just created or edited is on top. */
  protected readonly drafts = computed(() =>
    this.versions()
      .filter(version => version.status === 'DRAFT')
      .sort((a, b) => touchedAt(b) - touchedAt(a)),
  );
  /** The draft just created or edited, lit up in the list until the admin moves on. */
  private readonly highlightedDraftId = signal<string | null>(null);
  protected readonly highlightedDraft = computed(
    () => this.drafts().find(draft => draft.id === this.highlightedDraftId())?.id ?? null,
  );
  /**
   * The published versions in the order that keeps what matters on the first page: the
   * scheduled one, then the ACTIVE one, then the retired, each group newest code first.
   */
  protected readonly published = computed(() =>
    this.versions()
      .filter(version => version.status !== 'DRAFT')
      .sort(
        (a, b) =>
          statusRank(a.status) - statusRank(b.status) ||
          compareSemVer(semVerOf(b.versionCode), semVerOf(a.versionCode)),
      ),
  );

  /** Rows per page, shared by the drafts and the published versions. */
  protected readonly pageSize = persistedPageSize(PAGE_SIZE.list);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.list;
  protected readonly draftsPage = signal(0);
  protected setPageSize(size: number): void {
    this.pageSize.set(size);
    this.draftsPage.set(0);
    this.publishedPage.set(0);
  }

  protected readonly publishedPage = signal(0);
  /** The page shown, pulled back when a delete or a cancel leaves the list shorter. */
  protected readonly draftsCurrentPage = computed(() =>
    clampPage(this.draftsPage(), this.drafts().length, this.pageSize()),
  );
  protected readonly publishedCurrentPage = computed(() =>
    clampPage(this.publishedPage(), this.published().length, this.pageSize()),
  );
  protected readonly pagedDrafts = computed(() =>
    pageOf(this.drafts(), this.draftsCurrentPage(), this.pageSize()),
  );
  protected readonly pagedPublished = computed(() =>
    pageOf(this.published(), this.publishedCurrentPage(), this.pageSize()),
  );

  /**
   * A single draft is the pending work to put in front of the admin; none or several stay folded.
   * What the admin chooses holds only while the number of drafts stays the same: once a draft is
   * saved, scheduled, deleted or comes back from a cancelled launch, the default applies again
   * instead of an old choice.
   */
  protected readonly draftsOpen = linkedSignal({
    // A string, so the collapsible only goes back to its default when one of the two really changes.
    source: () => `${this.drafts().length}|${this.highlightedDraft() ?? ''}`,
    // A draft just saved is shown: the list opens on it whatever the count.
    computation: () =>
      untracked(() => this.highlightedDraft() !== null || this.drafts().length === 1),
  });
  /** The published versions are history: folded until the admin asks for them. */
  protected readonly versionsOpen = signal(false);

  protected setDraftsOpen(open: boolean): void {
    this.draftsOpen.set(open);
  }

  protected setVersionsOpen(open: boolean): void {
    this.versionsOpen.set(open);
  }
  protected readonly activeVersion = computed(
    () => this.versions().find(version => version.status === 'ACTIVE') ?? null,
  );

  protected readonly settingsResource = this.adminTerms.settingsResource();
  /**
   * The legal settings; none while their read failed (value() throws then): the defaults below
   * apply and the backend still enforces the real ones.
   */
  private readonly settings = computed(() => valueOr(this.settingsResource, undefined));
  protected readonly fallbackLocale = computed<LangCode>(
    () => this.settings()?.fallbackLocale ?? 'es',
  );

  protected readonly editing = signal<Draft | null>(null);
  /** One locale for the whole editor - every field is read/edited in the same language at once. */
  protected readonly editingLocale = signal<LangCode>(this.fallbackLocale());
  /** The section whose big editing drawer is open: the change summary or one role's text. */
  protected readonly editingSection = signal<EditingSection | null>(null);
  protected readonly saving = signal(false);
  protected readonly saveError = signal<string | null>(null);

  protected readonly missingLocales = computed(() => {
    const draft = this.editing();
    if (!draft) return [];
    const missing = new Set<LangCode>();
    for (const lang of SUPPORTED_LANGS) {
      if (lang === this.fallbackLocale()) continue;
      const summaryMissing = !draft.changeSummary[lang]?.trim();
      const sectionMissing = ROLES.some(role => !draft.sections[role][lang]?.trim());
      if (summaryMissing || sectionMissing) missing.add(lang);
    }
    return [...missing];
  });

  protected readonly schedulingId = signal<string | null>(null);
  /** A draft just saved with "save and schedule": its schedule drawer opens once it is listed. */
  private readonly scheduleAfterSave = signal<string | null>(null);
  private readonly openScheduleOnceListed = effect(() => {
    const id = this.scheduleAfterSave();
    if (!id) return;
    const saved = this.versions().find(version => version.id === id && version.status === 'DRAFT');
    if (!saved) return;
    untracked(() => {
      this.scheduleAfterSave.set(null);
      this.startSchedule(saved);
    });
  });
  /** The code the draft will go out under, typed as `vX.Y.Z` (the `v` is fixed in the form). */
  protected readonly scheduleCode = signal('');
  protected readonly effectiveFromInput = signal('');
  /**
   * Whether this version ever requires an explicit accept (`enforcementDate` set, from
   * `enforcementDateInput`) or is auto-accepted for everyone and only surfaces as a
   * notification (`enforcementDate = null`).
   */
  protected readonly requiresApproval = signal(false);
  /**
   * When `requiresApproval` is on, the date acceptance becomes mandatory - independent of
   * `effectiveFromInput` (DEC-T01's configurable grace period). Defaults to `effectiveFromInput`
   * (immediate blocking) but the admin can push it later.
   */
  protected readonly enforcementDateInput = signal('');
  /** The validated request, held while the admin confirms (or cancels) the warning. */
  protected readonly pendingSchedule = signal<{
    id: string;
    versionCode: string;
    effectiveFrom: string;
    enforcementDate: string | null;
  } | null>(null);
  /** True once the form validated and the mass-notification warning is showing. */
  protected readonly scheduleConfirmPending = computed(() => this.pendingSchedule() !== null);
  /**
   * Whether the admin picked `enforcementDateInput` by hand. While it's still untouched it
   * follows `effectiveFromInput` (immediate blocking) instead of drifting out of range.
   */
  private readonly enforcementDateTouched = signal(false);
  protected readonly scheduling = signal(false);
  protected readonly scheduleError = signal<string | null>(null);
  protected readonly cancelScheduleCandidate = signal<AdminTermsVersion | null>(null);
  protected readonly cancellingSchedule = signal(false);
  protected readonly cancelScheduleError = signal<string | null>(null);

  /**
   * Earliest selectable `effectiveFrom`: tomorrow at the soonest, but never before the
   * cooldown (`legal_settings.minDaysBetweenVersions`) from the currently ACTIVE version's
   * own `effectiveFrom` has elapsed - the backend rejects anything earlier than that (DEC-T05)
   * with a 409, so picking it here keeps the date field itself from offering a doomed date.
   */
  protected effectiveFromMinInput(): string {
    const tomorrow = dateInputDaysFromNow(1);
    const active = this.activeVersion();
    if (!active?.effectiveFrom) return tomorrow;
    const cooldownDays = this.settings()?.minDaysBetweenVersions ?? 0;
    const cooldownFloor = dateInputDaysAfterIso(active.effectiveFrom, cooldownDays);
    return cooldownFloor > tomorrow ? cooldownFloor : tomorrow;
  }

  /** Latest selectable `effectiveFrom`: 30 days from now. */
  protected effectiveFromMaxInput(): string {
    return dateInputDaysFromNow(30);
  }

  /** Earliest selectable `enforcementDate`: never before `effectiveFrom` (backend rejects it). */
  protected enforcementDateMinInput(): string {
    return this.effectiveFromInput() || this.effectiveFromMinInput();
  }

  /** Latest selectable `enforcementDate`: a generous 90-day grace window past `effectiveFrom`. */
  protected enforcementDateMaxInput(): string {
    const effectiveFrom = this.effectiveFromInput();
    return effectiveFrom ? dateInputDaysAfterIso(effectiveFrom, 90) : this.effectiveFromMaxInput();
  }

  /**
   * Toggling the checkbox on seeds `enforcementDateInput` with `effectiveFromInput` (immediate
   * blocking) when it's still empty, so the date field never opens blank.
   */
  protected setRequiresApproval(checked: boolean): void {
    this.requiresApproval.set(checked);
    // The start date may have moved while it was unticked: the deadline catches up on ticking.
    if (checked) this.followEffectiveFrom();
  }

  /**
   * Keeps the deadline coherent when `effectiveFrom` moves after the checkbox was ticked: an
   * untouched (or now out-of-range) deadline follows the new date, so the admin never gets a
   * "deadline earlier than the active date" error on a field they never edited, nor a grace
   * period nobody chose.
   */
  protected setEffectiveFrom(value: string): void {
    this.effectiveFromInput.set(value);
    // Also while approval is unticked: the deadline field is hidden then, but it keeps its value
    // and would come back stale when the box is ticked again.
    this.followEffectiveFrom();
  }

  /** Moves the deadline to the start date unless the admin picked one by hand that still fits. */
  private followEffectiveFrom(): void {
    const effectiveFrom = this.effectiveFromInput();
    const current = this.enforcementDateInput();
    const outOfRange =
      !!current &&
      !!effectiveFrom &&
      (current < this.enforcementDateMinInput() || current > this.enforcementDateMaxInput());
    if (!current || !this.enforcementDateTouched() || outOfRange) {
      this.enforcementDateInput.set(effectiveFrom);
      this.enforcementDateTouched.set(false);
    }
  }

  protected setEnforcementDate(value: string): void {
    this.enforcementDateInput.set(value);
    this.enforcementDateTouched.set(true);
  }

  /** The configured cooldown (DEC-T05), to spell it out in the date field's hint. */
  protected readonly cooldownDays = computed(() => this.settings()?.minDaysBetweenVersions ?? 0);

  /** Highest semantic version among the versions that went out (`v0.0.0` when none parse). */
  private readonly maxSemVer = computed<SemVer>(() =>
    this.versions()
      .filter(version => version.status !== 'DRAFT')
      .reduce<SemVer>(
        (max, version) => {
          const parsed = version.versionCode ? parseSemVer(version.versionCode) : null;
          return parsed && compareSemVer(parsed, max) > 0 ? parsed : max;
        },
        { major: 0, minor: 0, patch: 0 },
      ),
  );

  /**
   * Suggested code for `draftId`: the highest one that went out with its patch bumped, moving on
   * while another version already holds it. A cancelled launch leaves its draft with the code it
   * was given, so the plain bump can well be taken. Always editable by hand.
   */
  private suggestedCodeFor(draftId: string): string {
    const taken = new Set(
      this.versions()
        .filter(version => version.id !== draftId && version.versionCode)
        .map(version => version.versionCode),
    );
    let candidate = { ...this.maxSemVer() };
    do {
      candidate = { ...candidate, patch: candidate.patch + 1 };
    } while (taken.has(formatSemVer(candidate)));
    return formatSemVer(candidate);
  }

  /**
   * The code the schedule form starts with for a draft: the one it already has, while that is still
   * good to go out under (not held by another version, and above what went out); otherwise the
   * suggestion. A draft whose launch was cancelled, then passed by a later one, would otherwise
   * open with a code the form refuses.
   */
  private startingCodeFor(draft: AdminTermsVersion): string {
    const own = draft.versionCode;
    const heldByAnother = this.versions().some(
      version => version.id !== draft.id && version.versionCode === own,
    );
    const usable = !!own && !heldByAnother && this.versionCodeError(own) === null;
    return usable ? own : this.suggestedCodeFor(draft.id);
  }

  protected readonly deleteCandidate = signal<AdminTermsVersion | null>(null);
  protected readonly deleting = signal(false);
  protected readonly deleteError = signal<string | null>(null);

  /** The published version currently open in the "read full text" modal, or none. */
  protected readonly readingVersion = signal<AdminTermsVersion | null>(null);
  private readonly readingPage = viewChild<ElementRef<HTMLElement>>('readingPage');
  /** One role, or `ALL`: every role's text in a row, after the change summary. */
  protected readonly readingRole = signal<ReadingRole>('STUDENT');
  protected readonly readingLocale = signal<LangCode>(this.fallbackLocale());

  protected openSection(section: EditingSection): void {
    this.editingSection.set(section);
  }

  /** The draft already holds every keystroke, so closing is all that "accept" has to do. */
  protected closeSection(): void {
    this.editingSection.set(null);
  }

  protected sectionTitle(section: EditingSection): string {
    this.i18n.lang();
    return section === 'summary'
      ? this.i18n.t('admin.legalTerms.changeSummary')
      : this.roleLabel(section);
  }

  protected sectionText(section: EditingSection): string {
    return section === 'summary' ? this.summaryValue() : this.sectionValue(section);
  }

  protected setSectionText(section: EditingSection, value: string): void {
    if (section === 'summary') {
      this.setSummaryValue(value);
    } else {
      this.setSectionValue(section, value);
    }
  }

  /** Same idea as {@link sectionSummary}, for the change-summary field. */
  protected changeSummarySummary(): string {
    this.i18n.lang();
    const lang = this.editingLocale();
    if (lang !== this.fallbackLocale() && !this.editing()?.changeSummary[lang]?.trim()) {
      return this.i18n.t('admin.legalTerms.sectionSummaryMissing');
    }
    const length = this.summaryValue().trim().length;
    return length > 0
      ? this.i18n.t('admin.legalTerms.sectionSummaryChars', { count: length })
      : this.i18n.t('admin.legalTerms.sectionSummaryEmpty');
  }

  /** One line per role, shown while its section is closed. */
  protected sectionSummary(role: Role): string {
    this.i18n.lang();
    const lang = this.editingLocale();
    if (this.sectionMissing(role, lang)) {
      return this.i18n.t('admin.legalTerms.sectionSummaryMissing');
    }
    const length = this.sectionValue(role).trim().length;
    return length > 0
      ? this.i18n.t('admin.legalTerms.sectionSummaryChars', { count: length })
      : this.i18n.t('admin.legalTerms.sectionSummaryEmpty');
  }

  protected roleLabel(role: Role): string {
    this.i18n.lang();
    return this.i18n.t(`navbar.roles.${role}`);
  }

  /** The platform's names for some locales, joined for a sentence ("INGLÉS, ESPAÑOL"). */
  protected localeNames(langs: readonly LangCode[]): string {
    return langs.map(lang => this.i18n.t(`navbar.languages.${lang}`)).join(', ');
  }

  /**
   * One option per supported locale (DEC-T16: may grow beyond `es`/`en` without a UI change),
   * named like the platform's own language switcher ("Español" / "Inglés").
   */
  protected localeSelectOptions(): GenericSelectOption[] {
    return SUPPORTED_LANGS.map(lang => ({
      value: lang,
      label: this.i18n.t(`navbar.languages.${lang}`),
    }));
  }

  /** One tab per role - a fixed, closed set, unlike locales, so a segmented control fits it. */
  protected roleSegmentOptions(): GenericSegmentedOption[] {
    this.i18n.lang();
    return [
      { value: 'ALL', label: this.i18n.t('admin.legalTerms.allRoles') },
      ...ROLES.map(role => ({ value: role, label: this.roleLabel(role) })),
    ];
  }

  /** True when a locale other than the fallback is missing this role's text (shows the fallback instead of nothing). */
  protected sectionMissing(role: Role, lang: LangCode): boolean {
    return lang !== this.fallbackLocale() && !this.editing()?.sections[role][lang]?.trim();
  }

  protected setEditingLocale(lang: string): void {
    this.editingLocale.set(lang as LangCode);
  }

  protected sectionValue(role: Role): string {
    const lang = this.editingLocale();
    return this.editing()?.sections[role][lang] ?? '';
  }

  protected setSectionValue(role: Role, value: string): void {
    const lang = this.editingLocale();
    this.editing.update(draft => {
      if (!draft) return draft;
      return {
        ...draft,
        sections: { ...draft.sections, [role]: { ...draft.sections[role], [lang]: value } },
      };
    });
  }

  /** The list row's summary in the navbar's current language, falling back when missing. */
  protected viewSummary(version: AdminTermsVersion): string {
    const lang = this.i18n.lang();
    return version.changeSummary[lang] ?? version.changeSummary[this.fallbackLocale()] ?? '';
  }

  /** Opens the "read full text" modal for a published version, in the navbar's current language. */
  protected openReading(version: AdminTermsVersion): void {
    this.readingRole.set('ALL');
    this.readingLocale.set(this.i18n.lang());
    this.readingVersion.set(version);
  }

  protected closeReading(): void {
    this.readingVersion.set(null);
  }

  protected setReadingRole(role: string): void {
    this.readingRole.set(role as ReadingRole);
    this.readFromTheTop();
  }

  protected setReadingLocale(lang: string): void {
    // Same text in another language: the reader keeps their place.
    this.readingLocale.set(lang as LangCode);
  }

  /**
   * The text scrolls inside its own box while the header and the footer stay put. Another role is
   * another text, so it starts from its first line instead of wherever the last one was.
   */
  private readFromTheTop(): void {
    const box = this.readingPage();
    if (box) box.nativeElement.scrollTop = 0;
  }

  /** What the scrolling page holds, for the screen reader: the version and the role being read. */
  protected readingRegionLabel(): string {
    this.i18n.lang();
    const version = this.readingVersion();
    return this.i18n.t('admin.legalTerms.readingRegion', {
      version: version?.versionCode ?? version?.id ?? '',
      role: this.readingRoleLabel(),
    });
  }

  private readingRoleLabel(): string {
    const role = this.readingRole();
    return role === 'ALL' ? this.i18n.t('admin.legalTerms.allRoles') : this.roleLabel(role);
  }

  /** The reading modal's change summary, falling back to the fallback locale when missing. */
  protected readingSummary(): string {
    const version = this.readingVersion();
    if (!version) return '';
    return (
      version.changeSummary[this.readingLocale()] ??
      version.changeSummary[this.fallbackLocale()] ??
      ''
    );
  }

  /** The reading modal's section text for the selected role, falling back when missing. */
  protected readingText(): string {
    const version = this.readingVersion();
    if (!version) return '';
    const role = this.readingRole();
    return role === 'ALL' ? '' : this.roleText(version, role);
  }

  /** Every role's text, in order, for the "all together" view. */
  protected readingBlocks(): { role: Role; label: string; text: string }[] {
    const version = this.readingVersion();
    if (!version) return [];
    this.i18n.lang();
    return ROLES.map(role => ({
      role,
      label: this.roleLabel(role),
      text: this.roleText(version, role),
    }));
  }

  private roleText(version: AdminTermsVersion, role: Role): string {
    const section = version.sections[role];
    return section?.[this.readingLocale()] ?? section?.[this.fallbackLocale()] ?? '';
  }

  protected summaryValue(): string {
    return this.editing()?.changeSummary[this.editingLocale()] ?? '';
  }

  protected setSummaryValue(value: string): void {
    const lang = this.editingLocale();
    this.editing.update(draft =>
      draft ? { ...draft, changeSummary: { ...draft.changeSummary, [lang]: value } } : draft,
    );
  }

  /** The editable `X.Y.Z` portion the admin types when scheduling; the `v` prefix is fixed. */
  protected scheduleCodeSuffix(): string {
    return this.scheduleCode().replace(/^v/i, '');
  }

  /** Strips a leading `v`/`V` the admin may paste (version codes elsewhere are shown with it). */
  protected setScheduleCodeSuffix(value: string): void {
    this.scheduleCode.set(`v${value.replace(/^v/i, '')}`);
  }

  /**
   * `null` when `code` is fine to create with; otherwise the i18n key (plus any interpolation
   * params) of the error to show. Three checks, in order: well-formed `X.Y.Z`, strictly greater
   * than the current max (DEC: never equal or regressive), and the major number doesn't skip
   * ahead past the next one still available (DEC: e.g. v1.x.x -> v3.x.x is not allowed, but
   * v1.x.x -> v2.x.x, or any same-major minor/patch bump, is).
   */
  private versionCodeError(code: string): { key: string; params?: I18nParams } | null {
    const parsed = parseSemVer(code);
    if (!parsed || !VERSION_CODE_FORMAT.test(code.trim())) {
      return { key: 'admin.legalTerms.errors.versionCodeInvalidFormat' };
    }
    const max = this.maxSemVer();
    if (compareSemVer(parsed, max) <= 0) {
      return { key: 'admin.legalTerms.errors.versionCodeRegressive' };
    }
    if (parsed.major > max.major + 1) {
      return {
        key: 'admin.legalTerms.errors.versionCodeMajorSkip',
        params: { nextMajor: max.major + 1 },
      };
    }
    return null;
  }

  /**
   * Starts a new draft pre-filled with the ACTIVE version's text as a
   * starting point, so an admin publishing an update only has to edit what
   * changed instead of retyping every role in every locale from scratch.
   * Falls back to a blank draft when there is no ACTIVE version yet.
   */
  protected startCreate(): void {
    this.highlightedDraftId.set(null);
    this.saveError.set(null);
    this.resetEditorLocales();
    const active = this.activeVersion();
    const draft = active ? draftCopyOf(active) : emptyDraft();
    this.openEditor({ ...draft, versionCode: '' });
  }

  protected startEdit(version: AdminTermsVersion): void {
    this.highlightedDraftId.set(null);
    this.saveError.set(null);
    this.resetEditorLocales();
    this.openEditor(draftFrom(version));
  }

  /** What the editor opened with, to tell whether the admin changed anything since. */
  private readonly editingBaseline = signal('');
  /** Whether the draft in the editor differs from how it opened: only then is there anything to save. */
  protected readonly editingDirty = computed(() => {
    const draft = this.editing();
    return !!draft && contentKey(draft) !== this.editingBaseline();
  });

  private openEditor(draft: Draft): void {
    this.editingBaseline.set(contentKey(draft));
    this.editing.set(draft);
  }

  /**
   * Opens the editor on the backend's fallback locale, no section drawer open. Done here
   * rather than in the field initializers: those run before `settingsResource` loads, so they
   * would always pick the `'es'` default - and state left over while editing one draft
   * shouldn't carry over to the next one either.
   */
  private resetEditorLocales(): void {
    this.editingLocale.set(this.fallbackLocale());
    this.editingSection.set(null);
  }

  protected cancelEdit(): void {
    // Leaving a draft untouched still leaves it where the admin was: lit up, with the list open.
    const id = this.editing()?.id;
    if (id) this.highlightedDraftId.set(id);
    this.editingSection.set(null);
    this.editing.set(null);
  }

  /**
   * Saves the draft. With `thenSchedule` it carries on straight into the schedule drawer with this
   * very draft picked, so a version the admin already means to launch needs no second trip to the
   * list: the drawer opens as soon as the saved draft shows up in the reloaded list.
   */
  protected saveDraft(thenSchedule = false): void {
    const draft = this.editing();
    if (!draft || this.saving()) return;
    this.saving.set(true);
    this.saveError.set(null);
    const body = { sections: draft.sections, changeSummary: draft.changeSummary };
    const request: Observable<unknown> = draft.id
      ? this.adminTerms.update(draft.id, body)
      : this.adminTerms.create(body);
    request.subscribe({
      next: result => {
        this.saving.set(false);
        this.editingSection.set(null);
        this.editing.set(null);
        this.versionsResource.reload();
        const savedId = draft.id ?? (result as { id?: string } | null | undefined)?.id;
        if (savedId) {
          // Created or edited, it is the one to look at: it is listed first, lit up and in view.
          this.highlightedDraftId.set(savedId);
          this.draftsPage.set(0);
        }
        if (thenSchedule && savedId) this.scheduleAfterSave.set(savedId);
      },
      error: (error: unknown) => {
        this.saving.set(false);
        this.saveError.set(this.saveFailureText(error));
      },
    });
  }

  /**
   * Text for a failed save. A body past the limit also has the `validation` type, so it is told
   * apart first: asking to complete the fallback language would send the person the wrong way.
   */
  private saveFailureText(error: unknown): string {
    if (!(error instanceof ApiError)) return this.i18n.t('admin.legalTerms.errors.saveFailed');
    if (error.code === 'PAYLOAD_TOO_LARGE') {
      const max = error.params['max'];
      return typeof max === 'number'
        ? this.i18n.t('admin.legalTerms.errors.tooLarge', { maxKb: Math.floor(max / 1024) })
        : error.message;
    }
    return this.i18n.t(
      error.slug === 'validation'
        ? 'admin.legalTerms.errors.validation'
        : 'admin.legalTerms.errors.saveFailed',
    );
  }

  /**
   * Opens the schedule form already filled in the way most launches go: "requires approval"
   * ticked, and both dates on the closest day allowed (tomorrow, or the end of the cooldown when
   * there is one). A date the draft already carries from an earlier schedule is kept while it is
   * still allowed.
   */
  protected startSchedule(version?: AdminTermsVersion): void {
    const draft = version ?? this.drafts()[0];
    if (!draft) return;
    this.scheduleError.set(null);
    this.schedulingId.set(draft.id);
    this.scheduleCode.set(this.startingCodeFor(draft));
    const earliest = this.effectiveFromMinInput();
    const keptStart = utcIsoToDateInput(draft.effectiveFrom);
    const effectiveFrom =
      keptStart >= earliest && keptStart <= this.effectiveFromMaxInput() ? keptStart : earliest;
    this.effectiveFromInput.set(effectiveFrom);
    this.requiresApproval.set(true);
    const keptDeadline = utcIsoToDateInput(draft.enforcementDate);
    const deadlineKept = keptDeadline !== '' && keptDeadline >= effectiveFrom;
    this.enforcementDateInput.set(deadlineKept ? keptDeadline : effectiveFrom);
    // A deadline the admin set earlier stays; otherwise it keeps following the start date.
    this.enforcementDateTouched.set(deadlineKept && keptDeadline !== effectiveFrom);
  }

  /** Another draft was picked in the schedule form: its code (or the suggested one) comes in. */
  protected chooseScheduleDraft(id: string): void {
    const draft = this.drafts().find(version => version.id === id);
    if (!draft) return;
    this.schedulingId.set(draft.id);
    this.scheduleCode.set(this.startingCodeFor(draft));
    this.scheduleError.set(null);
  }

  /** The picked draft's change summary is open in its modal over the schedule drawer. */
  protected readonly draftSummaryOpen = signal(false);

  protected openDraftSummary(): void {
    this.draftSummaryOpen.set(true);
  }

  protected closeDraftSummary(): void {
    this.draftSummaryOpen.set(false);
  }

  protected cancelScheduleForm(): void {
    this.draftSummaryOpen.set(false);
    this.schedulingId.set(null);
    this.scheduleCode.set('');
    this.requiresApproval.set(false);
    this.enforcementDateInput.set('');
    this.enforcementDateTouched.set(false);
    this.pendingSchedule.set(null);
  }

  /**
   * Validates the form and, once it's valid, holds off on the actual POST until
   * {@link confirmScheduleNotify} - scheduling now fires `TERMS_VERSION_SCHEDULED`
   * (DEC-T22 in tpi-users), which notifies every active user, so it needs its own
   * explicit confirmation step instead of submitting the instant this form is valid.
   */
  protected requestSchedule(): void {
    const id = this.schedulingId();
    const effectiveFrom = dateInputToUtcIso(this.effectiveFromInput());
    // A second click while the first POST is in flight would get a 409 (only one SCHEDULED at
    // a time) and show it over a schedule that actually went through.
    if (!id || !effectiveFrom || this.scheduling()) return;

    // The code is decided here: well formed, unused, higher than what went out, no major skipped.
    const code = this.scheduleCode();
    const inUse = this.versions().some(
      version => version.id !== id && version.versionCode === code,
    );
    const codeError = inUse
      ? { key: 'admin.legalTerms.errors.versionCodeInUse' }
      : this.versionCodeError(code);
    if (codeError) {
      this.scheduleError.set(
        this.i18n.t(codeError.key, 'params' in codeError ? codeError.params : undefined),
      );
      return;
    }

    // Guards the picker's own min/max in case a typed value bypassed them.
    const input = this.effectiveFromInput();
    if (input < this.effectiveFromMinInput() || input > this.effectiveFromMaxInput()) {
      this.scheduleError.set(this.i18n.t('admin.legalTerms.errors.effectiveFromOutOfRange'));
      return;
    }

    // Needs explicit accept by enforcementDate, or never blocks (everyone keeps the version they
    // accepted and may take the new one whenever they like). enforcementDate is independent from effectiveFrom (DEC-T01's configurable
    // grace period) - the admin picks it via enforcementDateInput, defaulting to
    // effectiveFrom (immediate blocking) but freely pushable later.
    let enforcementDate: string | null = null;
    if (this.requiresApproval()) {
      // Guards the picker's own min/max too, same as effectiveFromInput above: below the
      // min (< effectiveFrom) gets the specific message, above the max (or unparseable)
      // gets the generic one, same split effectiveFromInput's own check doesn't need
      // because it only has one message either way. An empty field is an error of its own:
      // falling back to effectiveFrom would silently turn a cleared deadline into immediate
      // blocking (plus a mass notification).
      const enforcementInput = this.enforcementDateInput();
      if (!enforcementInput) {
        this.scheduleError.set(this.i18n.t('admin.legalTerms.errors.enforcementDateRequired'));
        return;
      }
      if (enforcementInput < this.enforcementDateMinInput()) {
        this.scheduleError.set(
          this.i18n.t('admin.legalTerms.errors.enforcementDateBeforeEffectiveFrom'),
        );
        return;
      }
      enforcementDate = dateInputToUtcIso(enforcementInput);
      if (!enforcementDate || enforcementInput > this.enforcementDateMaxInput()) {
        this.scheduleError.set(this.i18n.t('admin.legalTerms.errors.enforcementDateOutOfRange'));
        return;
      }
    }
    this.scheduleError.set(null);
    this.pendingSchedule.set({ id, versionCode: code, effectiveFrom, enforcementDate });
  }

  protected cancelScheduleConfirm(): void {
    this.pendingSchedule.set(null);
  }

  /** Actually submits the schedule, once the admin confirmed the mass-notification warning. */
  protected confirmScheduleNotify(): void {
    const pending = this.pendingSchedule();
    // A second click while the first POST is in flight would get a 409 (only one SCHEDULED at
    // a time) and show it over a schedule that actually went through.
    if (!pending || this.scheduling()) return;
    this.scheduleError.set(null);
    this.scheduling.set(true);
    this.adminTerms
      .schedule(pending.id, {
        versionCode: pending.versionCode,
        effectiveFrom: pending.effectiveFrom,
        enforcementDate: pending.enforcementDate,
      })
      .subscribe({
        next: () => {
          this.scheduling.set(false);
          this.pendingSchedule.set(null);
          this.schedulingId.set(null);
          this.versionsResource.reload();
        },
        error: (error: unknown) => {
          this.scheduling.set(false);
          // Goes back to the form (not the confirm step) so the error shows next to the
          // fields it's about, same as every other validation error in this form. Dropping
          // pendingSchedule also keeps a stray confirmScheduleNotify() from resubmitting it.
          this.pendingSchedule.set(null);
          this.scheduleError.set(this.failureText(error, 'admin.legalTerms.errors.scheduleFailed'));
        },
      });
  }

  protected requestCancelSchedule(version: AdminTermsVersion): void {
    this.cancelScheduleError.set(null);
    this.cancelScheduleCandidate.set(version);
  }

  protected cancelCancelSchedule(): void {
    this.cancelScheduleCandidate.set(null);
  }

  protected confirmCancelSchedule(): void {
    const version = this.cancelScheduleCandidate();
    if (!version || this.cancellingSchedule()) return;
    this.cancellingSchedule.set(true);
    this.cancelScheduleError.set(null);
    this.adminTerms.cancel(version.id).subscribe({
      next: () => {
        this.cancellingSchedule.set(false);
        this.cancelScheduleCandidate.set(null);
        this.versionsResource.reload();
        this.toast.success(this.i18n.t('admin.legalTerms.toasts.scheduleCancelled'));
      },
      // E.g. a 409 because the version went ACTIVE in the meantime: without this the admin
      // would believe the schedule was cancelled.
      error: (error: unknown) => {
        this.cancellingSchedule.set(false);
        this.cancelScheduleError.set(
          this.failureText(error, 'admin.legalTerms.errors.cancelScheduleFailed'),
        );
      },
    });
  }

  /**
   * Text for a failed request. The backend's own wording is never shown: an `ApiError` is read
   * only when the interceptor resolved it from the dictionary (the service sent a contract `code`)
   * or when it is a field validation, which names the field on purpose. Anything else gets the
   * screen's own message.
   */
  private failureText(error: unknown, fallbackKey: string): string {
    this.i18n.lang();
    if (error instanceof ApiError && (error.code || error.slug === 'validation')) {
      return error.message;
    }
    return this.i18n.t(fallbackKey);
  }

  /** What a version is called on screen: its code, or the draft's date while it has none. */
  protected versionDisplay(version: AdminTermsVersion): string {
    return version.versionCode ?? this.draftLabel(version);
  }

  /**
   * Name of a draft in pickers and menus: when it was created or last edited. A draft has no
   * version to show (its code is only decided when it is scheduled) and its summary is usually a
   * copy of another one, so the moment is what tells drafts apart. Without it (no dates from the
   * backend) the start of the summary stands in, cut short.
   */
  protected draftLabel(draft: AdminTermsVersion): string {
    this.i18n.lang();
    const when = this.draftWhen(draft);
    if (when) return when;
    const summary = this.viewSummary(draft).replace(/\s+/g, ' ').trim();
    const text = !summary
      ? this.i18n.t('admin.legalTerms.draftUntitled')
      : summary.length > DRAFT_LABEL_MAX
        ? `${summary.slice(0, DRAFT_LABEL_MAX).trimEnd()}…`
        : summary;
    return text;
  }

  /** The draft the schedule drawer is on, whose summary is previewed under the picker. */
  protected readonly scheduleDraft = computed(
    () => this.drafts().find(draft => draft.id === this.schedulingId()) ?? null,
  );

  /** When the draft was last touched, and whether that was an edit or only its creation. */
  private draftStamp(draft: AdminTermsVersion): { edited: boolean; date: string } | null {
    const created = Date.parse(draft.createdAt ?? '');
    const updated = Date.parse(draft.updatedAt ?? '');
    const edited =
      !Number.isNaN(created) && !Number.isNaN(updated) && updated - created > EDITED_AFTER_MS;
    const instant = edited ? draft.updatedAt : (draft.createdAt ?? draft.updatedAt);
    const at = instant ? new Date(instant) : null;
    if (!at || Number.isNaN(at.getTime())) return null;
    return {
      edited,
      date: this.format.dateTime(at),
    };
  }

  /** Formats a calendar day stored as midnight UTC without moving it to SYS-02. */
  protected dateAtUtc(value: string | null | undefined): string {
    return this.format.date(value, 'UTC');
  }

  /** The line under a draft's summary: "Edited on …" once it was edited, otherwise "Created on …". */
  protected draftWhen(draft: AdminTermsVersion): string {
    this.i18n.lang();
    const stamp = this.draftStamp(draft);
    if (!stamp) return '';
    return this.i18n.t(
      stamp.edited ? 'admin.legalTerms.draftEdited' : 'admin.legalTerms.draftCreated',
      { date: stamp.date },
    );
  }

  /** The drafts the schedule form can pick from. */
  protected scheduleDraftOptions(): GenericSelectOption[] {
    return this.drafts().map(draft => ({ value: draft.id, label: this.draftLabel(draft) }));
  }

  /**
   * Whether accepting is asked later than the version takes effect: it has a deadline set on a day
   * after its start, so whoever has not accepted can still use the platform until then.
   */
  protected hasGracePeriod(version: AdminTermsVersion): boolean {
    const start = utcIsoToDateInput(version.effectiveFrom);
    const deadline = utcIsoToDateInput(version.enforcementDate);
    return start !== '' && deadline > start;
  }

  /** Whether any draft can be scheduled right now: there is one, and nothing else is scheduled. */
  protected readonly canSchedule = computed(
    () => this.drafts().length > 0 && !this.scheduledVersion(),
  );

  /** Row menu of a draft: more than one action, one of them destructive, so they live in a menu. */
  protected draftMenu(): GenericMenuItem[] {
    this.i18n.lang();
    return [
      { id: 'edit', label: this.i18n.t('admin.legalTerms.edit') },
      {
        id: 'schedule',
        label: this.i18n.t('admin.legalTerms.schedule'),
        disabled: !!this.scheduledVersion(),
      },
      { id: 'delete', label: this.i18n.t('admin.legalTerms.delete'), danger: true },
    ];
  }

  protected onDraftMenu(draft: AdminTermsVersion, item: GenericMenuItem): void {
    if (item.id === 'edit') this.startEdit(draft);
    else if (item.id === 'schedule') this.startSchedule(draft);
    else if (item.id === 'delete') this.requestDelete(draft);
  }

  /** Row menu of the scheduled version: reading it or cancelling the launch. */
  protected versionMenu(): GenericMenuItem[] {
    this.i18n.lang();
    return [
      { id: 'view', label: this.i18n.t('admin.legalTerms.view') },
      {
        id: 'cancel',
        label: this.i18n.t('admin.legalTerms.cancelSchedule'),
        disabled: this.cancellingSchedule(),
      },
    ];
  }

  protected onVersionMenu(version: AdminTermsVersion, item: GenericMenuItem): void {
    if (item.id === 'view') this.openReading(version);
    else if (item.id === 'cancel') this.requestCancelSchedule(version);
  }

  /** Accessible name of a row's menu button. */
  protected rowMenuLabel(version: AdminTermsVersion): string {
    this.i18n.lang();
    return this.i18n.t('admin.legalTerms.rowActions', {
      version: this.versionDisplay(version),
    });
  }

  protected requestDelete(version: AdminTermsVersion): void {
    this.deleteError.set(null);
    this.deleteCandidate.set(version);
  }

  protected cancelDelete(): void {
    this.deleteCandidate.set(null);
  }

  protected confirmDelete(): void {
    const version = this.deleteCandidate();
    if (!version || this.deleting()) return;
    this.deleting.set(true);
    this.deleteError.set(null);
    this.adminTerms.deleteDraft(version.id).subscribe({
      next: () => {
        this.deleting.set(false);
        this.deleteCandidate.set(null);
        this.versionsResource.reload();
        this.toast.success(this.i18n.t('admin.legalTerms.toasts.draftDeleted'));
      },
      error: (error: unknown) => {
        this.deleting.set(false);
        this.deleteError.set(this.failureText(error, 'admin.legalTerms.errors.deleteFailed'));
      },
    });
  }
}
