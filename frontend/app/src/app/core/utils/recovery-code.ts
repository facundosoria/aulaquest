/** Letters or digits of a recovery code, without the optional hyphen. */
const RECOVERY_CODE_LENGTH = 10;
const RECOVERY_CODE_HALF = RECOVERY_CODE_LENGTH / 2;

/** A recovery code: ten letters or digits, with an optional hyphen in the middle. */
export const RECOVERY_CODE = new RegExp(
  `^[A-Za-z0-9]{${RECOVERY_CODE_HALF}}-?[A-Za-z0-9]{${RECOVERY_CODE_HALF}}$`,
);

/** The most a recovery code can have: its letters or digits and the optional hyphen. */
export const RECOVERY_CODE_MAX_LENGTH = RECOVERY_CODE_LENGTH + 1;

/** One character a recovery code can have. */
export const RECOVERY_CODE_CHAR = /[A-Za-z0-9-]/;

/** What was typed, without whitespace and in capitals, as the codes are printed. */
export function tidyRecoveryCode(value: string): string {
  return value.replace(/\s/g, '').toUpperCase();
}
