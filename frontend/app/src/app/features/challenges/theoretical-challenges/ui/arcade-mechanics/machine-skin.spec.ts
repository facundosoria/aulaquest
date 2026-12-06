import { calculatorCasing } from './machine-skin';

describe('calculatorCasing', () => {
  it('gives the wood skin a wood calculator and the chrome skin a chrome one', () => {
    expect(calculatorCasing('wood')).toBe('wood');
    expect(calculatorCasing('chrome')).toBe('chrome');
  });

  it('gives the classic and jade skins a plastic calculator', () => {
    expect(calculatorCasing('classic')).toBe('plastic');
    expect(calculatorCasing('jade')).toBe('plastic');
  });
});
