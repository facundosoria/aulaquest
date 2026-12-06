import { describe, expect, it } from 'vitest';

import {
  STUDENT_PET_ENDPOINT,
  STUDENT_PET_IDS,
  normalizeStudentPetResponse,
} from './student-pet.contract';

describe('student pet contract', () => {
  it('defines the global Roadmap endpoint and its 20 supported pets', () => {
    expect(STUDENT_PET_ENDPOINT).toBe('/roadmap/students/me/pet');
    expect(STUDENT_PET_IDS).toHaveLength(20);
    expect(STUDENT_PET_IDS).not.toContain('MUMMY');
  });

  it('normalizes identifiers and the legacy UFO alias', () => {
    expect(normalizeStudentPetResponse({ pet: ' Demon_Walk ', color: null })).toEqual({
      id: 'DEMON_WALK',
    });
    expect(normalizeStudentPetResponse({ pet: ' ufo ', color: null })).toEqual({ id: 'OVNI' });
  });

  it('normalizes variant colors and ignores colors for pets without variants', () => {
    expect(normalizeStudentPetResponse({ pet: 'chicken', color: ' b ' })).toEqual({
      id: 'CHICKEN',
      color: 'B',
    });
    expect(normalizeStudentPetResponse({ pet: 'ROBOT', color: 'invalid' })).toEqual({
      id: 'ROBOT',
      color: 'A',
    });
    expect(normalizeStudentPetResponse({ pet: 'OWL', color: 'B' })).toEqual({ id: 'OWL' });
  });

  it('returns null when no supported pet is present', () => {
    for (const pet of [null, '', 'NONE', 'DOG', 'constructor']) {
      expect(normalizeStudentPetResponse({ pet, color: null })).toBeNull();
    }
    expect(normalizeStudentPetResponse(null)).toBeNull();
    expect(normalizeStudentPetResponse(undefined)).toBeNull();
  });
});
