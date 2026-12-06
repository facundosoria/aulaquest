import { englishI18n, portugueseI18n, spanishI18n } from '../../../core/i18n/i18n-testing';
import { ChestWarning, ChestWarningCode } from './chest.models';
import {
  ChestWarningPrize,
  chestWarningCount,
  chestWarningCountText,
  chestWarningText,
  chestWarningTexts,
} from './chest-warning.text';

const PRIZES: readonly ChestWarningPrize[] = [
  { position: 0, name: 'Escudo Básico', rarity: 'COMMON' },
  { position: 1, name: 'Poción de Reanimación', rarity: 'EPIC' },
];

const BACKEND_MESSAGE = 'Texto del backend que nunca se muestra';

function warning(
  code: ChestWarningCode,
  extra: Partial<Pick<ChestWarning, 'prizePosition' | 'rarity'>> = {},
): ChestWarning {
  return { code, message: BACKEND_MESSAGE, ...extra };
}

describe('chestWarningText', () => {
  const es = spanishI18n();

  it('names the prize worth more than the chest', () => {
    expect(
      chestWarningText(warning('PRIZE_WORTH_MORE_THAN_CHEST', { prizePosition: 1 }), PRIZES, es),
    ).toBe('Poción de Reanimación vale más que el cofre.');
  });

  it('explains an average return above the price without naming a prize', () => {
    expect(chestWarningText(warning('AVERAGE_RETURN_ABOVE_PRICE'), PRIZES, es)).toBe(
      'En promedio, los premios del cofre valen más que su precio.',
    );
  });

  it('names the life prize lost at the life cap', () => {
    expect(chestWarningText(warning('LIFE_PRIZE_AT_CAP', { prizePosition: 1 }), PRIZES, es)).toBe(
      'Un alumno que ya tiene el tope de vidas pierde Poción de Reanimación si le sale.',
    );
  });

  it('names the rarity that has weight and no prizes', () => {
    expect(
      chestWarningText(warning('EMPTY_RARITY_WITH_WEIGHT', { rarity: 'LEGENDARY' }), PRIZES, es),
    ).toBe('La rareza Legendaria tiene peso pero ningún premio: no entra en el sorteo.');
  });

  it('names the prize and the rarity of a prize that cannot be drawn', () => {
    expect(
      chestWarningText(
        warning('PRIZE_CANNOT_BE_DRAWN', { prizePosition: 0, rarity: 'COMMON' }),
        PRIZES,
        es,
      ),
    ).toBe('Escudo Básico nunca sale en el sorteo: la rareza Común tiene peso 0.');
  });

  it("takes the prize's own rarity when the warning does not bring one", () => {
    expect(
      chestWarningText(warning('PRIZE_CANNOT_BE_DRAWN', { prizePosition: 1 }), PRIZES, es),
    ).toBe('Poción de Reanimación nunca sale en el sorteo: la rareza Épica tiene peso 0.');
  });

  it('names the prize whose offer is sold out', () => {
    expect(chestWarningText(warning('OFFER_SOLD_OUT', { prizePosition: 0 }), PRIZES, es)).toBe(
      'La oferta de Escudo Básico está agotada, pero el cofre sigue entregando el premio: ' +
        'el sorteo no descuenta stock.',
    );
  });

  it('uses the text without a name when the warning brings no position', () => {
    expect(chestWarningText(warning('PRIZE_WORTH_MORE_THAN_CHEST'), PRIZES, es)).toBe(
      'Un premio vale más que el cofre.',
    );
    expect(
      chestWarningText(warning('LIFE_PRIZE_AT_CAP', { prizePosition: null }), PRIZES, es),
    ).toBe('Un alumno que ya tiene el tope de vidas pierde el premio de vida si le sale.');
  });

  it('uses the text without a name when the position is not in the list', () => {
    for (const prizePosition of [2, -1, 99]) {
      expect(chestWarningText(warning('OFFER_SOLD_OUT', { prizePosition }), PRIZES, es)).toBe(
        'La oferta de un premio está agotada, pero el cofre lo sigue entregando: ' +
          'el sorteo no descuenta stock.',
      );
    }
  });

  it('uses the text without a name when the prize has no name yet', () => {
    const unnamed: readonly ChestWarningPrize[] = [{ position: 0, name: '  ' }];
    expect(
      chestWarningText(warning('PRIZE_WORTH_MORE_THAN_CHEST', { prizePosition: 0 }), unnamed, es),
    ).toBe('Un premio vale más que el cofre.');
  });

  it('uses the text without a rarity when it is missing or unknown', () => {
    expect(chestWarningText(warning('EMPTY_RARITY_WITH_WEIGHT'), PRIZES, es)).toBe(
      'Una rareza tiene peso pero ningún premio: no entra en el sorteo.',
    );
    const unknownRarity = {
      code: 'PRIZE_CANNOT_BE_DRAWN',
      message: BACKEND_MESSAGE,
      prizePosition: 5,
      rarity: 'MYTHIC',
    } as unknown as ChestWarning;
    expect(chestWarningText(unknownRarity, PRIZES, es)).toBe(
      'Un premio nunca sale en el sorteo: su rareza tiene peso 0.',
    );
  });

  it('shows a generic text, never the backend message, for an unknown code', () => {
    const unknown = { code: 'NEW_CODE', message: BACKEND_MESSAGE } as unknown as ChestWarning;
    const text = chestWarningText(unknown, PRIZES, es);
    expect(text).toBe(
      'Hay un aviso sobre la configuración de este cofre. Revisá los premios y los pesos.',
    );
    expect(text).not.toContain(BACKEND_MESSAGE);
  });

  it('never shows the backend message for a known code', () => {
    const codes: ChestWarningCode[] = [
      'PRIZE_WORTH_MORE_THAN_CHEST',
      'AVERAGE_RETURN_ABOVE_PRICE',
      'LIFE_PRIZE_AT_CAP',
      'EMPTY_RARITY_WITH_WEIGHT',
      'PRIZE_CANNOT_BE_DRAWN',
      'OFFER_SOLD_OUT',
    ];
    for (const code of codes) {
      const text = chestWarningText(
        warning(code, { prizePosition: 0, rarity: 'RARE' }),
        PRIZES,
        es,
      );
      expect(text).not.toContain(BACKEND_MESSAGE);
      expect(text).not.toContain('marketplace.');
    }
  });

  it('keeps a very long prize name whole', () => {
    const long = 'Poción '.repeat(40).trim();
    expect(
      chestWarningText(
        warning('PRIZE_WORTH_MORE_THAN_CHEST', { prizePosition: 0 }),
        [{ position: 0, name: long }],
        es,
      ),
    ).toBe(`${long} vale más que el cofre.`);
  });

  it('writes the texts in English and Portuguese', () => {
    const w = warning('PRIZE_CANNOT_BE_DRAWN', { prizePosition: 1, rarity: 'EPIC' });
    expect(chestWarningText(w, PRIZES, englishI18n())).toBe(
      'Poción de Reanimación can never be drawn: the Epic rarity has weight 0.',
    );
    expect(chestWarningText(w, PRIZES, portugueseI18n())).toBe(
      'Poción de Reanimación nunca sai no sorteio: a raridade Épica tem peso 0.',
    );
  });
});

describe('chestWarningTexts', () => {
  const es = spanishI18n();
  const LIFE_PRIZES: readonly ChestWarningPrize[] = [
    { position: 0, name: '1 vida', rarity: 'COMMON' },
    { position: 1, name: '2 vidas', rarity: 'RARE' },
    { position: 2, name: '5 vidas', rarity: 'LEGENDARY' },
  ];

  it('keeps the named text when a single life prize is at the cap', () => {
    expect(
      chestWarningTexts(
        [
          warning('PRIZE_WORTH_MORE_THAN_CHEST', { prizePosition: 2 }),
          warning('LIFE_PRIZE_AT_CAP', { prizePosition: 0 }),
        ],
        LIFE_PRIZES,
        es,
      ),
    ).toEqual([
      '5 vidas vale más que el cofre.',
      'Un alumno que ya tiene el tope de vidas pierde 1 vida si le sale.',
    ]);
  });

  it('shows two or more life prizes at the cap as one text, where the first one was', () => {
    expect(
      chestWarningTexts(
        [
          warning('LIFE_PRIZE_AT_CAP', { prizePosition: 0 }),
          warning('PRIZE_WORTH_MORE_THAN_CHEST', { prizePosition: 2 }),
          warning('LIFE_PRIZE_AT_CAP', { prizePosition: 1 }),
          warning('LIFE_PRIZE_AT_CAP', { prizePosition: 2 }),
        ],
        LIFE_PRIZES,
        es,
      ),
    ).toEqual([
      'Un alumno que ya tiene el tope de vidas no recibe vidas adicionales si le sale.',
      '5 vidas vale más que el cofre.',
    ]);
  });

  it('writes the grouped text in English and Portuguese', () => {
    const warnings = [
      warning('LIFE_PRIZE_AT_CAP', { prizePosition: 0 }),
      warning('LIFE_PRIZE_AT_CAP', { prizePosition: 1 }),
    ];
    expect(chestWarningTexts(warnings, LIFE_PRIZES, englishI18n())).toEqual([
      'A student already at the life cap gets no extra lives if one of them is drawn.',
    ]);
    expect(chestWarningTexts(warnings, LIFE_PRIZES, portugueseI18n())).toEqual([
      'Um aluno que já está no limite de vidas não recebe vidas adicionais se sair um deles.',
    ]);
  });

  it('returns nothing for a chest without warnings', () => {
    expect(chestWarningTexts([], LIFE_PRIZES, es)).toEqual([]);
  });
});

describe('chestWarningCount', () => {
  it('counts every warning when at most one life prize is at the cap', () => {
    expect(chestWarningCount([])).toBe(0);
    expect(
      chestWarningCount([
        warning('AVERAGE_RETURN_ABOVE_PRICE'),
        warning('LIFE_PRIZE_AT_CAP', { prizePosition: 0 }),
      ]),
    ).toBe(2);
  });

  it('counts the life prizes at the cap as one, as chestWarningTexts shows them', () => {
    const warnings = [
      warning('AVERAGE_RETURN_ABOVE_PRICE'),
      warning('LIFE_PRIZE_AT_CAP', { prizePosition: 0 }),
      warning('LIFE_PRIZE_AT_CAP', { prizePosition: 1 }),
      warning('LIFE_PRIZE_AT_CAP', { prizePosition: 2 }),
    ];
    expect(chestWarningCount(warnings)).toBe(2);
    expect(chestWarningCount(warnings)).toBe(chestWarningTexts(warnings, [], spanishI18n()).length);
  });
});

describe('chestWarningCountText', () => {
  it('uses the singular only for exactly one warning', () => {
    const es = spanishI18n();
    expect(chestWarningCountText(1, es)).toBe('1 aviso');
    expect(chestWarningCountText(3, es)).toBe('3 avisos');
    expect(chestWarningCountText(12, es)).toBe('12 avisos');
  });

  it('follows the active language', () => {
    expect(chestWarningCountText(1, englishI18n())).toBe('1 warning');
    expect(chestWarningCountText(2, englishI18n())).toBe('2 warnings');
    expect(chestWarningCountText(1, portugueseI18n())).toBe('1 aviso');
    expect(chestWarningCountText(2, portugueseI18n())).toBe('2 avisos');
  });
});
