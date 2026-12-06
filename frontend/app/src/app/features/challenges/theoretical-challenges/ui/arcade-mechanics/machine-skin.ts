/**
 * The look a student's machine gets in the arcade: one skin for the typewriter
 * (short answers), shared by the calculator through its casing.
 */
export type MachineSkin = 'classic' | 'wood' | 'chrome' | 'jade';

/** The calculator's case: plastic, wood or chrome. */
export type CalculatorCasing = 'plastic' | 'wood' | 'chrome';

/**
 * Where the machine art lives (see the mechanics CREDITS.md). The typewriter
 * layers are under `typewriter/<skin>/`.
 */
export const MECHANICS_ART = 'assets/theoretical-challenges/arcade/mechanics';

/**
 * The calculator has no jade or classic case in the prototype: those skins
 * fall back to plastic, so every skin still has a calculator.
 */
export function calculatorCasing(skin: MachineSkin): CalculatorCasing {
  switch (skin) {
    case 'wood':
      return 'wood';
    case 'chrome':
      return 'chrome';
    default:
      return 'plastic';
  }
}
