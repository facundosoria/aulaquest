import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { RoadmapRoleService } from './roadmap-role.service';

describe('RoadmapRoleService', () => {
  const sessionRole = signal('student');
  const service = (): RoadmapRoleService => TestBed.inject(RoadmapRoleService);

  beforeEach(() => {
    sessionRole.set('student');
    TestBed.configureTestingModule({
      providers: [{ provide: AuthService, useValue: { roles: sessionRole } }],
    });
  });

  it('renders a student session as a student without view switching', () => {
    expect(service().role()).toBe('STUDENT');
    expect(service().canSwitch()).toBe(false);
  });

  it.each(['teacher', 'admin', 'gestor'])('keeps the existing staff mapping for %s', role => {
    sessionRole.set(role);
    expect(service().role()).toBe('TEACHER');
    expect(service().canSwitch()).toBe(true);
  });

  it('does not allow a student to select the teacher view', () => {
    service().enterAs('TEACHER');
    expect(service().role()).toBe('STUDENT');
  });

  it('allows a teacher to preview the student view and return', () => {
    sessionRole.set('teacher');
    service().enterAs('STUDENT');
    expect(service().role()).toBe('STUDENT');
    service().enterAs('TEACHER');
    expect(service().role()).toBe('TEACHER');
  });

  it('drops a previous teacher preview when the session becomes a student', () => {
    sessionRole.set('teacher');
    service().enterAs('TEACHER');
    sessionRole.set('student');
    expect(service().canSwitch()).toBe(false);
    expect(service().role()).toBe('STUDENT');
  });

  it('does not retain the teacher preview when the session is cleared', () => {
    sessionRole.set('teacher');
    service().enterAs('TEACHER');
    sessionRole.set('');
    expect(service().role()).toBe('STUDENT');
    expect(service().canSwitch()).toBe(false);
  });
});
