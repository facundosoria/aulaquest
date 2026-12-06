import { InjectionToken, Signal } from '@angular/core';

import {
  AssistantChatMessage,
  AssistantChatNotice,
  AssistantChatTarget,
} from './assistant-chat.models';

/**
 * The help bot as another place to talk to, offered to a floating chat that has its own purpose
 * (the course agent's panel). The chat draws it through the shared body and owns none of its
 * rules, so it needs no knowledge of the help feature. Provided once by the app; a chat that
 * finds no offer simply has no second destination.
 */
export interface AssistantHelpOffer {
  /** The person may use it now: false hides the destination from the selector. */
  readonly visible: Signal<boolean>;
  readonly target: Signal<AssistantChatTarget>;
  readonly messages: Signal<readonly AssistantChatMessage[]>;
  readonly pending: Signal<string | null>;
  readonly sending: Signal<boolean>;
  readonly notice: Signal<AssistantChatNotice | null>;
  readonly draft: Signal<string>;
  setDraft(text: string): void;
  send(): void;
}

export const ASSISTANT_HELP_OFFER = new InjectionToken<AssistantHelpOffer>('ASSISTANT_HELP_OFFER');
