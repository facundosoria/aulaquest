import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';

import { GenericEmptyState, GenericSkeleton, GenericTitle } from '@2026-p4-fe/ui';

import { AuthService } from '../../../../core/auth/auth.service';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { primaryRole } from '../../../../core/layout/navigation/navigation';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import {
  DashboardService,
  PROFESSOR_COURSES_SIZE,
  RECENT_COURSES_SIZE,
} from '../../data-access/dashboard.service';
import { ProfessorHomeComponent } from '../../ui/professor-home/professor-home.component';
import { StudentHomeComponent } from '../../ui/student-home/student-home.component';

/** Role-specific home inside the application's existing rail, topbar and theme. */
@Component({
  selector: 'app-dashboard-page',
  standalone: true,
  imports: [
    ErrorStateComponent,
    GenericEmptyState,
    GenericSkeleton,
    GenericTitle,
    ProfessorHomeComponent,
    StudentHomeComponent,
    TPipe,
  ],
  template: `
    <div class="home">
      @if (role() !== 'STUDENT' && role() !== 'PROFESSOR') {
        <header class="home-head">
          <div class="home-titles">
            <generic-title [level]="1">{{ greeting() }}</generic-title>
          </div>
        </header>
      }

      @if (cohortsResource.isLoading()) {
        <div class="loading" [attr.aria-busy]="true">
          <generic-skeleton variant="card" />
          <generic-skeleton variant="card" />
        </div>
      } @else if (cohortsResource.error()) {
        <!-- The whole home depends on the courses: nothing else is left to show. -->
        <app-error-state
          [title]="'dashboard.loadErrorTitle' | t"
          [description]="'dashboard.loadErrorHint' | t"
          [retryLabel]="'dashboard.retry' | t"
          (retry)="cohortsResource.reload()"
        />
      } @else if (role() === 'STUDENT') {
        <app-student-home [cohorts]="cohortsResource.value()?.content ?? []" />
      } @else if (role() === 'PROFESSOR') {
        <app-professor-home
          [cohorts]="cohortsResource.value()?.content ?? []"
          [totalCourses]="cohortsResource.value()?.totalElements ?? 0"
        />
      } @else {
        <generic-empty-state
          [title]="'dashboard.emptyTitle' | t"
          [description]="'dashboard.emptyDescription' | t"
        />
      }
    </div>
  `,
  styleUrl: './dashboard-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DashboardPageComponent {
  private readonly auth = inject(AuthService);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly i18n = inject(I18nPort);
  readonly role = computed(() => primaryRole(this.tokenStore.roles()));
  readonly cohortsResource = inject(DashboardService).activeCohorts(
    () => this.role() === 'STUDENT' || this.role() === 'PROFESSOR',
    // The student home shows a card for each course; the professor one picks the courses it reads.
    () => (this.role() === 'PROFESSOR' ? PROFESSOR_COURSES_SIZE : RECENT_COURSES_SIZE),
  );

  readonly greeting = computed(() => {
    this.i18n.lang();
    const user = this.auth.currentUser();
    if (!user) return this.i18n.t('dashboard.greeting');
    return this.i18n.t('dashboard.greetingNamed', { name: `${user.firstName} ${user.lastName}` });
  });
}
