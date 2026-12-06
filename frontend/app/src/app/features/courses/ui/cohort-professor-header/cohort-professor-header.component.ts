import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericDropdown,
  GenericIcon,
  GenericMenuItem,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { VisionService } from '../../../../core/a11y/vision.service';
import { colorBlindSafe } from '../../../../core/a11y/vision-color';
import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';

import { CourseCohortDetail } from '../../data-access/cohort-detail.models';
import { cohortDisplayName, readCohortSettings } from '../../data-access/cohort-settings.models';
import {
  CohortTutorInfo,
  CurrentUserIdentity,
  extractTutorsList,
} from '../../data-access/cohort-tutors.util';
import { CohortStatus } from '../../data-access/course-cohort.models';
import { StudentCourseStats } from '../../data-access/student-courses.models';
import { COURSES_HELP_TOPICS } from '../../help-topics';
import { CohortStudentPanelComponent } from '../cohort-student-panel/cohort-student-panel.component';
import { CourseTeamChipsComponent } from '../course-team-chips/course-team-chips.component';

interface StatusConfig {
  /** i18n key of the status label. */
  label: string;
  tone: 'success' | 'gold' | 'neutral';
  icon: 'check' | 'clock' | 'folder';
}

const STATUS_CONFIGS: Record<CohortStatus, StatusConfig> = {
  ACTIVE: {
    label: 'courses.status.ACTIVE',
    tone: 'success',
    icon: 'check',
  },
  DRAFT: {
    label: 'courses.status.DRAFT',
    tone: 'gold',
    icon: 'clock',
  },
  ARCHIVED: {
    label: 'courses.status.ARCHIVED',
    tone: 'neutral',
    icon: 'folder',
  },
};

/**
 * Presentational header component for the professor and student cohort layout.
 * Shows cohort metadata, lifecycle status, the teaching team and the
 * student gamification HUD. Occasional administrative actions (assign professors,
 * manage the storefront, and course configuration) live behind the "Manage course" menu so the
 * header stays a compact identity block.
 */
@Component({
  selector: 'app-cohort-professor-header',
  standalone: true,
  imports: [
    GenericBadge,
    GenericButton,
    GenericDropdown,
    GenericIcon,
    CohortStudentPanelComponent,
    CourseTeamChipsComponent,
    HelpHintComponent,
    TPipe,
  ],
  templateUrl: './cohort-professor-header.component.html',
  styleUrl: './cohort-professor-header.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    '[class.compact]': 'compact()',
    '[style.background]': 'headerBackground()',
    '[style.border-bottom-color]': 'headerBorder()',
  },
})
export class CohortProfessorHeaderComponent {
  readonly cohort = input.required<CourseCohortDetail>();
  readonly currentUser = input<CurrentUserIdentity | null>(null);
  readonly studentStats = input<StudentCourseStats | null>(null);
  readonly canWrite = input<boolean>(true);
  readonly isStudent = input<boolean>(false);
  readonly isGestor = input<boolean>(false);
  readonly isArchived = input<boolean>(false);
  readonly roleLabel = input<string>('');
  /** The cohort has a Git organization, so the student panel offers the practical environment. */
  readonly hasGitOrganization = input<boolean>(false);
  /** Whether the question bank is on screen: its button would only open the same page. */
  readonly questionBankOpen = input<boolean>(false);
  /** #204: the host resolves the bank capability, independently of practical authoring. */
  readonly canOpenQuestionBank = input<boolean>(false);
  /** The small form: the name, its colour and badges only, for a tab that needs the room. */
  readonly compact = input<boolean>(false);

  /** Asks the host to open the professor assignment modal. */
  readonly assignProfessors = output<void>();
  /** Asks the host to navigate to the course settings screen. */
  readonly openSettings = output<void>();
  /** Asks the host to navigate to the course groups screen. */
  readonly openGroups = output<void>();
  /** Asks the host to navigate to the course parameters screen. */
  readonly openParameters = output<void>();
  /** Asks the host to navigate to the question bank of the course (HU111). */
  readonly openQuestionBank = output<void>();
  /** Asks the host to open the course in Adventure Mode (the 3D roadmap). */
  readonly openRoadmap = output<void>();

  readonly teamExpanded = signal(false);

  /** Help of the course status, beside the course name. */
  protected readonly help = COURSES_HELP_TOPICS;

  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly vision = inject(VisionService);

  readonly settings = computed(() => readCohortSettings(this.cohort().settings));
  readonly courseColor = computed(() => {
    const color = this.settings().color?.trim();
    if (!color) return null;
    return this.vision.mode() === 'colorblind' ? colorBlindSafe(color) : color;
  });
  readonly headerBackground = computed(() => {
    const color = this.courseColor();
    if (!color) return null;
    return `color-mix(in srgb, ${color} 16%, var(--tpi-surface))`;
  });
  readonly headerBorder = computed(() => {
    const color = this.courseColor();
    if (!color) return null;
    return `color-mix(in srgb, ${color} 30%, var(--tpi-border))`;
  });
  readonly displayName = computed(() => cohortDisplayName(this.cohort()));
  readonly longDescription = computed<string>(() => {
    const fromSettings = this.settings().longDescription.trim();
    if (fromSettings) return fromSettings;
    const fromCohort = this.cohort().longDescription?.trim();
    if (fromCohort) return fromCohort;
    const fromSettingsDesc = this.settings().description.trim();
    if (fromSettingsDesc) return fromSettingsDesc;
    const fromBaseLong = this.cohort().courseBaseLongDescription?.trim();
    if (fromBaseLong) return fromBaseLong;
    const fromBaseShort = this.cohort().courseBaseShortDescription?.trim();
    if (fromBaseShort) return fromBaseShort;
    const fromCohortShort = this.cohort().shortDescription?.trim();
    if (fromCohortShort) return fromCohortShort;
    return '';
  });

  readonly statusInfo = computed<StatusConfig>(() => {
    return STATUS_CONFIGS[this.cohort().status] ?? STATUS_CONFIGS.ACTIVE;
  });

  readonly formattedStartDate = computed<string>(() => {
    return this.formatDate(this.cohort().startDate);
  });

  readonly formattedEndDate = computed<string>(() => {
    return this.formatDate(this.cohort().endDate);
  });

  readonly modalityLabel = computed(() => {
    this.i18n.lang();
    const mod = (this.settings().modality ?? '').toUpperCase();
    if (mod === 'VIRTUAL') return this.i18n.t('courses.modality.VIRTUAL');
    if (mod === 'PRESENTIAL' || mod === 'PRESENCIAL')
      return this.i18n.t('courses.modality.PRESENTIAL');
    if (mod === 'HYBRID' || mod === 'HIBRIDA') return this.i18n.t('courses.modality.HYBRID');
    return this.settings().modality ?? '';
  });

  readonly tutorsList = computed<readonly CohortTutorInfo[]>(() => {
    return extractTutorsList(this.cohort().settings, this.currentUser());
  });

  /** Single-line team summary: lead teacher plus how many more there are. */
  readonly teamSummary = computed<string>(() => {
    this.i18n.lang();
    const members = this.tutorsList();
    if (members.length === 0) return '';
    const lead = members[0];
    const extra = members.length - 1;
    const leadLabel = lead.isCurrentUser
      ? `${lead.name} ${this.i18n.t('courses.card.you')}`
      : lead.name;
    if (extra <= 0) {
      return this.i18n.t('courses.header.teamSummaryOnly', { lead: leadLabel });
    }
    return this.i18n.t('courses.header.teamSummary', { lead: leadLabel, count: extra });
  });

  /** Administrative actions and course configuration grouped behind the "Manage course" menu. */
  readonly adminItems = computed<GenericMenuItem[]>(() => {
    this.i18n.lang();
    const items: GenericMenuItem[] = [];
    if (this.isGestor() && !this.isArchived()) {
      items.push({ id: 'assign-professors', label: this.i18n.t('courses.header.assign') });
    }
    if (!this.isStudent()) {
      items.push({ id: 'settings', label: this.i18n.t('courses.nav.settings') });
      items.push({ id: 'groups', label: this.i18n.t('courses.nav.groups') });
      items.push({ id: 'parameters', label: this.i18n.t('courses.nav.parameters') });
      // The question bank is not here: it is a daily tool, so it has its own header button.
    }
    return items;
  });

  readonly showAdminMenu = computed(() => this.adminItems().length > 0);

  toggleTeam(): void {
    this.teamExpanded.update(expanded => !expanded);
  }

  onAdminAction(item: GenericMenuItem): void {
    if (item.id === 'assign-professors') {
      this.assignProfessors.emit();
      return;
    }
    if (item.id === 'settings') {
      this.openSettings.emit();
      return;
    }
    if (item.id === 'groups') {
      this.openGroups.emit();
      return;
    }
    if (item.id === 'parameters') {
      this.openParameters.emit();
    }
  }

  private formatDate(dateStr: string): string {
    if (!dateStr) return '—';
    return this.regionalFormat.date(dateStr, 'UTC') || dateStr;
  }
}
