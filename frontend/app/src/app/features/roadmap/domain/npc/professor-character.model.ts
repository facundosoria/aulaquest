import type { AvatarModularConfig } from '../../../harbor/data-access/avatar-config';

/**
 * Domain representation of a course professor character with modular 3D avatar
 * and custom wandering dialogues.
 */
export interface ProfessorCharacter {
  professorId: string;
  professorName: string;
  avatar: AvatarModularConfig | null;
  dialogues: string[];
}
