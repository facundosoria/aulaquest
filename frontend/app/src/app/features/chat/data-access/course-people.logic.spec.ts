import { describe, expect, it } from 'vitest';

import type { CohortParticipant } from '../../courses/data-access/cohort-groups.models';
import {
  chatPhase,
  chatRole,
  courseChatPeople,
  courseSnapshot,
  openPeopleRequest,
  rosterPerson,
} from './course-people.logic';

function person(
  value: Omit<CohortParticipant, 'role'> & { role?: string; legajo?: string },
): ReturnType<typeof rosterPerson> {
  return rosterPerson(value as CohortParticipant);
}

describe('course people', () => {
  it('maps platform roles and course phases onto the chat contract', () => {
    expect(chatRole('PROFESSOR')).toBe('PROFESSOR');
    expect(chatRole('TEACHER')).toBe('PROFESSOR');
    expect(chatRole('GESTOR')).toBe('GESTOR');
    expect(chatRole('ADMIN')).toBe('ADMIN');
    expect(chatPhase('ARCHIVED')).toBe('ARCHIVED');
    expect(chatPhase('ACTIVE')).toBe('ACTIVE');
  });

  it('lists the roster professors as the course teachers', () => {
    const roster = [
      person({ userId: 'me', role: 'STUDENT', firstName: 'Yo' })!,
      person({ userId: 'ana', role: 'STUDENT', firstName: 'Ana', legajo: '100' })!,
      person({ userId: 'profe', role: 'TEACHER', firstName: 'Luis' })!,
    ];

    expect(courseSnapshot('c-1', 'ACTIVE', roster).teacherIds).toEqual(['profe']);
  });

  it('lets classmates chat, and shows the professor only after they opened the room', () => {
    const roster = [
      person({ userId: 'bruno', role: 'STUDENT', firstName: 'Bruno' })!,
      person({ userId: 'sofia', role: 'STUDENT', firstName: 'Sofia' })!,
      person({ userId: 'profe', role: 'TEACHER', firstName: 'Luis' })!,
      person({ userId: 'admin', role: 'ADMIN', firstName: 'Ada' })!,
    ];

    expect(
      courseChatPeople({ id: 'bruno', role: 'STUDENT' }, roster, [], '').map(row => row.userId),
    ).toEqual(['sofia']);
    expect(
      courseChatPeople({ id: 'bruno', role: 'STUDENT' }, roster, [], '', {
        existingPeerIds: new Set(['profe']),
      }).map(row => row.userId),
    ).toEqual(['sofia', 'profe']);
    expect(
      courseChatPeople({ id: 'profe', role: 'PROFESSOR' }, roster, [], '').map(row => [
        row.userId,
        row.kind,
      ]),
    ).toEqual([
      ['bruno', 'STUDENT_TEACHER'],
      ['sofia', 'STUDENT_TEACHER'],
      ['admin', 'ADMIN_DIRECT'],
    ]);
    expect(
      courseChatPeople({ id: 'admin', role: 'ADMIN' }, roster, [], '').map(row => row.userId),
    ).toEqual(['profe']);
    expect(courseChatPeople({ id: 'gestor', role: 'GESTOR' }, roster, [], '')).toEqual([]);
  });

  it('does not expose pending cohort memberships in the chat roster', () => {
    expect(
      rosterPerson({ userId: 'pending', role: 'STUDENT', status: 'PENDING', firstName: 'Pending' }),
    ).toBeNull();
    expect(
      rosterPerson({
        userId: 'student',
        role: 'STUDENT',
        status: 'VALIDATED',
        firstName: 'Student',
      }),
    ).toEqual({
      userId: 'student',
      name: 'Student',
      legajo: null,
      role: 'STUDENT',
    });
  });

  it('opens an admin room without a course and with the trimmed motive', () => {
    expect(
      openPeopleRequest(
        { id: 'admin', role: 'ADMIN' },
        {
          userId: 'stu',
          name: 'Ana Paz',
          legajo: '55221',
          role: 'STUDENT',
          kind: 'ADMIN_DIRECT',
          access: 'OPEN',
        },
        {
          id: 'c-1',
          phase: 'ACTIVE',
          studentIds: [],
          teacherIds: [],
        },
        '  Consulta de legajo  ',
      ),
    ).toEqual({
      actor: { id: 'admin', role: 'ADMIN' },
      peer: { id: 'stu', role: 'STUDENT' },
      course: null,
      reason: 'Consulta de legajo',
    });
  });
});
