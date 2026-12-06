import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCheckbox,
  GenericCopyButton,
  GenericCountdownTimer,
  GenericDrawer,
  GenericSpinner,
  GenericStep,
  GenericStepper,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  ChatGptCodexLoginFacade,
  ChatGptCodexLoginPhase,
} from '../../data-access/chatgpt-codex-login.facade';
import { AssistantKeyFeedback } from '../../data-access/assistant-key.facade';
import { AssistantKeyItem } from '../../data-access/assistant-key.models';

/**
 * Drawer of "Mi key de IA" that connects the student's ChatGPT account (Codex) by device login: it
 * asks a code from ChatGPT, walks the person through the page, the sign-in, the code and the way
 * back, and shows the phase the facade reports until the account is connected. Closing it cancels
 * a login that is still running.
 */
@Component({
  selector: 'app-chatgpt-codex-connect',
  imports: [
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCheckbox,
    GenericCopyButton,
    GenericCountdownTimer,
    GenericDrawer,
    GenericSpinner,
    GenericStepper,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './chatgpt-codex-connect.component.html',
  styleUrl: './chatgpt-codex-connect.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChatGptCodexConnectComponent {
  protected readonly login = inject(ChatGptCodexLoginFacade);
  private readonly i18n = inject(I18nPort);

  /** The saved ChatGPT key of the student, when there is one to reconnect. */
  readonly storedKey = input<AssistantKeyItem | undefined>(undefined);

  /** Result of the last action on the keys (promote, delete), told inside the drawer. */
  readonly feedback = input<AssistantKeyFeedback | null>(null);
  /** A request on the keys is running. */
  readonly busy = input(false);

  /** The drawer was dismissed: the login is already cancelled. */
  readonly closed = output<void>();
  /** The person asked to disconnect the saved account; the page confirms and removes it. */
  readonly removeRequested = output<void>();
  /** The person asked to make the saved account the primary one. */
  readonly promoteRequested = output<void>();

  protected readonly consentAccepted = signal(false);
  protected readonly canStart = computed(
    () =>
      this.consentAccepted() &&
      (this.login.phase() === 'idle' || this.login.phase() === 'connected'),
  );

  protected readonly steps = computed<GenericStep[]>(() => [
    { id: 'consent', label: this.i18n.t('profile.assistantKey.codex.stepper.consent') },
    { id: 'authorize', label: this.i18n.t('profile.assistantKey.codex.stepper.authorize') },
    { id: 'done', label: this.i18n.t('profile.assistantKey.codex.stepper.done') },
  ]);
  protected readonly stepIndex = computed(() => {
    switch (this.login.phase()) {
      case 'waiting':
      case 'expired':
      case 'error':
        return 1;
      case 'connected':
        return 2;
      default:
        return 0;
    }
  });

  private readonly stepsHeading = viewChild<ElementRef<HTMLElement>>('stepsHeading');
  private readonly injector = inject(Injector);

  constructor() {
    let previous: ChatGptCodexLoginPhase | null = null;
    effect(() => {
      const phase = this.login.phase();
      if (phase === previous) return;
      previous = phase;
      if (phase === 'idle') this.consentAccepted.set(false);
      if (phase === 'waiting') {
        afterNextRender(() => this.stepsHeading()?.nativeElement.focus(), {
          injector: this.injector,
        });
      }
    });
  }

  /** Label of the main button: reconnecting when the account is already saved. */
  protected readonly startLabel = computed(() =>
    this.storedKey()
      ? 'profile.assistantKey.codex.actions.reconnect'
      : 'profile.assistantKey.codex.actions.connect',
  );

  /** Leaves the drawer: a login in progress is cancelled and a finished one is dismissed. */
  protected close(): void {
    const phase = this.login.phase();
    if (phase === 'connected') this.login.dismiss();
    else if (phase !== 'idle') this.login.cancel();
    this.closed.emit();
  }
}
