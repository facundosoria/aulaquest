export type PanelId = 'problems' | 'output' | 'tests' | 'tutor';

export type PanelStateKind =
  'loading' | 'empty' | 'ready' | 'recoverable-error' | 'blocking' | 'offline' | 'read-only';

export type ProblemSeverity = 'error' | 'warning' | 'info';

export interface ProblemItem {
  readonly id: string;
  readonly file: string;
  readonly line: number;
  readonly column: number;
  readonly message: string;
  readonly severity: ProblemSeverity;
}

export type TestStatus = 'passed' | 'failed' | 'skipped';

export interface TestCaseItem {
  readonly id: string;
  readonly name: string;
  readonly suite?: string | undefined;
  readonly durationMs?: number | undefined;
  readonly status: TestStatus;
  readonly failureMessage?: string | undefined;
}

export interface TestRunSummary {
  readonly passed: number;
  readonly failed: number;
  readonly skipped: number;
  readonly total: number;
}

export interface TutorChatMessage {
  readonly id: string;
  readonly role: 'user' | 'assistant';
  readonly text: string;
  readonly timestamp?: number | undefined;
}

export interface BlockingErrorInfo {
  readonly title: string;
  readonly detail: string;
  readonly diagnostic?: string | undefined;
}

export interface PanelViewModel<T = unknown> {
  readonly id: PanelId;
  readonly kind: PanelStateKind;
  readonly data?: T | undefined;
  readonly message?: string | undefined;
  readonly blockingError?: BlockingErrorInfo | undefined;
}

export type ProblemsPanelModel = PanelViewModel<readonly ProblemItem[]>;
export type TestsPanelModel = PanelViewModel<{
  readonly summary: TestRunSummary;
  readonly cases: readonly TestCaseItem[];
}>;
export type TutorPanelModel = PanelViewModel<readonly TutorChatMessage[]>;
export type OutputPanelModel = PanelViewModel<string>;
