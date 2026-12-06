import { describe, expect, it } from 'vitest';

import { assessPassword } from './password-scorer';

describe('assessPassword', () => {
  it('scores nothing for an empty password', () => {
    expect(assessPassword('')).toEqual({ score: 0, bits: 0, reason: null });
  });

  describe('explains weak passwords by the habit behind them', () => {
    it.each([
      ['Juan123456789', 'sequence'],
      ['Abcdef1234Zq', 'sequence'],
      ['Hola9876543210', 'sequence'],
      ['Juan11111111', 'repeat'],
      ['Qwertyuiop12', 'keyboard'],
      ['asdfghjkl;Aa1', 'keyboard'],
      ['Password123456', 'common'],
      ['P4ssw0rd!', 'common'],
      ['Boca2024!', 'common'],
      ['Hunter2Hunter2', 'block'],
      ['Password1Password1', 'block'],
      ['Messi10Messi10', 'block'],
    ])('%s → %s', (password, reason) => {
      const { score, reason: found } = assessPassword(password);
      expect(found).toBe(reason);
      expect(score).toBeLessThanOrEqual(1);
    });
  });

  describe('does not blame passwords that are mostly unpredictable', () => {
    it.each([
      'Tr0ub4dor&3xK9',
      'correct-Horse-battery',
      'Zq9!kP2x7LmN',
      'Zq9!kP2x7LmN1234',
      // a pattern is fine when most of the password is not made of it
      'MaximilianoPerez1234',
      'Kv83mXp2Wq71',
      // letters and digits never form one sequence
      'Xk8!d9e0fQz2',
    ])('%s', password => {
      const { score, reason } = assessPassword(password);
      expect(reason).toBeNull();
      expect(score).toBeGreaterThanOrEqual(3);
    });
  });

  describe('grades by guessing effort, not by ticked boxes', () => {
    it('no longer calls every policy-compliant password very strong', () => {
      expect(assessPassword('Juanperez123A').score).toBe(2);
      expect(assessPassword('Hunter2Hunter2').score).toBe(0);
      expect(assessPassword('Contraseña123A').score).toBeLessThanOrEqual(1);
    });

    it('rates a random password by the alphabet it draws from', () => {
      expect(assessPassword('Zq9!kP2x7LmN').bits).toBeGreaterThan(
        assessPassword('Kv83mXp2Wq71').bits,
      );
    });

    it('credits length', () => {
      expect(assessPassword('Zq9!kP2x7LmNvB4#').bits).toBeGreaterThan(
        assessPassword('Zq9!kP2x7LmN').bits,
      );
    });

    it('prices a capital first letter, a number and a symbol at the end as a habit', () => {
      const plain = assessPassword('boca');
      const dressed = assessPassword('Boca2024!');
      expect(dressed.score).toBe(0);
      expect(dressed.bits - plain.bits).toBeLessThan(20);
    });

    it('sees through look-alike digits and accents', () => {
      expect(assessPassword('P@$$w0rd').reason).toBe('common');
      expect(assessPassword('Contraseña1').reason).toBe('common');
    });

    it('treats digits before a final symbol as the usual ending', () => {
      const dressed = assessPassword('Zq9kPxLm12!');
      const cheap = assessPassword('Boca12!');
      expect(cheap.score).toBe(0);
      expect(dressed.bits).toBeLessThan(assessPassword('Zq9kPxLm1x2y').bits);
    });

    it('scores only the first 128 characters, so a huge paste stays cheap', () => {
      const huge =
        'Zq9!kP2x7LmNvB4#nT8$wR6%yU3&hJ5^cF1*dG0(eS7)aM2+bX9=iO4~lQ6_rW8-tY3;uE5:pA1,'.repeat(2000);
      const started = performance.now();
      const result = assessPassword(huge);
      expect(performance.now() - started).toBeLessThan(500);
      expect(result.score).toBeLessThanOrEqual(4);
    });

    it('still sees a repetition that runs past the analysed length', () => {
      for (const unit of ['Password1', 'Qwerty123']) {
        for (const times of [8, 10, 22]) {
          const result = assessPassword(unit.repeat(times));
          expect(result.score, `${unit} x${times}`).toBeLessThanOrEqual(1);
          expect(result.reason, `${unit} x${times}`).not.toBeNull();
        }
      }
    });

    it('analyses a very long password without losing the rest', () => {
      const long =
        'Zq9!kP2x7LmNvB4#nT8$wR6%yU3&hJ5^cF1*dG0(eS7)aM2+bX9=iO4~lQ6_rW8-tY3;uE5:pA1,oI7.zK2/';
      expect(assessPassword(long).score).toBe(4);
      expect(assessPassword(long).bits).toBeGreaterThan(assessPassword(long.slice(0, 40)).bits);
    });
  });

  describe('words about the user', () => {
    it('flags a password built on the name or the email', () => {
      const result = assessPassword('Tomas.Garcia2003', ['Tomas', 'García', 'usuario53@example.com']);
      expect(result.reason).toBe('personal');
      expect(result.score).toBe(0);
    });

    it('takes only the local part of an e-mail, not its domain', () => {
      const without = assessPassword('Recomendado-Xk9');
      expect(assessPassword('Recomendado-Xk9', ['usuario54@example.com'])).toEqual(without);
      expect(assessPassword('Recomendado-Xk9', ['usuario55@example.com'])).toEqual(without);
      expect(assessPassword('Juan.Perez2003', ['usuario56@example.com']).reason).toBe('personal');
    });

    it('ignores short fragments and leaves other passwords alone', () => {
      const without = assessPassword('Zq9!kP2x7LmN');
      const withInputs = assessPassword('Zq9!kP2x7LmN', ['Al', 'Tomas']);
      expect(withInputs).toEqual(without);
    });
  });
});
