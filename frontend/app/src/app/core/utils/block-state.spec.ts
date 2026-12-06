import { BlockState, blockStateOf } from './block-state';

describe('blockStateOf', () => {
  const request = (
    error: unknown,
    isLoading: boolean,
    hasValue: boolean,
  ): Parameters<typeof blockStateOf>[0] => ({
    error: (): unknown => error,
    isLoading: (): boolean => isLoading,
    hasValue: (): boolean => hasValue,
  });

  const CASES: readonly (readonly [
    string,
    Parameters<typeof blockStateOf>[0],
    boolean,
    BlockState,
  ])[] = [
    ['no request (the role cannot read it)', undefined, false, 'ready'],
    ['a failed request', request(new Error('x'), false, false), false, 'error'],
    ['a failed reload with nothing kept', request(new Error('x'), false, true), false, 'error'],
    ['a failed reload that keeps older data', request(new Error('x'), false, false), true, 'ready'],
    ['the first read', request(undefined, true, false), false, 'loading'],
    ['a reload with the old value on screen', request(undefined, true, true), false, 'ready'],
    ['a reload that keeps older data', request(undefined, true, false), true, 'ready'],
    ['an idle request', request(undefined, false, false), false, 'ready'],
  ];

  for (const [name, input, kept, expected] of CASES) {
    it(`blockStateOf_${name.replaceAll(' ', '_')}_returns_${expected}`, () => {
      // GIVEN / WHEN / THEN
      expect(blockStateOf(input, kept)).toBe(expected);
    });
  }
});
