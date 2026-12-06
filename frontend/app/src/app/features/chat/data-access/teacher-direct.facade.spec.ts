import '@angular/compiler';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../core/auth/auth.service';
import { CohortGroupsService } from '../../courses/data-access/cohort-groups.service';
import { CoursesService } from '../../courses/data-access/courses.service';
import { ChatService } from './chat.service';
import { TeacherDirectFacade } from './teacher-direct.facade';

class MockCoursesService {
  readonly cohortsValue = signal({
    content: [{ id: 'c-1', courseBaseName: 'Algoritmos II', status: 'ARCHIVED' }],
  });

  getMyCohortsResource(): unknown {
    return { value: this.cohortsValue };
  }
}

class MockCohortGroupsService {
  readonly studentsValue = signal({
    content: [
      { userId: 's-1', firstName: 'Ana', lastName: 'Pérez', email: 'usuario14@example.com' },
      { userId: undefined, firstName: 'Sin', lastName: 'Id' },
    ],
  });

  listStudents(): unknown {
    return { value: this.studentsValue, isLoading: signal(false), error: signal(null) };
  }
}

class MockChatService {
  readonly openConversation = vi.fn(() => of({ id: 'conv-1' }));
}

class MockAuthService {
  readonly currentUser = signal<{ id: string; role: string } | null>({
    id: 'teacher-1',
    role: 'PROFESSOR',
  });
}

describe('TeacherDirectFacade', () => {
  let facade: TeacherDirectFacade;
  let chat: MockChatService;

  beforeEach(() => {
    TestBed.resetTestingModule();
    chat = new MockChatService();
    TestBed.configureTestingModule({
      providers: [
        TeacherDirectFacade,
        { provide: CoursesService, useValue: new MockCoursesService() },
        { provide: CohortGroupsService, useValue: new MockCohortGroupsService() },
        { provide: ChatService, useValue: chat },
        { provide: AuthService, useValue: new MockAuthService() },
      ],
    });
    facade = TestBed.inject(TeacherDirectFacade);
  });

  afterEach(() => {
    TestBed.resetTestingModule();
    vi.restoreAllMocks();
  });

  it('shapes the roster into student options, dropping rows without a user id', () => {
    expect(facade.studentOptions()).toEqual([
      { userId: 's-1', name: 'Ana Pérez', email: 'usuario14@example.com' },
    ]);
  });

  it('opens a student-teacher conversation with the teacher as the actor', () => {
    facade.openDirectConversation('c-1', 's-1').subscribe();

    expect(chat.openConversation).toHaveBeenCalledWith({
      actor: { id: 'teacher-1', role: 'PROFESSOR' },
      peer: { id: 's-1', role: 'STUDENT' },
      course: {
        id: 'c-1',
        phase: 'ACTIVE',
        studentIds: ['s-1'],
        teacherIds: ['teacher-1'],
      },
    });
  });
});
