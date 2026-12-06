import { AbstractControl, ValidationErrors } from '@angular/forms';

/**
 * Client-side checks are UX only; users-service is the authority (`AccountFieldLimits`).
 * The legajo limit is the same. The names limit is a product decision, stricter than the
 * service's `MAX_NAMES` (100): see docs/SPEC-invitation-registration.md.
 */
export const NAMES_MAX_LENGTH = 25;
export const LEGAJO_MAX_LENGTH = 20;

/**
 * Shortest password users-service accepts (`PasswordPolicy.MIN_CHARACTERS`). Every form and every
 * hint reads it from here, so a change in the service is one edit in the front.
 */
export const PASSWORD_MIN_LENGTH = 12;

/**
 * The character classes the password forms ask for: a lowercase, an uppercase and a digit. It is a
 * rule of the front: `PasswordPolicy` in users-service only asks for the length, the 72 bytes and
 * a password that is not a common one.
 */
export const PASSWORD_PATTERN = /^(?=.*[a-z])(?=.*[A-Z])(?=.*\d).+$/;

/** BCrypt stops at 72 bytes (`PasswordPolicy`), and an accented letter takes more than one. */
const PASSWORD_MAX_BYTES = 72;

/**
 * Not a native `maxlength`: that one cuts a pasted password without saying so, and the person
 * would keep the full one in their password manager.
 */
export function passwordFitsLimit(control: AbstractControl<string>): ValidationErrors | null {
  const bytes = new TextEncoder().encode(control.value.trim()).length;
  return bytes > PASSWORD_MAX_BYTES ? { passwordTooLong: true } : null;
}
