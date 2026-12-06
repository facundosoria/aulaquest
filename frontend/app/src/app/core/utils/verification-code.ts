/**
 * How many digits the second-factor code has. The code field limits what can be typed or pasted
 * to this length, so it is the one place to change if the backend changes the code.
 */
export const VERIFICATION_CODE_LENGTH = 6;

/** One character a verification code can have: the backend only accepts digits. */
export const VERIFICATION_CODE_CHAR = /\d/;

/** A complete verification code. */
export const VERIFICATION_CODE = new RegExp(`^\\d{${VERIFICATION_CODE_LENGTH}}$`);
