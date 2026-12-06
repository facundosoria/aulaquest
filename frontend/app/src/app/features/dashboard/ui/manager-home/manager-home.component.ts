import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { forkJoin } from 'rxjs';
import { Router, RouterLink } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCard,
  GenericDashboard,
  GenericEmptyState,
  GenericListItem,
  GenericSkeleton,
  GenericStat,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { AuthService } from '../../../../core/auth/auth.service';
import { TPipe } from '../../../../core/i18n';
import { AdminUsersService } from '../../../admin/data-access/admin-users.service';
import { CohortCardComponent } from '../../../courses/ui/cohort-card/cohort-card.component';
import { DashboardService } from '../../data-access/dashboard.service';

/** Pending access requests listed on the home; the rest live in /admin/whitelist. */
const PENDING_REQUESTS_PREVIEW = 3;

/** GESTOR's existing Backoffice home, now with the operational reads that role may access. */
@Component({
  selector: 'app-manager-home',
  standalone: true,
  imports: [
    RouterLink,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCard,
    GenericDashboard,
    GenericEmptyState,
    GenericListItem,
    GenericSkeleton,
    GenericStat,
    GenericTitle,
    CohortCardComponent,
    TPipe,
  ],
  template: `
    <generic-dashboard>
      <generic-stat
        icon="users"
        [label]="'homeSummary.manager.pendingAccess' | t"
        [value]="requests.isLoading() || requests.error() ? '—' : pendingRequestsTotal()"
      />
      <generic-stat
        icon="clock"
        [label]="'homeSummary.manager.pendingAccounts' | t"
        [value]="accountsLoading() || accountsFailed() ? '—' : (pendingAccounts() ?? '—')"
      />
      <generic-stat
        icon="book"
        [label]="'homeSummary.manager.activeCourses' | t"
        [value]="
          cohorts.isLoading() || cohorts.error()
            ? '—'
            : cohorts.hasValue()
              ? cohorts.value().totalElements
              : 0
        "
      />
    </generic-dashboard>
    <div class="manager-grid">
      <generic-card padding="md">
        <section aria-labelledby="access-heading" [attr.aria-busy]="requests.isLoading()">
          <div class="panel-head">
            <generic-title [level]="2" id="access-heading">
              {{ 'homeSummary.manager.accessTitle' | t }}
            </generic-title>
            <a genericButton variant="ghost" size="sm" routerLink="/admin/whitelist">
              {{ 'homeSummary.manager.viewWhitelist' | t }}
            </a>
          </div>
          @if (requests.isLoading()) {
            <generic-skeleton variant="text" [lines]="3" />
          } @else if (requests.error()) {
            <generic-empty-state [description]="'homeSummary.loadError' | t" />
            <generic-button variant="ghost" size="sm" (click)="requests.reload()">
              {{ 'homeSummary.retry' | t }}
            </generic-button>
          } @else if (pendingRequests().length === 0) {
            <generic-empty-state [description]="'homeSummary.manager.noRequests' | t" />
          } @else {
            <ul class="rows">
              @for (request of pendingRequests(); track request.id) {
                <li>
                  <generic-list-item
                    [title]="request.email"
                    [meta]="'homeSummary.manager.accessRequest' | t"
                    link="/admin/whitelist"
                  >
                    <generic-badge trailing tone="gold" size="sm">
                      {{ 'homeSummary.manager.pending' | t }}
                    </generic-badge>
                  </generic-list-item>
                </li>
              }
            </ul>
          }
        </section>
      </generic-card>
      <div class="stack">
        <generic-card padding="md">
          <section aria-labelledby="accounts-heading" [attr.aria-busy]="accountsLoading()">
            <div class="panel-head">
              <generic-title [level]="2" id="accounts-heading">
                {{ 'homeSummary.manager.accountsTitle' | t }}
              </generic-title>
              <a genericButton variant="ghost" size="sm" routerLink="/admin/users">
                {{ 'homeSummary.manager.viewUsers' | t }}
              </a>
            </div>
            @if (accountsLoading()) {
              <generic-skeleton variant="text" [lines]="2" />
            } @else if (accountsFailed()) {
              <generic-empty-state [description]="'homeSummary.loadError' | t" />
              <generic-button variant="ghost" size="sm" (click)="reloadAccounts()">
                {{ 'homeSummary.retry' | t }}
              </generic-button>
            } @else {
              <ul class="rows">
                <li>
                  <generic-list-item
                    [title]="'homeSummary.manager.pendingEmail' | t"
                    [link]="['/admin/users']"
                  >
                    <generic-badge trailing tone="gold" size="sm">
                      {{ pendingEmail() ?? '—' }}
                    </generic-badge>
                  </generic-list-item>
                </li>
                <li>
                  <generic-list-item
                    [title]="'homeSummary.manager.pendingCourse' | t"
                    [link]="['/admin/users']"
                  >
                    <generic-badge trailing tone="gold" size="sm">
                      {{ pendingCourse() ?? '—' }}
                    </generic-badge>
                  </generic-list-item>
                </li>
              </ul>
            }
          </section>
        </generic-card>
        <generic-card padding="md">
          <section aria-labelledby="managed-courses-heading" [attr.aria-busy]="cohorts.isLoading()">
            <div class="panel-head">
              <generic-title [level]="2" id="managed-courses-heading">
                {{ 'homeSummary.manager.coursesTitle' | t }}
              </generic-title>
              <a genericButton variant="ghost" size="sm" routerLink="/courses">
                {{ 'dashboard.viewCourses' | t }}
              </a>
            </div>
            @if (cohorts.isLoading()) {
              <generic-skeleton variant="text" [lines]="2" />
            } @else if (cohorts.error()) {
              <generic-empty-state [description]="'homeSummary.loadError' | t" />
              <generic-button variant="ghost" size="sm" (click)="cohorts.reload()">
                {{ 'homeSummary.retry' | t }}
              </generic-button>
            } @else if (activeCourses().length === 0) {
              <generic-empty-state [description]="'homeSummary.manager.noCourses' | t" />
            } @else {
              <div class="course-cards">
                @for (course of activeCourses().slice(0, 2); track course.id) {
                  <app-cohort-card
                    [cohort]="course"
                    [currentUser]="currentUser()"
                    view="summary"
                    (viewCohort)="openCourse($event.id)"
                  />
                }
              </div>
            }
          </section>
        </generic-card>
      </div>
    </div>
  `,
  styleUrl: './manager-home.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ManagerHomeComponent {
  private readonly admin = inject(AdminUsersService);
  private readonly router = inject(Router);
  protected readonly currentUser = inject(AuthService).currentUser;
  // Both counts load, fail and reload together. The card shows its own dash and retry when they fail,
  // so the interceptor must not toast it too.
  private readonly accountCounts = rxResource({
    stream: () =>
      forkJoin({
        email: this.admin.countUsersByStatus('PENDING_EMAIL', { quiet: true }),
        course: this.admin.countUsersByStatus('PENDING_COURSE', { quiet: true }),
      }),
  });
  /**
   * The newest pending requests, enough for the preview; the page total counts the whole pending
   * queue, so the home never downloads every request just to count them. Quiet, like the counts:
   * the card shows its own error and retry.
   */
  protected readonly requests = rxResource({
    stream: () =>
      this.admin.listWhitelistRequestsPage({
        status: 'PENDING',
        size: PENDING_REQUESTS_PREVIEW,
        quiet: true,
      }),
  });
  protected readonly cohorts = inject(DashboardService).activeCohorts(() => true);
  protected readonly pendingRequests = computed(() =>
    this.requests.hasValue() ? this.requests.value().content : [],
  );
  protected readonly pendingRequestsTotal = computed(() =>
    this.requests.hasValue() ? this.requests.value().totalElements : 0,
  );
  /** The counts once both arrived, or `null`: a missing count is never shown as zero or summed. */
  private readonly counts = computed(() =>
    this.accountCounts.hasValue() ? this.accountCounts.value() : null,
  );
  protected readonly pendingEmail = computed(() => this.counts()?.email ?? null);
  protected readonly pendingCourse = computed(() => this.counts()?.course ?? null);
  protected readonly pendingAccounts = computed(() => {
    const counts = this.counts();
    return counts ? counts.email + counts.course : null;
  });
  protected readonly accountsLoading = computed(() => this.accountCounts.isLoading());
  protected readonly accountsFailed = computed(() => !!this.accountCounts.error());
  protected readonly activeCourses = computed(() =>
    this.cohorts.hasValue() ? this.cohorts.value().content : [],
  );

  protected reloadAccounts(): void {
    this.accountCounts.reload();
  }

  protected openCourse(cohortId: string): void {
    void this.router.navigate(['/courses', cohortId]);
  }
}
