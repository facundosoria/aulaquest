import { computed, inject, Injectable, signal } from '@angular/core';

import { AuthService } from '../../../../core/auth/auth.service';

/**
 * View a roadmap page is rendered for: the builder or the student map. It is not a platform role
 * (`PROFESSOR`, `GESTOR`, `ADMIN`, `STUDENT` in `core/models/auth.model`): those are read once,
 * in {@link RoadmapRoleService}, and mapped to one of these two views.
 */
export type RoadmapView = 'TEACHER' | 'STUDENT';

/**
 * Role the roadmap pages are rendered for.
 *
 * The real role comes from the session (`AuthService`). No screen switches it anymore (the
 * student/teacher toggle of the first MVP is gone); `enterAs` stays as an in-memory override for
 * tests. It is never persisted nor an authorization decision: the back end decides that.
 */
@Injectable({ providedIn: 'root' })
export class RoadmapRoleService {
  private readonly auth = inject(AuthService);
  private readonly previewRole = signal<RoadmapView | null>(null);

  /** Role of the session, mapped to the two views of the roadmap. */
  private readonly sessionRole = computed<RoadmapView>(() => {
    const role = this.auth.roles();
    return role === 'teacher' || role === 'admin' || role === 'gestor' ? 'TEACHER' : 'STUDENT';
  });

  /** Only teachers and admins can switch between the teacher and the student view. */
  readonly canSwitch = computed(() => this.sessionRole() === 'TEACHER');

  /** A preview never keeps the teacher view after the authenticated session loses that role. */
  readonly role = computed<RoadmapView>(() =>
    this.canSwitch() ? (this.previewRole() ?? this.sessionRole()) : 'STUDENT',
  );

  /** Switches the view. A student session cannot leave the student view. */
  enterAs(role: RoadmapView): void {
    if (role === 'TEACHER' && !this.canSwitch()) return;
    this.previewRole.set(role);
  }
}
