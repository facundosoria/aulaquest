import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { HttpGenericService, type RequestOptions, SKIP_ERROR_TOAST } from '../../../../core/http';
import { LoggerService } from '../../../../core/logger/logger.service';
import { ApiResponse } from '../../../../core/models';
import {
  STUDENT_PET_ENDPOINT,
  STUDENT_PET_IDS,
  type StudentPetResponse,
} from '../../../../core/roadmap/student-pet.contract';

import {
  DEFAULT_PET,
  devPetFrom,
  StudentPetService,
  coursePetEndpoint,
  petFromResponse,
} from './student-pet';

describe('StudentPetService (HU74, contract with roadmap)', () => {
  const get = vi.fn();
  const service = (): StudentPetService => TestBed.inject(StudentPetService);

  /** What roadmap sends: the response wrapped in its envelope. */
  const envelope = (data: StudentPetResponse): ApiResponse<StudentPetResponse> => ({
    data,
    success: true,
    timestamp: '2026-10-17T22:00:00Z',
  });

  beforeEach(() => {
    get.mockReset();
    TestBed.configureTestingModule({
      providers: [{ provide: HttpGenericService, useValue: { get } }],
    });
  });

  it('knows the twenty pets of roadmap, and not the ones they dropped', () => {
    expect(STUDENT_PET_IDS.length).toBe(20);
    for (const dropped of ['MUMMY', 'CAT', 'FLYING_DEMON', 'FLYING_ALIEN', 'CACTUS_MAN']) {
      expect(STUDENT_PET_IDS as readonly string[]).not.toContain(dropped);
    }
  });

  it('asks for the pet of the course the world answered with', () => {
    get.mockReturnValue(of(envelope({ pet: 'PENGUIN', color: null })));
    const pets = service();

    pets.load('co-1').subscribe();

    // A failure plays the default pet: the read raises no toast.
    const [url, options] = get.mock.calls[0] as [string, RequestOptions];
    expect(url).toBe(coursePetEndpoint('co-1'));
    expect(options.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(coursePetEndpoint('co-1')).toBe('/roadmap/courses/co-1/students/me/pet');
    expect(pets.pet()).toEqual({ kind: 'PENGUIN' });
  });

  it('asks for the most recent pet when the course is unknown', () => {
    get.mockReturnValue(of(envelope({ pet: 'FOX', color: null })));
    const pets = service();

    pets.load(null).subscribe();

    const [url, options] = get.mock.calls[0] as [string, RequestOptions];
    expect(url).toBe(STUDENT_PET_ENDPOINT);
    expect(options.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(pets.pet()).toEqual({ kind: 'FOX' });
  });

  it('plays the drone for a student who chose no pet, or when roadmap fails', () => {
    const pets = service();
    pets.use({ kind: 'FOX' });

    get.mockReturnValueOnce(of(envelope({ pet: null, color: null })));
    pets.load('co-1').subscribe();
    expect(pets.pet()).toEqual(DEFAULT_PET);

    pets.use({ kind: 'FOX' });
    get.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500 })));
    pets.load('co-1').subscribe();
    expect(pets.pet()).toEqual(DEFAULT_PET);
  });

  describe('what the log tells', () => {
    const warn = vi.fn();

    beforeEach(() => {
      warn.mockReset();
      TestBed.overrideProvider(LoggerService, { useValue: { warn, debug: vi.fn() } });
    });

    it('warns when roadmap does not answer, and when it sends a pet the front cannot draw', () => {
      get.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500 })));
      service().load('co-1').subscribe();
      expect(warn).toHaveBeenCalledTimes(1);
      expect(String(warn.mock.calls[0][0])).toContain('did not answer');

      warn.mockClear();
      get.mockReturnValueOnce(of(envelope({ pet: 'MUMMY', color: null })));
      service().load('co-1').subscribe();
      expect(warn).toHaveBeenCalledTimes(1);
      expect(String(warn.mock.calls[0][0])).toContain('cannot draw');
    });

    it('stays quiet for a pet it knows and for a student who picked none', () => {
      get.mockReturnValueOnce(of(envelope({ pet: 'penguin', color: null })));
      service().load('co-1').subscribe();
      get.mockReturnValueOnce(of(envelope({ pet: 'none', color: null })));
      service().load('co-1').subscribe();
      get.mockReturnValueOnce(of(envelope({ pet: null, color: null })));
      service().load('co-1').subscribe();

      expect(warn).not.toHaveBeenCalled();
    });
  });

  describe('devPetFrom (test attempts)', () => {
    it('plays the default pet without a query, the scene character for NONE, and a variant on request', () => {
      expect(devPetFrom(null)).toEqual(DEFAULT_PET);
      expect(devPetFrom('none')).toBeNull();
      expect(devPetFrom('penguin')).toEqual({ kind: 'PENGUIN' });
      expect(devPetFrom('chicken:b')).toEqual({ kind: 'CHICKEN', color: 'B' });
      expect(devPetFrom('mummy')).toEqual(DEFAULT_PET);
    });
  });

  describe('petFromResponse', () => {
    it('keeps only the variants A and B, and A when there is none, for the chicken and the robot', () => {
      expect(petFromResponse({ pet: 'CHICKEN', color: 'B' })).toEqual({
        kind: 'CHICKEN',
        color: 'B',
      });
      expect(petFromResponse({ pet: 'CHICKEN', color: null })).toEqual({
        kind: 'CHICKEN',
        color: 'A',
      });
      expect(petFromResponse({ pet: 'ROBOT', color: 'RED' })).toEqual({
        kind: 'ROBOT',
        color: 'A',
      });
    });

    it('drops the color of a pet without variants', () => {
      expect(petFromResponse({ pet: 'OWL', color: 'B' })).toEqual({ kind: 'OWL' });
    });

    it('uses the shared Roadmap pet catalog', () => {
      expect(STUDENT_PET_IDS).toHaveLength(20);
      for (const id of STUDENT_PET_IDS) {
        expect(petFromResponse({ pet: id, color: null }).kind).toBe(id);
      }
    });

    it('finds a pet whatever the case or the spaces roadmap sent it in', () => {
      expect(petFromResponse({ pet: 'penguin', color: null })).toEqual({ kind: 'PENGUIN' });
      expect(petFromResponse({ pet: ' Demon_Walk ', color: null })).toEqual({ kind: 'DEMON_WALK' });
      expect(petFromResponse({ pet: 'chicken', color: 'b' })).toEqual({
        kind: 'CHICKEN',
        color: 'B',
      });
    });

    it('plays the default pet for a student who picked none, in any spelling', () => {
      for (const none of ['none', 'NONE', 'Ninguna', '', null]) {
        expect(petFromResponse({ pet: none, color: null })).toEqual(DEFAULT_PET);
      }
    });

    it('reads the saucer under its first name too', () => {
      expect(petFromResponse({ pet: 'UFO', color: null })).toEqual({ kind: 'OVNI' });
    });

    it('falls back to the drone on an id the front does not know', () => {
      expect(petFromResponse({ pet: 'MUMMY', color: null })).toEqual(DEFAULT_PET);
      expect(petFromResponse(null)).toEqual(DEFAULT_PET);
    });
  });
});
