import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  input,
  output,
  signal,
} from '@angular/core';
import {
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericCodeBlock,
  GenericInput,
  GenericModal,
  GenericText,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { TPipe } from '../../../../core/i18n';
import { tidyRecoveryCode } from '../../../../core/utils/recovery-code';
import {
  AGENT_CLIENT_ID_FORMAT,
  AGENT_TOKEN_DAYS,
  AGENT_TOKEN_NAME_MAX,
  AgentScope,
  CreateAgentTokenRequest,
  CreatedAgentToken,
  OFFERED_AGENT_SCOPES,
} from '../../data-access/agent-access.models';

let nextDialogId = 0;

/**
 * Create dialog of an agent access token, with the show-once panel as its second step. It does
 * not call the backend: the page does. The secret arrives in `created`, is shown here and is
 * never copied anywhere else; the page drops it when the dialog closes.
 */
@Component({
  selector: 'app-agent-token-dialog',
  standalone: true,
  imports: [
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericCodeBlock,
    GenericInput,
    GenericModal,
    GenericText,
    OverlayFocusDirective,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './agent-token-dialog.component.html',
  styleUrl: './agent-token-dialog.component.css',
})
export class AgentTokenDialogComponent {
  readonly open = input(false);
  readonly busy = input(false);
  /** Already translated; shown inside the dialog. */
  readonly error = input<string | null>(null);
  /** `true` asks for a code, `false` hides it, `null` (not known yet) offers it as optional. */
  readonly totpActive = input<boolean | null>(null);
  /** The token just created. Present only while the show-once panel is open. */
  readonly created = input<CreatedAgentToken | null>(null);

  readonly submitted = output<CreateAgentTokenRequest>();
  readonly closed = output<void>();

  protected readonly scopes = OFFERED_AGENT_SCOPES;
  protected readonly nameMax = AGENT_TOKEN_NAME_MAX;
  protected readonly days = AGENT_TOKEN_DAYS;

  protected readonly name = signal('');
  protected readonly clientId = signal('claude-code');
  protected readonly selected = signal<readonly AgentScope[]>(['agent.read']);
  protected readonly expiresInDays = signal(String(AGENT_TOKEN_DAYS.default));
  protected readonly password = signal('');
  protected readonly code = signal('');
  /** Ties the "choose a scope" error to its fieldset. */
  protected readonly scopesErrorId = `agent-token-scopes-error-${++nextDialogId}`;
  /** The secret reached the clipboard; a polite status says so. */
  protected readonly copied = signal(false);
  /** The person says the token is saved somewhere safe. */
  protected readonly saved = signal(false);

  protected readonly clientIdValid = computed(() => AGENT_CLIENT_ID_FORMAT.test(this.clientId()));
  protected readonly daysValue = computed(() => Number(this.expiresInDays()));
  protected readonly daysValid = computed(() => {
    const value = this.daysValue();
    return Number.isInteger(value) && value >= this.days.min && value <= this.days.max;
  });

  protected readonly canSubmit = computed(
    () =>
      !this.busy() &&
      this.name().trim().length > 0 &&
      this.name().length <= this.nameMax &&
      this.clientIdValid() &&
      this.selected().length > 0 &&
      this.daysValid() &&
      this.password().length > 0 &&
      (this.totpActive() !== true || this.code().length > 0),
  );

  /** The secret cannot be lost by accident: it closes only after "I saved it". */
  protected readonly dismissable = computed(() => (this.created() ? this.saved() : !this.busy()));

  constructor() {
    // A fresh form every time the dialog opens; nothing typed survives a close.
    effect(() => {
      if (this.open()) return;
      this.name.set('');
      this.clientId.set('claude-code');
      this.selected.set(['agent.read']);
      this.expiresInDays.set(String(AGENT_TOKEN_DAYS.default));
      this.password.set('');
      this.code.set('');
      this.saved.set(false);
      this.copied.set(false);
    });
    // The password was accepted (or the secret is on screen): do not keep it.
    effect(() => {
      if (this.created()) {
        this.password.set('');
        this.code.set('');
      }
    });
  }

  protected isSelected(scope: AgentScope): boolean {
    return this.selected().includes(scope);
  }

  protected toggle(scope: AgentScope, on: boolean): void {
    this.selected.update(current =>
      on ? [...new Set([...current, scope])] : current.filter(item => item !== scope),
    );
  }

  protected updateCode(value: string): void {
    this.code.set(tidyRecoveryCode(value));
  }

  protected submit(): void {
    if (!this.canSubmit()) return;
    const code = this.code();
    this.submitted.emit({
      name: this.name().trim(),
      clientId: this.clientId(),
      scopes: this.scopes.filter(scope => this.isSelected(scope)),
      expiresInDays: this.daysValue(),
      currentPassword: this.password(),
      ...(this.totpActive() !== false && code ? { code } : {}),
    });
  }

  protected onOpenChange(open: boolean): void {
    if (open || !this.dismissable()) return;
    this.closed.emit();
  }
}
