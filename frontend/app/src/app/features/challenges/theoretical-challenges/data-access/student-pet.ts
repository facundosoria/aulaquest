import { Injectable, inject, signal } from '@angular/core';
import { Observable, catchError, defer, map, of } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../../../core/http';
import { LoggerService } from '../../../../core/logger/logger.service';
import { ApiResponse } from '../../../../core/models';
import {
  STUDENT_PET_ENDPOINT,
  normalizeStudentPetResponse,
  type StudentPetColor,
  type StudentPetId,
  type StudentPetResponse,
} from '../../../../core/roadmap/student-pet.contract';

export type PetKind = StudentPetId;

/** The only two variants roadmap admits, and only for the chicken and the robot. */
export type PetColor = StudentPetColor;

/** The student's pet: which one and, when it has variants, its color. */
export interface StudentPet {
  kind: PetKind;
  color?: PetColor;
}

/** The pet of a student who has not chosen one, as roadmap defaults it. */
export const DEFAULT_PET: StudentPet = { kind: 'DRONE' };

/**
 * The pet a test attempt plays with, from its `?devPet=` query: `PENGUIN`, `CHICKEN:B` for a
 * variant, or `NONE` for the scene's own character. Without it, the pet of a student who
 * chose none. Test attempts only: it lets the pet and the world be tried without roadmap.
 * @param value the query value, or null when it is absent
 * @returns the pet, or null to play the scene's character
 */
export const devPetFrom = (value: string | null): StudentPet | null => {
  if (value === null) return DEFAULT_PET;
  const [id, color] = value.trim().toUpperCase().split(':');
  return id === NO_PET ? null : petFromResponse({ pet: id, color: color ?? null });
};

/**
 * API path of the student's pet in a course, behind the gateway's `/api/roadmap/**`.
 * @param courseId the course the world endpoint answered with
 * @returns the endpoint
 */
export const coursePetEndpoint = (courseId: string): string =>
  `/roadmap/courses/${courseId}/students/me/pet`;

/** What roadmap sends for a student who picked "Ninguna". */
const NO_PET = 'NONE';

/**
 * Reads what roadmap sent as a pet the front can draw.
 * @param response the body of the pet endpoint
 * @returns the pet; the default one when there is none or its id is unknown
 */
export const petFromResponse = (response: StudentPetResponse | null): StudentPet => {
  const pet = normalizeStudentPetResponse(response);
  return pet ? { kind: pet.id, ...(pet.color ? { color: pet.color } : {}) } : DEFAULT_PET;
};

/**
 * The student's pet, which plays the student in the arcade modes (HU74). It
 * belongs to roadmap, which answers with the student of the session. Whatever
 * goes wrong (no answer, an unknown id) the student plays with the default pet:
 * it is decoration and must never block the attempt.
 */
@Injectable({ providedIn: 'root' })
export class StudentPetService {
  private readonly http = inject(HttpGenericService);
  private readonly logger = inject(LoggerService);
  private readonly current = signal<StudentPet | null>(DEFAULT_PET);

  /** The pet to draw, or null to use the scene's own character. */
  readonly pet = this.current.asReadonly();

  /**
   * Asks roadmap for the pet of the student. Cold: unsubscribing cancels it.
   * @param courseId the course of the challenge; without it, the most recent pet the student saved
   * @returns completes once the pet is set
   */
  load(courseId: string | null): Observable<void> {
    return defer(() => {
      this.current.set(DEFAULT_PET);
      const endpoint = courseId ? coursePetEndpoint(courseId) : STUDENT_PET_ENDPOINT;
      // A failure plays the default pet (catchError below): no toast.
      return this.http
        .get<ApiResponse<StudentPetResponse>>(endpoint, { context: skipErrorToast() })
        .pipe(
          catchError((error: unknown) => {
            this.logger.warn('Roadmap did not answer for the pet: the default one plays', {
              courseId,
              status: (error as { status?: number } | null)?.status,
            });
            return of(null);
          }),
          map(response => {
            const data = response?.data ?? null;
            const pet = petFromResponse(data);
            const sent = data?.pet?.trim();
            if (sent && sent.toUpperCase() !== NO_PET && !normalizeStudentPetResponse(data)) {
              this.logger.warn('Roadmap sent a pet the arcade cannot draw: the default one plays', {
                courseId,
                pet: data?.pet,
              });
            }
            this.current.set(pet);
          }),
        );
    });
  }

  /**
   * Switches the pet on or off, only for the test attempts.
   * @param pet the pet to show, or null for the scene's character
   */
  use(pet: StudentPet | null): void {
    this.current.set(pet);
  }
}
