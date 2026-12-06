/** Relative Gateway path of the authenticated student's most recently saved pet. */
export const STUDENT_PET_ENDPOINT = '/roadmap/students/me/pet';

/** Pet identifiers accepted from the Roadmap student-pet endpoint. */
export const STUDENT_PET_IDS = [
  'DRONE',
  'CHICKEN',
  'ROBOT',
  'ROBOT_V2',
  'PENGUIN',
  'FOX',
  'BAT',
  'GHOST',
  'DEMON',
  'DEMON_WALK',
  'ALIEN',
  'OVNI',
  'OWL',
  'ALPAKING',
  'DRAGON',
  'CACTORO',
  'NINJA',
  'SNOWMAN',
  'YETI',
  'ZOMBIE',
] as const;

export type StudentPetId = (typeof STUDENT_PET_IDS)[number];

/** Color variants admitted by Roadmap for CHICKEN and ROBOT. */
export type StudentPetColor = 'A' | 'B';

/** Payload returned inside `ApiResponse.data` by the Roadmap student-pet endpoints. */
export interface StudentPetResponse {
  readonly pet: string | null;
  readonly color: string | null;
}

/** Canonical representation shared by feature consumers; null means no supported pet. */
export interface NormalizedStudentPet {
  readonly id: StudentPetId;
  readonly color?: StudentPetColor;
}

const PETS_WITH_COLOR: readonly StudentPetId[] = ['CHICKEN', 'ROBOT'];

/**
 * Normalizes Roadmap's `{ pet, color }` payload against the closed pet contract.
 * IDs are case-insensitive, the legacy `UFO` alias resolves to `OVNI`, and
 * unsupported or absent pets return null. Variant pets default to color A.
 *
 * @param response payload from the Roadmap student-pet endpoint
 * @returns a canonical pet, or null when the payload has no supported pet
 */
export function normalizeStudentPetResponse(
  response: StudentPetResponse | null | undefined,
): NormalizedStudentPet | null {
  const sentId = response?.pet?.trim().toUpperCase();
  if (!sentId || sentId === 'NONE') return null;

  const canonicalId = sentId === 'UFO' ? 'OVNI' : sentId;
  const id = STUDENT_PET_IDS.find(candidate => candidate === canonicalId);
  if (!id) return null;

  if (!PETS_WITH_COLOR.includes(id)) return { id };
  const color = response?.color?.trim().toUpperCase() === 'B' ? 'B' : 'A';
  return { id, color };
}
