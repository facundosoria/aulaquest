import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import {
  MODULAR_CONFIG_KEY,
  readModularConfig,
} from '../../../../features/harbor/data-access/avatar-config';
import { AuthService } from '../../../auth/auth.service';
import { HttpGenericService } from '../../../http/http-generic.service';
import { MeResponse } from '../../../models/auth.model';
import { STUDENT_PET_ENDPOINT } from '../../../roadmap/student-pet.contract';
import { TokenStoreService } from '../../../services/token-store.service';
import {
  HelpMascotSourceService,
  LOCAL_PET_STORAGE_KEY,
  helpMascotFromStudentPet,
  readLocalStudentPet,
} from './help-mascot-source.service';

const STUDENT_ME: MeResponse = {
  id: 'student-1',
  email: 'student@test.com',
  firstNames: 'Ana',
  lastNames: 'Pérez',
  role: 'STUDENT',
  accountStatus: 'ACTIVE',
  mustChangePassword: false,
  firstLogin: false,
  guidedTourCompleted: true,
  emailVerified: true,
};

const PROFESSOR_ME: MeResponse = {
  ...STUDENT_ME,
  id: 'prof-1',
  role: 'PROFESSOR',
};

describe('helpMascotFromStudentPet', () => {
  it('normalizes uppercase pet names from the 20-pet catalog to lowercase', () => {
    expect(helpMascotFromStudentPet({ pet: 'FOX', color: null })).toEqual({ kind: 'fox' });
    expect(helpMascotFromStudentPet({ pet: 'OWL', color: null })).toEqual({ kind: 'owl' });
    expect(helpMascotFromStudentPet({ pet: 'ROBOT_V2', color: null })).toEqual({
      kind: 'robot_v2',
    });
    expect(helpMascotFromStudentPet({ pet: 'DEMON_WALK', color: null })).toEqual({
      kind: 'demon_walk',
    });
  });

  it('normalizes color variants A and B for CHICKEN and ROBOT', () => {
    expect(helpMascotFromStudentPet({ pet: 'CHICKEN', color: 'A' })).toEqual({
      kind: 'chicken',
      variant: 'A',
    });
    expect(helpMascotFromStudentPet({ pet: 'CHICKEN', color: 'B' })).toEqual({
      kind: 'chicken',
      variant: 'B',
    });
    expect(helpMascotFromStudentPet({ pet: 'CHICKEN', color: null })).toEqual({
      kind: 'chicken',
      variant: 'A',
    });
    expect(helpMascotFromStudentPet({ pet: 'ROBOT', color: 'B' })).toEqual({
      kind: 'robot',
      variant: 'B',
    });
  });

  it('falls back to null for null, NONE, empty, or legacy pets outside the 20-pet catalog', () => {
    expect(helpMascotFromStudentPet(null)).toBeNull();
    expect(helpMascotFromStudentPet({ pet: null, color: null })).toBeNull();
    expect(helpMascotFromStudentPet({ pet: 'NONE', color: null })).toBeNull();
    expect(helpMascotFromStudentPet({ pet: '', color: null })).toBeNull();
    expect(helpMascotFromStudentPet({ pet: 'DOG', color: null })).toBeNull();
    expect(helpMascotFromStudentPet({ pet: 'FROG', color: null })).toBeNull();
    expect(helpMascotFromStudentPet({ pet: 'DRAGONFLY', color: null })).toBeNull();
    expect(helpMascotFromStudentPet({ pet: 'SALAMANDER', color: null })).toBeNull();
  });
});

describe('readLocalStudentPet', () => {
  afterEach(() => localStorage.removeItem(MODULAR_CONFIG_KEY));

  it('returns undefined when no config is stored in localStorage', () => {
    localStorage.removeItem(MODULAR_CONFIG_KEY);
    expect(readLocalStudentPet()).toBeUndefined();
  });

  it('returns null when the equipped pet is none or invalid', () => {
    localStorage.setItem(MODULAR_CONFIG_KEY, JSON.stringify({ pet: 'none' }));
    expect(readLocalStudentPet()).toBeNull();

    localStorage.setItem(MODULAR_CONFIG_KEY, JSON.stringify({ pet: 'frog' }));
    expect(readLocalStudentPet()).toBeNull();
  });

  it('reads the equipped pet and color variant from modular config', () => {
    localStorage.setItem(MODULAR_CONFIG_KEY, JSON.stringify({ pet: 'fox' }));
    expect(readLocalStudentPet()).toEqual({ kind: 'fox' });

    localStorage.setItem(MODULAR_CONFIG_KEY, JSON.stringify({ pet: 'robot', robotVariant: 'B' }));
    expect(readLocalStudentPet()).toEqual({ kind: 'robot', variant: 'B' });
  });
});

describe('HelpMascotSourceService', () => {
  afterEach(() => localStorage.removeItem(MODULAR_CONFIG_KEY));

  it('works without HttpClient in unit tests and stays null', () => {
    TestBed.configureTestingModule({});
    const service = TestBed.inject(HelpMascotSourceService);

    service.load();

    expect(service.mascot()).toBeNull();
  });

  describe('without a way to ask Roadmap', () => {
    function configure(roles: readonly string[]): HelpMascotSourceService {
      TestBed.configureTestingModule({
        providers: [
          provideHttpClient(),
          { provide: HttpGenericService, useValue: {} },
          { provide: TokenStoreService, useValue: { roles: signal(roles) } },
        ],
      });
      return TestBed.inject(HelpMascotSourceService);
    }

    it('reflects the pet saved by the dock for a student', () => {
      localStorage.setItem(MODULAR_CONFIG_KEY, JSON.stringify({ pet: 'penguin' }));
      const service = configure(['STUDENT']);

      service.load();

      expect(service.mascot()).toEqual({ kind: 'penguin' });
    });

    it('updates the mascot when the pet saved by the dock changes', () => {
      localStorage.setItem(MODULAR_CONFIG_KEY, JSON.stringify({ pet: 'ghost' }));
      const service = configure(['STUDENT']);

      service.load();
      expect(service.mascot()).toEqual({ kind: 'ghost' });

      localStorage.setItem(MODULAR_CONFIG_KEY, JSON.stringify({ pet: 'robot_v2' }));
      service.load();
      expect(service.mascot()).toEqual({ kind: 'robot_v2' });
    });

    it('gives a professor or an admin no mascot, whatever a student left saved in the browser', () => {
      localStorage.setItem(MODULAR_CONFIG_KEY, JSON.stringify({ pet: 'penguin' }));

      for (const role of ['PROFESSOR', 'ADMIN']) {
        TestBed.resetTestingModule();
        const service = configure([role]);

        service.load();

        expect(service.mascot()).toBeNull();
      }
    });
  });

  describe('never breaks a screen whose spec replaces the session services', () => {
    it('shows no mascot when the session doubles have no roles nor user', () => {
      TestBed.configureTestingModule({
        providers: [
          provideHttpClient(),
          provideHttpClientTesting(),
          { provide: TokenStoreService, useValue: {} },
        ],
      });
      const service = TestBed.inject(HelpMascotSourceService);

      expect(() => service.load()).not.toThrow();
      TestBed.inject(HttpTestingController).expectNone(r => r.url.endsWith(STUDENT_PET_ENDPOINT));
      expect(service.mascot()).toBeNull();
    });

    it('never creates the AuthService: a screen spec that does not build it is not affected', () => {
      const createAuth = vi.fn(() => ({}));
      TestBed.configureTestingModule({
        providers: [
          provideHttpClient(),
          provideHttpClientTesting(),
          { provide: AuthService, useFactory: createAuth },
          { provide: TokenStoreService, useValue: { roles: signal(['STUDENT']) } },
        ],
      });
      const service = TestBed.inject(HelpMascotSourceService);

      service.load();
      TestBed.inject(HttpTestingController).match(r => r.url.endsWith(STUDENT_PET_ENDPOINT));

      expect(createAuth).not.toHaveBeenCalled();
    });

    it('shows no mascot, and asks nothing, when the HTTP double cannot make a resource', () => {
      const get = vi.fn();
      TestBed.configureTestingModule({
        providers: [
          provideHttpClient(),
          { provide: HttpGenericService, useValue: { get } },
          {
            provide: TokenStoreService,
            useValue: { roles: signal(['STUDENT']), userId: signal('student-1') },
          },
        ],
      });
      const service = TestBed.inject(HelpMascotSourceService);

      expect(() => service.load()).not.toThrow();
      service.load();

      expect(get).not.toHaveBeenCalled();
      expect(service.mascot()).toBeNull();
    });

    it('does not ask when the HTTP double has nothing at all', () => {
      TestBed.configureTestingModule({
        providers: [
          provideHttpClient(),
          { provide: HttpGenericService, useValue: {} },
          { provide: TokenStoreService, useValue: { roles: signal(['STUDENT']) } },
        ],
      });
      const service = TestBed.inject(HelpMascotSourceService);

      expect(() => service.load()).not.toThrow();
      expect(service.mascot()).toBeNull();
    });
  });

  describe('with HttpClient', () => {
    let httpMock: HttpTestingController;
    let tokenStore: TokenStoreService;
    let service: HelpMascotSourceService;

    /** The resource asks and answers from effects: let them run. */
    async function settle(): Promise<void> {
      TestBed.tick();
      await new Promise<void>(resolve => setTimeout(resolve, 0));
      TestBed.tick();
    }

    beforeEach(() => {
      TestBed.configureTestingModule({
        providers: [provideHttpClient(), provideHttpClientTesting()],
      });
      httpMock = TestBed.inject(HttpTestingController);
      tokenStore = TestBed.inject(TokenStoreService);
      service = TestBed.inject(HelpMascotSourceService);
    });

    afterEach(() => {
      httpMock.verify();
      tokenStore.clear({ broadcast: false });
      localStorage.removeItem(MODULAR_CONFIG_KEY);
    });

    it('makes no HTTP call until load() is called', async () => {
      tokenStore.setFromMe(STUDENT_ME);
      await settle();

      httpMock.expectNone(req => req.url.endsWith(STUDENT_PET_ENDPOINT));
      expect(service.mascot()).toBeNull();
    });

    it('does not call the endpoint for non-student roles', async () => {
      tokenStore.setFromMe(PROFESSOR_ME);

      service.load();

      await settle();

      httpMock.expectNone(req => req.url.endsWith(STUDENT_PET_ENDPOINT));
      expect(service.mascot()).toBeNull();
    });

    it('fetches GET /api/roadmap/students/me/pet once for a student and caches the result', async () => {
      tokenStore.setFromMe(STUDENT_ME);

      service.load();

      await settle();
      service.load(); // second call while in-flight or cached must not re-fetch
      await settle();

      const req = httpMock.expectOne(r => r.url.endsWith(STUDENT_PET_ENDPOINT));
      expect(req.request.method).toBe('GET');
      req.flush({ message: 'OK', data: { pet: 'CHICKEN', color: 'B' } });
      await settle();

      expect(service.mascot()).toEqual({ kind: 'chicken', variant: 'B' });

      service.load();

      await settle();
      httpMock.expectNone(r => r.url.endsWith(STUDENT_PET_ENDPOINT));
    });

    it('asks the server only once even when the pet is also saved in this browser', async () => {
      localStorage.setItem(MODULAR_CONFIG_KEY, JSON.stringify({ pet: 'ghost' }));
      tokenStore.setFromMe(STUDENT_ME);

      service.load();

      await settle();
      httpMock
        .expectOne(r => r.url.endsWith(STUDENT_PET_ENDPOINT))
        .flush({ message: 'OK', data: { pet: 'GHOST', color: null } });
      await settle();
      // Every other help on the page asks too: none of them reaches the server again.
      service.load();
      await settle();
      service.load();
      await settle();

      httpMock.expectNone(r => r.url.endsWith(STUDENT_PET_ENDPOINT));
      expect(service.mascot()).toEqual({ kind: 'ghost' });
    });

    it('does not retry the request on every help after it failed', async () => {
      tokenStore.setFromMe(STUDENT_ME);

      service.load();

      await settle();
      httpMock
        .expectOne(r => r.url.endsWith(STUDENT_PET_ENDPOINT))
        .flush('Server Error', { status: 500, statusText: 'Internal Server Error' });
      await settle();
      service.load();
      await settle();

      httpMock.expectNone(r => r.url.endsWith(STUDENT_PET_ENDPOINT));
      expect(service.mascot()).toBeNull();
    });

    it('asks again for another student who signs in on the same page', async () => {
      tokenStore.setFromMe(STUDENT_ME);
      service.load();
      await settle();
      httpMock
        .expectOne(r => r.url.endsWith(STUDENT_PET_ENDPOINT))
        .flush({ message: 'OK', data: { pet: 'OWL', color: null } });
      await settle();

      tokenStore.setFromMe({ ...STUDENT_ME, id: 'student-2' });
      TestBed.tick();
      service.load();
      await settle();

      httpMock
        .expectOne(r => r.url.endsWith(STUDENT_PET_ENDPOINT))
        .flush({ message: 'OK', data: { pet: 'FOX', color: null } });
      await settle();
      expect(service.mascot()).toEqual({ kind: 'fox' });
    });

    it('falls back to null without throwing when the request fails', async () => {
      tokenStore.setFromMe(STUDENT_ME);

      service.load();

      await settle();

      const req = httpMock.expectOne(r => r.url.endsWith(STUDENT_PET_ENDPOINT));
      req.flush('Server Error', { status: 500, statusText: 'Internal Server Error' });
      await settle();

      expect(service.mascot()).toBeNull();
    });

    it('takes Roadmap as the truth when it says the student has no pet, whatever is saved here', async () => {
      localStorage.setItem(MODULAR_CONFIG_KEY, JSON.stringify({ pet: 'ghost' }));
      tokenStore.setFromMe(STUDENT_ME);

      service.load();

      await settle();
      httpMock
        .expectOne(r => r.url.endsWith(STUDENT_PET_ENDPOINT))
        .flush({ message: 'OK', data: { pet: 'NONE', color: null } });
      await settle();
      service.load();
      await settle();
      service.load();
      await settle();

      expect(service.mascot()).toBeNull();
    });

    it('does not lend a student the pet another student left saved in the same browser', async () => {
      localStorage.setItem(MODULAR_CONFIG_KEY, JSON.stringify({ pet: 'dragon' }));
      tokenStore.setFromMe({ ...STUDENT_ME, id: 'student-2' });

      service.load();

      await settle();
      // While Roadmap has not answered there is no mascot, not the one of the other student.
      expect(service.mascot()).toBeNull();
      httpMock
        .expectOne(r => r.url.endsWith(STUDENT_PET_ENDPOINT))
        .flush({ message: 'OK', data: { pet: null, color: null } });
      await settle();
      service.load();
      await settle();

      expect(service.mascot()).toBeNull();
    });

    it('gives a professor no mascot and asks nothing, with a student pet saved in the browser', async () => {
      localStorage.setItem(MODULAR_CONFIG_KEY, JSON.stringify({ pet: 'dragon' }));
      tokenStore.setFromMe(PROFESSOR_ME);

      service.load();

      await settle();

      httpMock.expectNone(r => r.url.endsWith(STUDENT_PET_ENDPOINT));
      expect(service.mascot()).toBeNull();
    });

    it('follows the pet the student picks in the dock after Roadmap answered, also "none"', async () => {
      localStorage.setItem(MODULAR_CONFIG_KEY, JSON.stringify({ pet: 'fox' }));
      tokenStore.setFromMe(STUDENT_ME);
      service.load();
      await settle();
      httpMock
        .expectOne(r => r.url.endsWith(STUDENT_PET_ENDPOINT))
        .flush({ message: 'OK', data: { pet: 'FOX', color: null } });
      await settle();
      expect(service.mascot()).toEqual({ kind: 'fox' });

      localStorage.setItem(MODULAR_CONFIG_KEY, JSON.stringify({ pet: 'owl' }));
      service.load();
      await settle();
      expect(service.mascot()).toEqual({ kind: 'owl' });

      localStorage.setItem(MODULAR_CONFIG_KEY, JSON.stringify({ pet: 'none' }));
      service.load();
      await settle();
      expect(service.mascot()).toBeNull();

      // Back to the pet it had at the start: that is a change too.
      localStorage.setItem(MODULAR_CONFIG_KEY, JSON.stringify({ pet: 'fox' }));
      service.load();
      await settle();
      expect(service.mascot()).toEqual({ kind: 'fox' });
      httpMock.expectNone(r => r.url.endsWith(STUDENT_PET_ENDPOINT));
    });

    it('shows no mascot when Roadmap cannot be reached, not a pet left in the browser', async () => {
      localStorage.setItem(MODULAR_CONFIG_KEY, JSON.stringify({ pet: 'robot', robotVariant: 'B' }));
      tokenStore.setFromMe(STUDENT_ME);

      service.load();

      await settle();
      httpMock
        .expectOne(r => r.url.endsWith(STUDENT_PET_ENDPOINT))
        .flush('Server Error', { status: 500, statusText: 'Internal Server Error' });
      await settle();

      expect(service.mascot()).toBeNull();
    });

    it('still follows a pet the student picks in the dock after Roadmap failed', async () => {
      localStorage.setItem(MODULAR_CONFIG_KEY, JSON.stringify({ pet: 'robot', robotVariant: 'B' }));
      tokenStore.setFromMe(STUDENT_ME);
      service.load();
      await settle();
      httpMock
        .expectOne(r => r.url.endsWith(STUDENT_PET_ENDPOINT))
        .flush('Server Error', { status: 500, statusText: 'Internal Server Error' });
      await settle();

      localStorage.setItem(MODULAR_CONFIG_KEY, JSON.stringify({ pet: 'owl' }));
      service.load();
      await settle();

      expect(service.mascot()).toEqual({ kind: 'owl' });
      httpMock.expectNone(r => r.url.endsWith(STUDENT_PET_ENDPOINT));
    });

    it('shows the pet of Roadmap when nothing is saved in this browser', async () => {
      tokenStore.setFromMe(STUDENT_ME);

      service.load();

      await settle();
      httpMock
        .expectOne(r => r.url.endsWith(STUDENT_PET_ENDPOINT))
        .flush({ message: 'OK', data: { pet: 'FOX', color: null } });
      await settle();

      expect(service.mascot()).toEqual({ kind: 'fox' });
    });

    it('clears the cached mascot when the student signs out', async () => {
      tokenStore.setFromMe(STUDENT_ME);
      service.load();
      await settle();
      httpMock
        .expectOne(r => r.url.endsWith(STUDENT_PET_ENDPOINT))
        .flush({ message: 'OK', data: { pet: 'OWL', color: null } });
      await settle();
      expect(service.mascot()).toEqual({ kind: 'owl' });

      tokenStore.clear({ broadcast: false });
      TestBed.tick();

      expect(service.mascot()).toBeNull();
    });
  });
});

describe('Harbor local pet storage compatibility', () => {
  afterEach(() => localStorage.removeItem(MODULAR_CONFIG_KEY));

  it('reads the pet from the same storage key as the Harbor dock', () => {
    expect(LOCAL_PET_STORAGE_KEY).toBe(MODULAR_CONFIG_KEY);
  });

  it('reads a saved config like the Harbor config does', () => {
    const payloads: Record<string, unknown>[] = [
      { pet: 'fox' },
      { pet: 'chicken', chickenVariant: 'B' },
      { pet: 'chicken', chickenVariant: 'x' },
      { pet: 'robot', robotVariant: 'B' },
      { pet: 'robot_v2', robotVariant: 'B' },
      { pet: 'none' },
      { pet: 'frog' },
      { pet: 'dragonfly' },
      { pet: 'dog' },
      { pet: '' },
      {},
    ];
    for (const payload of payloads) {
      localStorage.setItem(MODULAR_CONFIG_KEY, JSON.stringify(payload));
      const harbor = readModularConfig();
      const harborPet = harbor && harbor.pet !== 'none' ? harbor.pet : null;

      const mine = readLocalStudentPet();

      expect(mine?.kind ?? null).toBe(harborPet);
      if (harbor?.pet === 'chicken') expect(String(mine?.variant)).toBe(harbor.chickenVariant);
      if (harbor?.pet === 'robot') expect(String(mine?.variant)).toBe(harbor.robotVariant);
    }
  });

  it('reads storage that is corrupt or blocked as nothing saved', () => {
    localStorage.setItem(MODULAR_CONFIG_KEY, '{not json');
    expect(readLocalStudentPet()).toBeUndefined();

    localStorage.setItem(MODULAR_CONFIG_KEY, 'null');
    expect(readLocalStudentPet()).toBeUndefined();

    vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
      throw new Error('blocked');
    });
    expect(readLocalStudentPet()).toBeUndefined();
    vi.restoreAllMocks();
  });
});
