// What a step shows, as plain data. `cards.ts` builds it from the state; `card-view.ts` turns it into
// DOM nodes. Keeping the two apart lets every state be unit tested without a DOM.
import type { StepId } from './flow';

export type Tone = 'ok' | 'warn' | 'bad' | 'info';

/** Everything the student can press. `main.ts` decides what each one does. */
export type ActionId =
  | 'checks-continue'
  | 'checks-recheck'
  | 'checks-cancel-auto'
  | 'copy-diagnostics'
  | 'pair-submit'
  | 'open-web'
  | 'consent-accept'
  | 'consent-decline'
  | 'consent-retry'
  | 'setup-start'
  | 'setup-cancel'
  | 'ide-open'
  | 'ide-stop'
  | 'ide-resume'
  | 'ide-close'
  | 'composition-start'
  | 'preview-open'
  | 'logout'
  | 'submit-start'
  | 'submit-confirm'
  | 'submit-cancel'
  | 'copy-command'
  | 'tutorial-open';

export interface ActionModel {
  readonly id: ActionId;
  readonly label: string;
  readonly disabled?: boolean;
  /** A tooltip / accessible description for actions whose label alone is not enough. */
  readonly hint?: string;
  /** Renders a real link (opens in a new tab) instead of a button; browser mode's "open the editor". */
  readonly href?: string;
  /** What the action carries when it is pressed (the command to copy). */
  readonly value?: string;
}

export type Block =
  | {
      readonly kind: 'banner';
      readonly tone: Tone;
      readonly title?: string;
      readonly text?: string;
      /** A support code, shown apart from the sentence. */
      readonly code?: string;
      /** The banner reports a state change: assistive technology reads it when it appears. */
      readonly live?: 'status' | 'alert';
      readonly busy?: boolean;
    }
  | { readonly kind: 'text'; readonly text: string; readonly muted?: boolean }
  | { readonly kind: 'busy'; readonly label: string }
  | {
      readonly kind: 'checklist';
      readonly items: readonly {
        readonly label: string;
        readonly state: 'done' | 'now' | 'todo' | 'fail' | 'skipped';
        readonly stateLabel: string;
        readonly detail?: string;
      }[];
    }
  | {
      readonly kind: 'fixes';
      readonly items: readonly {
        readonly title: string;
        readonly problem: string;
        readonly steps: readonly string[];
        readonly detail?: string;
      }[];
    }
  | {
      readonly kind: 'rows';
      readonly items: readonly {
        readonly label: string;
        readonly status: string;
        readonly detail?: string;
      }[];
    }
  | {
      readonly kind: 'disclosure';
      readonly summary: string;
      readonly aside?: string;
      readonly open?: boolean;
      readonly body: readonly Block[];
    }
  | {
      readonly kind: 'code-field';
      readonly label: string;
      readonly hint: string;
      readonly placeholder: string;
      readonly invalid: boolean;
    }
  | {
      readonly kind: 'points';
      readonly items: readonly { readonly title: string; readonly text: string }[];
      readonly note: string;
    }
  | { readonly kind: 'legal'; readonly text: string }
  | {
      readonly kind: 'progress';
      readonly label: string;
      readonly valueText: string;
      readonly percent: number;
      readonly ariaLabel: string;
    }
  | {
      readonly kind: 'tiles';
      readonly items: readonly { readonly label: string; readonly value: string }[];
    };

export interface ActionRow {
  readonly primary?: ActionModel;
  /** Buttons with an outline: less important than the primary one. */
  readonly secondary?: readonly ActionModel[];
  /** Text links: the least important. */
  readonly links?: readonly ActionModel[];
}

/** A card of a step. The first one carries the step's heading; the others have their own. */
export interface Panel {
  readonly heading?: string;
  readonly tone?: Tone;
  readonly blocks: readonly Block[];
  readonly actions: ActionRow;
}

export interface CardModel {
  readonly step: StepId;
  /** Which version of the step this is; a change keeps focus where it is unless the step changes. */
  readonly variant: string;
  /** The one `h1` of the screen. */
  readonly title: string;
  readonly lead?: string;
  readonly panels: readonly Panel[];
}
