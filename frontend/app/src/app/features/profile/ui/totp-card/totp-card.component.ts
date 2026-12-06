import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  input,
  output,
  signal,
} from '@angular/core';

import { HelpHintComponent } from '../../../../core/ui/help-hint/help-hint.component';
import { PROFILE_HELP_TOPICS } from '../../help-topics';
import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericCheckbox,
  GenericCodeBlock,
  GenericDrawer,
  GenericInput,
  GenericModal,
  GenericOtpInput,
  GenericQrCode,
  GenericSpinner,
  GenericText,
  GenericIcon,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { TPipe } from '../../../../core/i18n';
import { RECOVERY_CODE, tidyRecoveryCode } from '../../../../core/utils/recovery-code';
import { TotpSetup, TotpStatus } from '../../data-access/totp.api';

/** What the side panel is doing: turning the app on, or replacing the recovery codes. */
type Flow = 'enable' | 'regenerate';

/** The six digits of the app. */
const CODE_LENGTH = 6;
/** With this many recovery codes left or fewer, the card asks for new ones. */
const FEW_CODES = 3;

/** Presentational authenticator-app card. It does not call the backend. */
@Component({
  selector: 'app-totp-card',
  standalone: true,
  imports: [
    HelpHintComponent,
    GenericIcon,
    OverlayFocusDirective,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericCheckbox,
    GenericCodeBlock,
    GenericDrawer,
    GenericInput,
    GenericModal,
    GenericOtpInput,
    GenericQrCode,
    GenericSpinner,
    GenericText,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './totp-card.component.html',
  styleUrls: ['./totp-card.component.css', '../../../../shared/ui/security-row.css'],
})
export class TotpCardComponent {
  protected readonly help = PROFILE_HELP_TOPICS;

  /** Null until the first read answers. */
  readonly status = input<TotpStatus | null>(null);
  readonly busy = input(false);
  /** The key of a setup that is waiting for its first code. */
  readonly setup = input<TotpSetup | null>(null);
  /** Shown once, right after turning TOTP on or replacing the codes. Never stored. */
  readonly recoveryCodes = input<string[] | null>(null);
  /** Already translated; shown inside whatever panel is open. */
  readonly error = input<string | null>(null);
  /** The status could not be read, so there is nothing to show yet: say so and offer to retry. */
  readonly loadFailed = input(false);

  readonly setupSubmit = output<string>();
  readonly confirmSubmit = output<string>();
  readonly regenerateSubmit = output<string>();
  readonly disableSubmit = output<{ password: string; code: string }>();
  /** Read the status again, after it failed. */
  readonly retry = output<void>();
  /** The side panel or the modal closed: the panel forgets the key and the codes. */
  readonly dismissed = output<void>();

  protected readonly flow = signal<Flow | null>(null);
  protected readonly drawerOpen = computed(() => this.flow() !== null);
  protected readonly disableOpen = signal(false);
  protected readonly password = signal('');
  protected readonly code = signal('');
  /** The person went past the key and is typing the first code. */
  protected readonly keyRead = signal(false);
  /** The person says the recovery codes are somewhere safe. */
  protected readonly saved = signal(false);
  /** Turning it off with a recovery code, for who lost the phone. */
  protected readonly disableWithRecovery = signal(false);

  /** Where the side panel stands, from what the panel handed down. */
  protected readonly stage = computed<'password' | 'key' | 'code' | 'codes'>(() => {
    if (this.recoveryCodes()) return 'codes';
    if (this.flow() === 'regenerate') return 'code';
    if (!this.setup()) return 'password';
    return this.keyRead() ? 'code' : 'key';
  });

  /**
   * The recovery codes are shown once and TOTP is already on when they appear, so the panel
   * cannot be closed (Esc, backdrop, the X) until the person says they were saved.
   */
  protected readonly drawerDismissable = computed(() => this.stage() !== 'codes' || this.saved());

  protected readonly canDisable = computed(
    () => !!this.password() && this.codeLooksRight(this.disableWithRecovery()),
  );

  protected readonly codesText = computed(() => (this.recoveryCodes() ?? []).join('\n'));
  protected readonly lowOnCodes = computed(() => {
    const status = this.status();
    return !!status?.enabled && status.recoveryCodesRemaining <= FEW_CODES;
  });

  constructor() {
    // Turning it off worked: the confirmation has nothing left to ask.
    effect(() => {
      const status = this.status();
      if (status && !status.enabled) {
        this.disableOpen.set(false);
        this.password.set('');
        this.code.set('');
      }
    });
    // The password is kept while it may still be wrong; once it was accepted it is dropped.
    effect(() => {
      if (this.setup()) this.password.set('');
    });
  }

  protected openEnable(): void {
    this.reset();
    this.flow.set('enable');
  }

  protected openRegenerate(): void {
    this.reset();
    this.flow.set('regenerate');
  }

  protected openDisable(): void {
    this.reset();
    this.disableOpen.set(true);
  }

  protected onDrawerOpen(open: boolean): void {
    if (open || !this.drawerDismissable()) return;
    this.finish();
  }

  protected onDisableOpen(open: boolean): void {
    this.disableOpen.set(open);
    if (!open) this.dismissed.emit();
  }

  protected submitPassword(): void {
    const password = this.password();
    if (!password.trim() || this.busy()) return;
    this.setupSubmit.emit(password);
  }

  protected submitCode(code: string = this.code()): void {
    if (code.length !== CODE_LENGTH || this.busy()) return;
    this.code.set('');
    if (this.flow() === 'regenerate') this.regenerateSubmit.emit(code);
    else this.confirmSubmit.emit(code);
  }

  protected submitDisable(): void {
    if (!this.canDisable() || this.busy()) return;
    const password = this.password();
    if (!password.trim()) return;
    this.disableSubmit.emit({ password, code: this.code() });
  }

  /** Switches between the code of the app and a recovery code in the confirmation. */
  protected toggleDisableMode(): void {
    this.disableWithRecovery.update(on => !on);
    this.code.set('');
  }

  protected updateDisableRecovery(value: string): void {
    this.code.set(tidyRecoveryCode(value));
  }

  /** Goes back to the key, for who typed it wrong into the app. The password is not asked again. */
  protected backToKey(): void {
    this.code.set('');
    this.keyRead.set(false);
  }

  /** Closes the side panel. The panel forgets the key and the codes. */
  protected finish(): void {
    this.flow.set(null);
    this.dismissed.emit();
  }

  private codeLooksRight(recovery: boolean): boolean {
    return recovery ? RECOVERY_CODE.test(this.code()) : this.code().length === CODE_LENGTH;
  }

  private reset(): void {
    this.password.set('');
    this.code.set('');
    this.saved.set(false);
    this.keyRead.set(false);
    this.disableWithRecovery.set(false);
  }
}
