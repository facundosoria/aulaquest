import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { RouterLink } from '@angular/router';

import type { GenericCoursePillLabels } from '@2026-p4-fe/ui';
import {
  GenericButtonStyle,
  GenericCoursePill,
  GenericIcon,
  GenericItemIcon,
  GenericXpBar,
} from '@2026-p4-fe/ui';

import { RegionalFormatService } from '../../format';
import { valueOr } from '../../http';
import { I18nPort, TPipe } from '../../i18n';
import { CompactPillCoinsDirective } from '../compact-pill-coins.directive';
import { injectCurrentUrl } from '../navigation/navigation';
import {
  scopeOrganizationPath,
  stripOrganizationRoutePrefix,
} from '../../organization/organization-route.util';
import { AccountingService } from '../../../features/accounting/data-access/accounting.service';
import { CourseAccountingService } from '../../../features/accounting/data-access/course-accounting.service';
import { CohortContextFacade } from '../../../features/courses/data-access/cohort-context.facade';
import {
  cohortDisplayName,
  readCohortSettings,
} from '../../../features/courses/data-access/cohort-settings.models';
import { PracticalEnvironmentModalComponent } from '../../../features/challenges/practical-challenges/ui/practical-environment-modal/practical-environment-modal.component';
import { AgentChatBubbleService } from '../../../features/courses/ui/course-agent-chat/agent-chat-bubble.service';

/**
 * Student course pill in the global topbar: shows level, course name, lives and coins, and opens
 * a dropdown with XP progress, stats, and quick course links (Adventure Mode, badges) and, in a
 * course with a Git organization, the download of the practical environment (the IDE).
 */
@Component({
  selector: 'app-course-pill-menu',
  standalone: true,
  imports: [
    RouterLink,
    CompactPillCoinsDirective,
    GenericButtonStyle,
    GenericCoursePill,
    GenericIcon,
    GenericItemIcon,
    GenericXpBar,
    PracticalEnvironmentModalComponent,
    TPipe,
  ],
  templateUrl: './course-pill-menu.component.html',
  styleUrl: './course-pill-menu.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    '(document:click)': 'onDocumentClick($event)',
    '(document:keydown.escape)': 'closeMenu(true)',
  },
})
export class CoursePillMenuComponent {
  readonly routePrefix = input('');

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly facade = inject(CohortContextFacade);
  private readonly accounting = inject(AccountingService);
  private readonly courseAccountingService = inject(CourseAccountingService);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly i18n = inject(I18nPort);
  private readonly agentBubble = inject(AgentChatBubbleService);

  private readonly pillHost = viewChild<ElementRef<HTMLElement>>('pillHost');
  protected readonly menuOpen = signal(false);

  private readonly currentUrl = injectCurrentUrl();

  /** Active student cohort when the current route is inside that course's shell (excluding global sections like Tienda). */
  protected readonly activeCohort = computed(() => {
    const cohort = this.facade.cohort();
    if (!cohort || !this.facade.isStudent()) return null;
    const cleanUrl = stripOrganizationRoutePrefix(this.currentUrl().split(/[?#]/, 1)[0]);
    const coursePrefix = `/courses/${cohort.id}`;
    if (cleanUrl !== coursePrefix && !cleanUrl.startsWith(`${coursePrefix}/`)) return null;
    if (
      cleanUrl === `${coursePrefix}/market` ||
      cleanUrl.startsWith(`${coursePrefix}/market/`) ||
      cleanUrl === `${coursePrefix}/inventory` ||
      cleanUrl.startsWith(`${coursePrefix}/inventory/`)
    ) {
      return null;
    }
    return cohort;
  });

  private readonly courseAccounting = this.courseAccountingService.courseAccounting(
    () => this.activeCohort()?.id,
  );

  protected readonly fullCourseName = computed(() => {
    const cohort = this.activeCohort();
    return cohort ? cohortDisplayName(cohort) : '';
  });

  protected readonly courseStats = computed(() => {
    const cohort = this.activeCohort();
    if (!cohort) return null;
    const detail = this.courseAccounting.value();
    if (detail) {
      return {
        level: detail.xpUnavailable ? 1 : detail.level,
        lives: detail.lives,
        coins: detail.coins,
        currentXp: detail.xpUnavailable ? undefined : detail.currentXp,
        levelXp: detail.xpUnavailable ? undefined : detail.levelXp,
      };
    }
    const balance = valueOr(this.accounting.userAccounting, undefined)?.courses.find(
      c => c.courseId === cohort.id,
    );
    if (!balance) return null;
    return {
      level: 1,
      lives: balance.lives,
      coins: balance.coins,
      currentXp: undefined,
      levelXp: undefined,
    };
  });

  protected readonly formattedCoins = computed(() => {
    const stats = this.courseStats();
    return stats ? this.regionalFormat.number(stats.coins) : null;
  });

  protected readonly hasXp = computed(() => {
    const stats = this.courseStats();
    return stats?.currentXp !== undefined && stats.levelXp !== undefined;
  });

  /**
   * The course runs its practical challenges in the desktop IDE. A student cannot read the course
   * Git config (403), so this is the same signal the course layout uses for them.
   */
  protected readonly hasGitOrganization = computed(() => {
    const cohort = this.activeCohort();
    if (!cohort) return false;
    return (
      readCohortSettings(cohort.settings).gitOrganization !== '' || this.facade.authoringAvailable()
    );
  });

  /** The IDE download dialog; it lives outside the dropdown so closing the menu keeps it open. */
  protected readonly environmentOpen = signal(false);

  protected readonly lang = this.i18n.lang;

  /** The pill opens this course's status, not a course switcher: its accessible name says so. */
  protected readonly labels = computed((): Partial<GenericCoursePillLabels> => {
    this.i18n.lang();
    return {
      level: this.i18n.t('courseSwitcher.pill.level'),
      lives: count => this.i18n.t('courseSwitcher.pill.lives', { count }),
      coins: count => this.i18n.t('courseSwitcher.pill.coins', { count }),
      switchCourse: this.i18n.t('navbar.coursePill.openStatus'),
    };
  });

  /** The request count at construction: older requests belong to a page that is already gone. */
  private seenFocusRequests = this.agentBubble.restoreFocus();

  constructor() {
    // The student hid the agent bubble from inside the chat: the way back lives in this menu, so
    // the focus comes to the pill instead of falling to <body>.
    effect(() => {
      const requests = this.agentBubble.restoreFocus();
      if (requests === this.seenFocusRequests) return;
      this.seenFocusRequests = requests;
      untracked(() => this.pillHost()?.nativeElement.querySelector('button')?.focus());
    });
  }
  protected readonly agentAvailable = this.agentBubble.available;
  protected readonly agentHidden = this.agentBubble.hidden;

  protected toggleMenu(): void {
    this.menuOpen.update(open => !open);
  }

  protected closeMenu(restoreFocus = false): void {
    if (!this.menuOpen()) return;
    this.menuOpen.set(false);
    if (restoreFocus) {
      this.pillHost()?.nativeElement.querySelector('button')?.focus();
    }
  }

  protected onDocumentClick(event: Event): void {
    if (!this.menuOpen()) return;
    const target = event.target as Node | null;
    if (target && !this.host.nativeElement.contains(target)) {
      this.menuOpen.set(false);
    }
  }

  protected scopePath(path: string): string {
    return scopeOrganizationPath(this.routePrefix(), path);
  }

  /** Focus goes back to the pill first, so the dialog returns it there when it closes. */
  protected openEnvironment(): void {
    this.closeMenu(true);
    this.environmentOpen.set(true);
  }

  protected showAgent(): void {
    this.agentBubble.show();
    this.closeMenu();
  }
}
