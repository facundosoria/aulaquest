import type { GenericIconName } from '@2026-p4-fe/ui';

import type { HelpGuide } from '../help-steps/help-steps.models';

/**
 * One thing the person can talk to in the floating assistant (the course agent, the help bot).
 * The shell draws it; it knows nothing about how the answers are produced. Every text arrives
 * already translated.
 */
export interface AssistantChatTarget {
  /** Stable id of the target. */
  readonly id: string;
  /** Short name, for a selector that offers it next to other chats: "Ayuda". */
  readonly label: string;
  /** Heading of the panel while this target is active. */
  readonly title: string;
  /** Line under the heading: what this target answers. */
  readonly legend: string;
  /** Name read before each of its answers, for screen readers: "Ayuda". */
  readonly author: string;
  readonly icon: GenericIconName;
  /** Title and body of the empty log: what it answers and what it does not. */
  readonly emptyTitle: string;
  readonly emptyBody: string;
  readonly placeholder: string;
  readonly maxLength: number;
  /** Whether it takes questions now; the composer is disabled while it does not. */
  readonly available: boolean;
}

/** One line of the log. */
export interface AssistantChatMessage {
  readonly id: string;
  /** `me` is the person; `them` is the active target. */
  readonly from: 'me' | 'them';
  readonly text: string;
  /** A step-by-step guide: drawn as a carousel in place of the text. */
  readonly guide?: HelpGuide;
  /** What the carousel's buttons do; the caller owns it. Absent: the buttons that need it hide. */
  readonly guideActions?: AssistantGuideActions;
}

/** The ways out of a guide card, handled by whoever owns the conversation. */
export interface AssistantGuideActions {
  /** "Open the screen"; receives the guide's route. */
  readonly openScreen: (route: string) => void;
  /** "View in the Help Center"; receives the guide's feature number. Absent: no such button. */
  readonly viewInHelpCenter?: (featureNumber: string) => void;
}

/** A failure of the last question, told under the log. */
export interface AssistantChatNotice {
  readonly tone: 'info' | 'warning' | 'danger';
  readonly text: string;
}
