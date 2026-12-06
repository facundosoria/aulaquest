export interface ChestCard {
  id: string;
  symbol: string;
}

export type ChestAttemptState = 'FIRST' | 'WON' | 'LOST';

export type ChestAttemptStatus = 'READY' | 'DEALT' | ChestAttemptState;

export type ChestRewardStatus = 'NONE' | 'PENDING' | 'CONFIRMED' | 'FAILED';

export interface ChestReward {
  status: ChestRewardStatus;
  amount?: number | null;
  balanceAfter?: number;
}

export interface ChestAttempt {
  attemptId: string;
  cards: readonly ChestCard[];
}

export interface ChestStartResult {
  cardCount: number;
}

export interface ChestPickResult {
  state: ChestAttemptState;
  symbol: string;
  reward: ChestReward;
}

export interface ChestAttemptDetails {
  state: ChestAttemptStatus;
  reward: ChestReward;
}

export interface CourseChestConfig {
  enabled: boolean;
  rewardCoins: number;
  cooldownHours: number;
  cooldownMinutes?: number;
  expirationMinutes?: number;
  /** Omitted by older servers; the UI treats absence as visible. */
  showCountdown?: boolean;
  jitterPercent: number;
  expirationHours: number | null;
}

export interface StudentChestStatus {
  showCountdown?: boolean;
  enabled: boolean;
  rewardCoins: number;
  available: boolean;
  cooldownRemainingSeconds: number;
  nextAvailableAt: string | null;
  expiresAt: string | null;
}

/** Port for the roadmap matching chest game, backed by `HttpChestGame`. */
export interface ChestGame {
  open(courseId: string): Promise<ChestAttempt>;
  begin(courseId: string, attemptId: string): Promise<ChestStartResult>;
  pick(courseId: string, attemptId: string, index: number): Promise<ChestPickResult>;
  getAttempt(courseId: string, attemptId: string): Promise<ChestAttemptDetails>;
  getStatus(courseId: string): Promise<StudentChestStatus>;
  close(courseId: string, attemptId: string): void;
}

const IMAGE_ROOT = 'assets/roadmap/chest/cards/';
export const CHEST_SYMBOLS = [
  { id: 'kotlin', name: 'Kotlin', image: IMAGE_ROOT + 'kotlin.svg' },
  { id: 'go', name: 'Go', image: IMAGE_ROOT + 'go.svg' },
  { id: 'typescript', name: 'TypeScript', image: IMAGE_ROOT + 'typescript.svg' },
  { id: 'javascript', name: 'JavaScript', image: IMAGE_ROOT + 'javascript.svg' },
  { id: 'csharp', name: 'C#', image: IMAGE_ROOT + 'csharp.svg' },
  { id: 'python', name: 'Python', image: IMAGE_ROOT + 'python.svg' },
  { id: 'sql', name: 'SQL', image: IMAGE_ROOT + 'sql.svg' },
  { id: 'php', name: 'PHP', image: IMAGE_ROOT + 'php.svg' },
  { id: 'rust', name: 'Rust', image: IMAGE_ROOT + 'rust.svg' },
  { id: 'neo4j', name: 'Neo4j', image: IMAGE_ROOT + 'neo4j.svg' },
  { id: 'mongodb', name: 'MongoDB', image: IMAGE_ROOT + 'mongodb.svg' },
  { id: 'java', name: 'Java', image: IMAGE_ROOT + 'java.svg' },
  { id: 'css', name: 'CSS', image: IMAGE_ROOT + 'css.webp' },
  { id: 'html', name: 'HTML', image: IMAGE_ROOT + 'html.webp' },
] as const;
