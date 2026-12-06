import { computed, inject, Injectable, signal } from '@angular/core';

import { Observable, throwError } from 'rxjs';

import { AuthService } from '../../../core/auth/auth.service';
import { CohortGroupsService } from '../../courses/data-access/cohort-groups.service';
import {
  cohortParticipantEmail,
  cohortParticipantName,
} from '../../courses/data-access/cohort-groups.models';
import { CoursesService } from '../../courses/data-access/courses.service';
import { Conversation, DirectoryPerson, OpenConversationRequest } from './chat.models';
import { ChatService } from './chat.service';

/** One student the teacher may open a direct chat with. */
export interface TeacherStudent {
  readonly userId: string;
  readonly name: string;
  readonly email?: string;
}

/**
 * Bridge between Cursos and the chat module for HU3/4.
 *
 * Reads the teacher's cohorts (archived included) and their students from
 * Cursos — it never writes to that feature — and opens a direct
 * student-teacher conversation through the chat API (get-or-create).
 */
@Injectable({ providedIn: 'root' })
export class TeacherDirectFacade {
  private readonly courses = inject(CoursesService);
  private readonly cohortGroups = inject(CohortGroupsService);
  private readonly chat = inject(ChatService);
  private readonly auth = inject(AuthService);

  private readonly selectedCohortId = signal<string | null>(null);

  /** Free-text filter handed to the roster query. */
  readonly search = signal('');

  /** The teacher's cohorts, archived included. */
  readonly cohorts = this.courses.getMyCohortsResource(() => 'ALL');

  /** Students of the selected cohort, filtered by {@link search}. */
  readonly students = this.cohortGroups.listStudents(
    () => this.selectedCohortId() ?? undefined,
    () => 0,
    () => this.search(),
  );

  readonly actorId = computed(() => this.auth.currentUser()?.id ?? null);

  /** Students of the current roster page, shaped for the picker. */
  readonly studentOptions = computed<TeacherStudent[]>(() =>
    (this.students.value()?.content ?? [])
      .filter(participant => participant.userId)
      .map(participant => ({
        userId: participant.userId!,
        name: cohortParticipantName(participant),
        email: cohortParticipantEmail(participant),
      })),
  );

  selectCohort(cohortId: string | null): void {
    this.selectedCohortId.set(cohortId);
  }

  /**
   * Opens (get-or-create) the direct conversation between the signed-in teacher
   * and one student, within the context of the cohort that links them.
   */
  openDirectConversation(cohortId: string, studentId: string): Observable<Conversation> {
    const actorId = this.actorId();
    if (!actorId) {
      return throwError(() => new Error('No authenticated user'));
    }

    const actor: DirectoryPerson = { id: actorId, role: 'PROFESSOR' };
    const request: OpenConversationRequest = {
      actor,
      peer: { id: studentId, role: 'STUDENT' },
      course: {
        id: cohortId,
        phase: 'ACTIVE',
        studentIds: [studentId],
        teacherIds: [actorId],
      },
    };
    return this.chat.openConversation(request);
  }
}
