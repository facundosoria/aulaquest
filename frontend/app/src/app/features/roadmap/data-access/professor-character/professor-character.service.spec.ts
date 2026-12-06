// @vitest-environment jsdom
import { describe, expect, it, beforeEach, afterEach } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { firstValueFrom } from 'rxjs';
import { signal } from '@angular/core';
import { ProfessorCharacterService } from './professor-character.service';
import type { AvatarModularConfig } from '../../../harbor/data-access/avatar-config';
import { AuthService } from '../../../../core/auth/auth.service';
import { SKIP_ERROR_TOAST } from '../../../../core/http/http-context-tokens';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // already initialized
}

describe('ProfessorCharacterService', () => {
  let service: ProfessorCharacterService;
  let httpTesting: HttpTestingController;

  const mockUser = signal<{ id: string; firstName: string; lastName: string } | null>({
    id: 'user-prof-1',
    firstName: 'Juan',
    lastName: 'Pérez',
  });

  const mockAuthService = {
    currentUser: mockUser,
  };

  beforeEach(() => {
    mockUser.set({
      id: 'user-prof-1',
      firstName: 'Juan',
      lastName: 'Pérez',
    });

    TestBed.configureTestingModule({
      providers: [
        ProfessorCharacterService,
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: mockAuthService },
      ],
    });
    service = TestBed.inject(ProfessorCharacterService);
    httpTesting = TestBed.inject(HttpTestingController);
    localStorage.clear();
  });

  afterEach(() => {
    httpTesting.verify();
    localStorage.clear();
    TestBed.resetTestingModule();
  });

  it('loads my professor character and adapts snake_case fields', async () => {
    const promise = firstValueFrom(service.getMyCharacter());

    const req = httpTesting.expectOne('/api/roadmap/professors/me/character');
    expect(req.request.method).toBe('GET');
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush({
      data: {
        professor_id: 'user-prof-1',
        professor_name: 'Juan Pérez',
        avatar: null,
        dialogues: ['Hola'],
      },
    });

    const char = await promise;
    expect(char.professorId).toBe('user-prof-1');
    expect(char.professorName).toBe('Juan Pérez');
    expect(char.dialogues).toEqual(['Hola']);
  });

  it('saves my professor character with skipErrorToast context', async () => {
    const avatar = { characterClass: 'Knight' } as AvatarModularConfig;
    const dialogues = ['Hola', 'Bienvenidos'];

    const promise = firstValueFrom(service.saveMyCharacter(avatar, dialogues));

    const req = httpTesting.expectOne('/api/roadmap/professors/me/character');
    expect(req.request.method).toBe('PUT');
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(req.request.body).toEqual({ avatar, dialogues });
    req.flush({
      data: {
        professor_id: 'user-prof-1',
        professor_name: 'Juan Pérez',
        avatar,
        dialogues,
      },
    });

    const char = await promise;
    expect(char.professorId).toBe('user-prof-1');
    expect(char.dialogues).toEqual(dialogues);
  });

  it('fetches assigned professors for a cohort', async () => {
    const promise = firstValueFrom(service.getCourseProfessors('cohort-123'));

    const req = httpTesting.expectOne('/api/roadmap/cohorts/cohort-123/professors/characters');
    expect(req.request.method).toBe('GET');
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush({
      data: [
        {
          professor_id: 'prof-2',
          professor_name: 'Marta',
          avatar: null,
          dialogues: ['Hola, soy Marta'],
        },
      ],
    });

    const profs = await promise;
    expect(profs.length).toBe(1);
    expect(profs[0].professorName).toBe('Marta');
  });

  it('adapts camelCase fields converted by caseConverterInterceptor', async () => {
    const promise = firstValueFrom(service.getCourseProfessors('cohort-camel'));

    const req = httpTesting.expectOne('/api/roadmap/cohorts/cohort-camel/professors/characters');
    expect(req.request.method).toBe('GET');
    expect(req.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    req.flush({
      data: [
        {
          professorId: 'prof-camel-1',
          professorName: 'Valeria López',
          avatar: null,
          dialogues: ['Hola desde camelCase'],
        },
      ],
    });

    const profs = await promise;
    expect(profs.length).toBe(1);
    expect(profs[0].professorId).toBe('prof-camel-1');
    expect(profs[0].professorName).toBe('Valeria López');
    expect(profs[0].dialogues).toEqual(['Hola desde camelCase']);
  });

  it('returns empty list when backend returns 404 for cohort professors', async () => {
    const promise = firstValueFrom(service.getCourseProfessors('cohort-404'));
    const req = httpTesting.expectOne('/api/roadmap/cohorts/cohort-404/professors/characters');
    req.flush('Not Found', { status: 404, statusText: 'Not Found' });

    const profs = await promise;
    expect(profs).toEqual([]);
  });

  it('filters out the currently logged in professor from cohort professor list', async () => {
    mockUser.set({
      id: 'prof-current',
      firstName: 'Yo',
      lastName: 'Mismo',
    });

    const promise = firstValueFrom(service.getCourseProfessors('cohort-filtered'));
    const req = httpTesting.expectOne('/api/roadmap/cohorts/cohort-filtered/professors/characters');
    req.flush({
      data: [
        {
          professorId: 'prof-current',
          professorName: 'Yo Mismo',
          avatar: null,
          dialogues: ['Soy yo'],
        },
        {
          professorId: 'prof-other',
          professorName: 'Otro Profesor',
          avatar: null,
          dialogues: ['Hola'],
        },
      ],
    });

    const profs = await promise;
    expect(profs.length).toBe(1);
    expect(profs[0].professorId).toBe('prof-other');
    expect(profs[0].professorName).toBe('Otro Profesor');
  });

  it('adapts multiple professors returned from endpoint', async () => {
    const promise = firstValueFrom(service.getCourseProfessors('cohort-multi'));

    const req = httpTesting.expectOne('/api/roadmap/cohorts/cohort-multi/professors/characters');
    req.flush({
      data: [
        {
          professor_id: 'p1',
          professor_name: 'Prof. Ana',
          avatar: null,
          dialogues: ['Diálogo 1'],
        },
        {
          professor_id: 'p2',
          professor_name: 'Prof. Carlos',
          avatar: null,
          dialogues: ['Diálogo 2'],
        },
      ],
    });

    const profs = await promise;
    expect(profs.length).toBe(2);
    expect(profs[0].professorName).toBe('Prof. Ana');
    expect(profs[1].professorName).toBe('Prof. Carlos');
  });

  it('does not persist to local storage when saving professor character fails', () => {
    const avatar = { characterClass: 'Mage' } as AvatarModularConfig;
    const dialogues = ['Falló'];

    let failed = false;
    service.saveMyCharacter(avatar, dialogues).subscribe({
      error: () => {
        failed = true;
      },
    });

    const req = httpTesting.expectOne('/api/roadmap/professors/me/character');
    expect(req.request.method).toBe('PUT');
    req.flush('Internal Server Error', { status: 500, statusText: 'Error' });

    expect(failed).toBe(true);
    expect(localStorage.getItem('tpi.professor_character.user-prof-1')).toBeNull();
  });
});
