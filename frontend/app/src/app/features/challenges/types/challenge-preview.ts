import { ChallengeSettings } from './challenge-settings';
import { ChallengeDifficulty, ChallengeStatus, ChallengeType } from './challenge-response';

/**
 * Read-only preview of a challenge for teaching and management roles (issue #302).
 * It never opens an attempt or consumes lives, coins or items.
 */
export interface ChallengePreview {
  challengeId: string;
  title: string;
  description: string | null;
  type: ChallengeType;
  difficulty: ChallengeDifficulty;
  status: ChallengeStatus;
  currentVersion: number;
  contentReference: string | null;
  dueDate: string | null;
  approvalThreshold: number;
  mandatory: boolean;
  retries: number;
  settings?: ChallengeSettings;
  theoreticalContent: ChallengePreviewTheoreticalContent | null;
}

/** Desafíos teóricos content of a theoretical challenge, without correction keys. */
export interface ChallengePreviewTheoreticalContent {
  contentId: string;
  totalPoints: number;
  correction: string;
  gradeScale: number;
  quizMode: string;
  presentationMode: string;
  navigation: string;
  levelKind: string;
  questions: ChallengePreviewQuestion[];
}

/** One question exactly as the student will see it. */
export interface ChallengePreviewQuestion {
  order: number;
  points: number;
  type: string;
  statement: string;
  payload: unknown;
}
