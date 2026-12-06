import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { GenericProgress } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { assessPassword } from './password-scorer';

const LEVEL_KEYS = ['veryWeak', 'weak', 'fair', 'strong', 'veryStrong'] as const;
const LEVEL_TONES = ['danger', 'danger', 'gold', 'primary', 'success'] as const;

/**
 * Visual meter for how hard a password is to guess (see `assessPassword`). It also warns about
 * easy-to-guess passwords and says why, but never blocks them: the user may keep theirs. The
 * policy itself is enforced by PASSWORD_VALIDATORS in the forms.
 */
@Component({
  selector: 'app-password-strength',
  standalone: true,
  imports: [GenericProgress, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './password-strength.html',
  styleUrl: './password-strength.css',
})
export class PasswordStrength {
  readonly password = input('');
  /** What the person typed elsewhere in the form (name, email...): a password built on it is weak. */
  readonly userInputs = input<readonly string[]>([]);

  private readonly assessment = computed(() => assessPassword(this.password(), this.userInputs()));

  protected readonly predictableReason = computed(() => this.assessment().reason);

  protected readonly score = computed(() => this.assessment().score);

  protected readonly tone = computed(() => LEVEL_TONES[this.score()]);

  protected readonly levelKey = computed(() => `auth.passwordStrength.${LEVEL_KEYS[this.score()]}`);
}
