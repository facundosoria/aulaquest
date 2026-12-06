import { HttpErrorResponse } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, NavigationEnd, Router, RouterOutlet } from '@angular/router';
import { Observable, Subscription, forkJoin, of } from 'rxjs';
import { catchError, filter, map, startWith, switchMap } from 'rxjs/operators';

import { GenericButton, GenericCallout, GenericSpinner } from '@2026-p4-fe/ui';

import { AuthService } from '../../../../core/auth/auth.service';
import { errorStatus, HttpGenericService, skipErrorToast } from '../../../../core/http';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { LoggerService } from '../../../../core/logger/logger.service';
import { ToastService } from '../../../../core/services/toast.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { AdminUsersService } from '../../../admin/data-access/admin-users.service';
import type { CohortParticipantPageResponse } from '../../../courses/data-access/cohort-groups.models';
import { CoursesService } from '../../../courses/data-access/courses.service';
import { ChatPeopleDirectory, courseAccent } from '../../data-access/chat-people-directory';
import type { DirectoryPerson } from '../../data-access/chat.models';
import { ChatService } from '../../data-access/chat.service';
import { CourseChannelPageComponent } from '../course-channel-page/course-channel-page.component';
import type { CourseChatPerson, RosterPerson } from '../../data-access/course-people.logic';
import {
  chatRole,
  courseChatPeople,
  courseSnapshot,
  openPeopleRequest,
  rosterPerson,
} from '../../data-access/course-people.logic';

/** One course the signed-in person can open from the rail. */
interface DeskCourse {
  readonly id: string;
  readonly name: string;
  readonly accent: string;
  readonly roster: readonly RosterPerson[];
  readonly people: readonly CourseChatPerson[];
}

/**
 * Chat shell: people on the left, the open room on the right.
 */
@Component({
  selector: 'app-chat-desk',
  standalone: true,
  imports: [
    RouterOutlet,
    GenericButton,
    GenericCallout,
    GenericSpinner,
    CourseChannelPageComponent,
    TPipe,
  ],
  template: `
    <div class="desk">
      <aside class="rail" [attr.aria-label]="'chat.desk.railLabel' | t">
        <header class="rail__header">
          <h2 class="rail__title">{{ 'chat.desk.title' | t }}</h2>
        </header>

        @if (loading()) {
          <generic-spinner [label]="'chat.desk.loadingPeople' | t" />
        } @else {
          <section class="rail__course">
            <h3 class="rail__course-name">{{ 'chat.desk.myCourses' | t }}</h3>
            @for (course of courses(); track course.id) {
              <generic-button
                [variant]="selectedCourse()?.id === course.id ? 'primary' : 'secondary'"
                size="sm"
                type="button"
                (click)="selectCourse(course)"
              >
                {{ course.name }}
              </generic-button>
            }
          </section>

          @if (selectedCourse(); as course) {
            <section class="rail__course">
              <h3 class="rail__course-name">
                <span class="rail__swatch" [style.background]="course.accent"></span>
                {{ course.name }}
              </h3>
              <generic-button variant="primary" size="sm" type="button" (click)="openRoom(course)">
                {{ 'chat.desk.groupRoom' | t }}
              </generic-button>
              @for (person of teachersOf(course); track person.userId) {
                <generic-button
                  variant="secondary"
                  size="sm"
                  type="button"
                  (click)="openPerson(course, person)"
                >
                  {{ 'chat.desk.teacherOf' | t: { name: person.name } }}
                </generic-button>
              }
              @for (person of studentsOf(course); track person.userId) {
                <generic-button
                  variant="secondary"
                  size="sm"
                  type="button"
                  (click)="openPerson(course, person)"
                >
                  {{ 'chat.desk.studentOf' | t: { name: person.name } }}
                </generic-button>
              }
            </section>
          } @else if (courses().length === 0) {
            <p class="rail__empty">{{ 'chat.desk.noCourses' | t }}</p>
          } @else {
            <p class="rail__empty">{{ 'chat.desk.pickCourse' | t }}</p>
          }

          @if (isProfessor() || isAdmin()) {
            <section class="rail__course">
              <h3 class="rail__course-name">{{ 'chat.desk.administration' | t }}</h3>
              @if (adminDirectoryLoading()) {
                <div class="rail__admin-loading">
                  <generic-spinner label="{{ 'chat.desk.adminsLoading' | t }}" />
                </div>
              } @else if (adminDirectoryFailed()) {
                <generic-callout tone="danger" [title]="'chat.desk.adminsLoadErrorTitle' | t">
                  <p>{{ 'chat.desk.adminsLoadErrorBody' | t }}</p>
                  <generic-button variant="ghost" size="sm" type="button" (click)="reloadAdmins()">
                    {{ 'common.actions.retry' | t }}
                  </generic-button>
                </generic-callout>
              } @else if (admins().length === 0) {
                <p class="rail__empty">{{ 'chat.desk.noAdmins' | t }}</p>
              } @else {
                @for (person of admins(); track person.userId) {
                  <generic-button
                    variant="secondary"
                    size="sm"
                    type="button"
                    (click)="openAdmin(person)"
                  >
                    {{ 'chat.desk.adminOf' | t: { name: person.name } }}
                  </generic-button>
                }
              }
            </section>
          }
        }

        @if (loadError()) {
          <p class="rail__empty">{{ loadError() }}</p>
          <generic-button variant="ghost" size="sm" type="button" (click)="reload()">
            {{ 'common.actions.retry' | t }}
          </generic-button>
        }
      </aside>

      <section class="stage">
        @if (cohortParam(); as courseId) {
          <app-course-channel-page [courseId]="courseId" />
        } @else {
          <router-outlet />
        }
      </section>
    </div>
  `,
  styles: `
    :host {
      display: block;
      min-height: calc(100vh - 4.5rem);
      background: var(--bg-app, var(--tpi-bg));
      color: var(--text-primary, var(--tpi-text));
      font-family: var(--font-ui, var(--tpi-font-family, inherit));
    }

    .desk {
      display: grid;
      grid-template-columns: minmax(16rem, 20rem) minmax(0, 1fr);
      gap: 0.75rem;
      min-height: calc(100vh - 4.5rem);
      padding: 0.75rem;
    }

    .rail,
    .stage {
      min-width: 0;
      border: 1px solid var(--border-subtle, var(--tpi-border));
      border-radius: var(--tpi-radius-lg, 12px);
      background: var(--bg-surface, var(--tpi-surface));
      color: var(--text-primary, var(--tpi-text));
      box-shadow: 0 10px 28px rgb(0 0 0 / 12%);
    }

    .rail {
      display: flex;
      flex-direction: column;
      gap: 0.75rem;
      max-height: calc(100vh - 6rem);
      overflow: auto;
      padding: 1rem;
    }

    .rail generic-button {
      display: block;
      width: 100%;
    }

    .stage {
      display: flex;
      flex-direction: column;
      overflow: auto;
    }

    .stage > :not(router-outlet) {
      display: flex;
      flex: 1 1 auto;
      flex-direction: column;
      min-height: 0;
    }

    .rail__title,
    .rail__course-name,
    .rail__empty {
      margin: 0;
    }

    .rail__title {
      color: var(--text-primary, var(--tpi-text));
      font-size: 1.4rem;
    }

    .rail__course {
      display: grid;
      gap: 0.4rem;
    }

    .rail__admin-loading {
      display: flex;
      justify-content: center;
      padding: 0.5rem 0;
    }

    .rail__course-name {
      display: flex;
      align-items: center;
      gap: 0.45rem;
      color: var(--text-primary, var(--tpi-text));
      font-size: 0.95rem;
    }

    .rail__swatch {
      width: 0.7rem;
      height: 0.7rem;
      border-radius: 999px;
      box-shadow: 0 0 10px currentColor;
    }

    .rail__empty {
      color: var(--text-muted, var(--tpi-text-secondary));
      font-size: 0.85rem;
    }

    @media (max-width: 60rem) {
      .desk {
        grid-template-columns: 1fr;
      }

      .rail {
        max-height: 22rem;
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChatDeskComponent {
  private readonly coursesApi = inject(CoursesService);
  private readonly http = inject(HttpGenericService);
  private readonly users = inject(AdminUsersService);
  private readonly chat = inject(ChatService);
  private readonly auth = inject(AuthService);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly directory = inject(ChatPeopleDirectory);
  private readonly logger = inject(LoggerService);
  private readonly destroyRef = inject(DestroyRef);

  readonly path = toSignal(
    this.router.events.pipe(
      filter((event): event is NavigationEnd => event instanceof NavigationEnd),
      map(event => event.urlAfterRedirects),
      startWith(this.router.url),
    ),
    { initialValue: this.router.url },
  );
  readonly cohortParam = toSignal(this.route.paramMap.pipe(map(params => params.get('cohortId'))), {
    initialValue: this.route.snapshot.paramMap.get('cohortId'),
  });
  private readonly pickedCourseId = signal<string | null>(null);
  private readonly directId = computed(() => {
    const match = /\/chat\/direct\/([0-9a-f-]{36})/i.exec(this.path());
    return match?.[1];
  });
  private readonly directAccess = this.chat.access(() => this.directId());

  readonly courses = signal<readonly DeskCourse[]>([]);
  readonly admins = signal<readonly CourseChatPerson[]>([]);
  /** The admin list failed, so an empty list must not read as "there are no admins". */
  readonly adminDirectoryFailed = signal(false);
  /** The admin directory is loading (first read or after a retry). */
  readonly adminDirectoryLoading = signal(true);
  readonly loading = signal(true);
  readonly loadError = signal<string | null>(null);
  private readonly reloadNonce = signal(0);

  readonly roles = computed(() => this.tokenStore.roles());
  readonly isProfessor = computed(() => this.roles().includes('PROFESSOR'));
  readonly isAdmin = computed(() => this.roles().includes('ADMIN'));
  readonly urlCourseId = computed(() => {
    const match = /\/courses\/([0-9a-f-]{36})/i.exec(this.path());
    return match?.[1] ?? null;
  });
  readonly selectedCourse = computed(() => {
    const onlyCourse = this.courses().length === 1 ? this.courses()[0].id : null;
    const id =
      this.pickedCourseId() ??
      this.urlCourseId() ??
      this.directAccess.value()?.courseId ??
      onlyCourse;
    return this.courses().find(course => course.id === id) ?? null;
  });

  constructor() {
    effect(onCleanup => {
      this.reloadNonce();
      const actor = this.actor();
      if (!actor) {
        this.loading.set(false);
        return;
      }
      this.loading.set(true);
      this.loadError.set(null);
      this.adminDirectoryFailed.set(false);
      if (this.isProfessor() || this.isAdmin()) {
        this.adminDirectoryLoading.set(true);
      }
      // The desk says a failed read of the courses itself (loadError).
      const coursesSub = this.coursesApi
        .getMyCohorts('ACTIVE', undefined, { quiet: true })
        .pipe(
          switchMap(cohorts => {
            if (cohorts.length === 0) return of([] as DeskCourse[]);
            return forkJoin(
              cohorts.map(cohort => this.loadCourse(actor, cohort.id, cohort.courseBaseName)),
            );
          }),
          takeUntilDestroyed(this.destroyRef),
        )
        .subscribe({
          next: rows => {
            this.courses.set(rows);
            this.loading.set(false);
          },
          error: (error: unknown) => {
            this.loadError.set(this.i18n.t('chat.desk.coursesError'));
            this.loading.set(false);
            this.logger.error('Failed to read courses for chat rail', error);
          },
        });
      const adminSub =
        this.isProfessor() || this.isAdmin()
          ? this.users
              .listUsers({ quiet: true })
              .pipe(takeUntilDestroyed(this.destroyRef))
              .subscribe({
                next: rows => {
                  const admins = rows
                    .filter(user => user.role === 'ADMIN' && user.id !== actor.id)
                    .map(user => ({
                      userId: user.id,
                      name:
                        `${user.firstNames} ${user.lastNames}`.trim() ||
                        this.i18n.t('chat.desk.administration'),
                      legajo: user.legajo ?? null,
                      role: 'ADMIN' as const,
                      kind: 'ADMIN_DIRECT' as const,
                      access: 'OPEN' as const,
                    }));
                  this.directory.remember(admins);
                  this.admins.set(admins);
                  this.adminDirectoryLoading.set(false);
                },
                error: (error: unknown) => {
                  this.admins.set([]);
                  const isForbidden = errorStatus(error) === 403;
                  this.adminDirectoryFailed.set(!isForbidden);
                  this.adminDirectoryLoading.set(false);
                  if (!isForbidden) {
                    this.logger.error('Admin directory read failed', error);
                  }
                },
              })
          : null;
      onCleanup(() => {
        coursesSub.unsubscribe();
        adminSub?.unsubscribe();
      });
    });
  }

  studentsOf(course: DeskCourse): readonly CourseChatPerson[] {
    return course.people.filter(person => person.role === 'STUDENT');
  }

  teachersOf(course: DeskCourse): readonly CourseChatPerson[] {
    return course.people.filter(person => person.role === 'PROFESSOR');
  }

  selectCourse(course: DeskCourse): void {
    this.pickedCourseId.set(course.id);
    const url = this.path();
    if (url.includes('/chat/courses/')) {
      void this.router.navigate(['/chat/courses', course.id]);
      return;
    }
    if (/\/courses\/[0-9a-f-]{36}\/chat/i.test(url)) {
      void this.router.navigate(['/courses', course.id, 'chat']);
    }
  }

  openRoom(course: DeskCourse): void {
    this.pickedCourseId.set(course.id);
    void this.router.navigate(['/chat/courses', course.id]);
  }

  openPerson(course: DeskCourse, person: CourseChatPerson): void {
    const actor = this.actor();
    if (!actor) return;
    const snapshot = courseSnapshot(course.id, 'ACTIVE', course.roster, actor);
    this.open(openPeopleRequest(actor, person, snapshot, null));
  }

  openAdmin(person: CourseChatPerson): void {
    const actor = this.actor();
    if (!actor) return;
    this.open(openPeopleRequest(actor, person, null, 'Consulta de la cursada'));
  }

  reloadAdmins(): void {
    this.adminDirectoryLoading.set(true);
    this.adminDirectoryFailed.set(false);
    this.fetchAdmins();
  }

  private fetchAdmins(): Subscription | null {
    return this.users
      .listUsers({ quiet: true })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: rows => {
          const admins = rows
            .filter(user => user.role === 'ADMIN' && user.id !== this.actor()?.id)
            .map(user => ({
              userId: user.id,
              name:
                `${user.firstNames} ${user.lastNames}`.trim() ||
                this.i18n.t('chat.desk.administration'),
              legajo: user.legajo ?? null,
              role: 'ADMIN' as const,
              kind: 'ADMIN_DIRECT' as const,
              access: 'OPEN' as const,
            }));
          this.directory.remember(admins);
          this.admins.set(admins);
          this.adminDirectoryLoading.set(false);
        },
        error: (error: unknown) => {
          this.admins.set([]);
          const isForbidden = errorStatus(error) === 403;
          this.adminDirectoryFailed.set(!isForbidden);
          this.adminDirectoryLoading.set(false);
          if (!isForbidden) {
            this.logger.error('Admin directory read failed', error);
          }
        },
      });
  }

  reload(): void {
    this.reloadNonce.update(value => value + 1);
  }

  private loadCourse(
    actor: DirectoryPerson,
    courseId: string,
    name: string,
  ): Observable<DeskCourse & { roster: RosterPerson[]; people: CourseChatPerson[] }> {
    return forkJoin({
      students: this.participants(courseId, 'STUDENT'),
      professors: this.participants(courseId, 'PROFESSOR'),
    }).pipe(
      map(({ students, professors }) => {
        const roster = [...(students.content ?? []), ...(professors.content ?? [])]
          .map(row => rosterPerson(row))
          .filter((row): row is RosterPerson => row !== null);
        this.directory.remember(roster);
        return {
          id: courseId,
          name: name || 'Curso',
          accent: courseAccent(courseId),
          roster,
          people: courseChatPeople(actor, roster, [], ''),
        };
      }),
      catchError(() =>
        of({
          id: courseId,
          name: name || 'Curso',
          accent: courseAccent(courseId),
          roster: [],
          people: [],
        }),
      ),
    );
  }

  private participants(
    courseId: string,
    role: 'STUDENT' | 'PROFESSOR',
  ): Observable<CohortParticipantPageResponse | { content: [] }> {
    return this.http
      .get<CohortParticipantPageResponse>(
        `/course/course-cohorts/${encodeURIComponent(courseId)}/participants?role=${role}&page=0&size=100`,
        // A failure leaves the directory without that role (catchError below): no toast.
        { context: skipErrorToast() },
      )
      .pipe(catchError(() => of({ content: [] })));
  }

  private open(request: ReturnType<typeof openPeopleRequest>): void {
    this.chat
      .openConversation(request)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: conversation => {
          void this.router.navigate(['/chat/direct', conversation.id]);
        },
        error: (error: unknown) => {
          if (error instanceof HttpErrorResponse && error.status === 403) {
            this.toast.error(this.i18n.t('chat.desk.notEnabled'));
            return;
          }
          this.toast.error(this.i18n.t('chat.desk.openError'));
        },
      });
  }

  private actor(): DirectoryPerson | null {
    const id = this.auth.currentUser()?.id ?? this.tokenStore.userId();
    const role = this.tokenStore.roles()[0];
    if (!id || !role) return null;
    return { id, role: chatRole(role) };
  }
}
