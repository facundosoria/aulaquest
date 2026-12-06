import { StudentQuestion } from '../../data-access/student-attempt.models';
import {
  blankAnswerText,
  blankCountOf,
  clozeComplete,
  isChosen,
  orderingItems,
  placedPlank,
  savedOrder,
  Station,
  stationOf as stationWithWords,
  stopAtBlocked,
  withCollected,
  withDelivery,
  withPlank,
} from './walkway-stations';

const WORDS = { true: 'Verdadero', false: 'Falso' };
const stationOf = (question: StudentQuestion): Station | null => stationWithWords(question, WORDS);

describe('walkway stations', () => {
  const question = (type: string, payload: unknown): StudentQuestion => ({
    itemVersionId: 1,
    statement: '¿?',
    type,
    points: 0,
    payload,
  });

  it('turns a true or false into one checkpoint with two options', () => {
    expect(stationOf(question('TRUE_FALSE', {}))?.spots).toEqual([
      {
        kind: 'door',
        letter: '',
        label: '',
        response: undefined,
        options: [
          { letter: 'V', label: 'Verdadero', response: { value: true } },
          { letter: 'F', label: 'Falso', response: { value: false } },
        ],
      },
    ]);
  });

  it('turns a single answer multiple choice into one checkpoint for every option', () => {
    expect(stationOf(question('MULTIPLE_CHOICE', { options: ['a', 'b', 'c'] }))?.mechanic).toBe(
      'DOORS',
    );
    expect(
      stationOf(question('MULTIPLE_CHOICE', { options: ['a', 'b', 'c', 'd', 'e'] }))?.spots.length,
    ).toBe(1);
    expect(
      stationOf(question('MULTIPLE_CHOICE', { options: ['a', 'b'], multipleAnswers: true })),
    ).toBeNull();
  });

  it('turns a missing word into one short bridge per gap: its planks, then its hole', () => {
    const station = stationOf(
      question('MISSING_WORD', {
        text: '___ y ___',
        gaps: [{ options: ['x'] }, { options: ['y', 'z'] }],
      }),
    );

    expect(station?.mechanic).toBe('BRIDGE');
    expect(station?.spots).toEqual([
      { kind: 'plank', gap: 0, option: 0, label: 'x' },
      { kind: 'hole', gap: 0 },
      { kind: 'plank', gap: 1, option: 0, label: 'y' },
      { kind: 'plank', gap: 1, option: 1, label: 'z' },
      { kind: 'hole', gap: 1 },
    ]);
  });

  it('stops a move at the edge of an empty hole, from either side', () => {
    const hole = [{ from: 50, to: 70 }];

    expect(stopAtBlocked(0, 100, hole)).toBe(50);
    expect(stopAtBlocked(100, 0, hole)).toBe(70);
    expect(stopAtBlocked(50, 100, hole)).toBe(50);
    expect(stopAtBlocked(70, 0, hole)).toBe(70);
  });

  it('lets a move go on when the hole is not in its way', () => {
    const hole = [{ from: 50, to: 70 }];

    expect(stopAtBlocked(0, 40, hole)).toBe(40);
    expect(stopAtBlocked(100, 80, hole)).toBe(80);
    expect(stopAtBlocked(0, -10, hole)).toBe(-10);
    expect(stopAtBlocked(100, 200, hole)).toBe(200);
  });

  it('lets a player already inside a hole walk out on either side', () => {
    const hole = [{ from: 50, to: 70 }];

    expect(stopAtBlocked(60, 100, hole)).toBe(100);
    expect(stopAtBlocked(60, 0, hole)).toBe(0);
  });

  it('stops at the first of two holes in a row, and between them at the next one', () => {
    const holes = [
      { from: 50, to: 70 },
      { from: 100, to: 120 },
    ];

    expect(stopAtBlocked(0, 200, holes)).toBe(50);
    expect(stopAtBlocked(75, 200, holes)).toBe(100);
    expect(stopAtBlocked(75, 0, holes)).toBe(70);
    expect(stopAtBlocked(200, 0, holes)).toBe(120);
    expect(stopAtBlocked(130, 0, holes)).toBe(120);
  });

  it('keeps the dialog for a missing word that does not fit on a bridge', () => {
    const mismatched = { text: 'solo ___', gaps: [{ options: ['a'] }, { options: ['b'] }] };
    const tooMany = { text: '___', gaps: [{ options: ['a', 'b', 'c', 'd', 'e'] }] };
    expect(stationOf(question('MISSING_WORD', mismatched))).toBeNull();
    expect(stationOf(question('MISSING_WORD', tooMany))).toBeNull();
    expect(stationOf(question('MATCHING', { left: ['a'], right: ['b'] }))).toBeNull();
  });

  it('builds a bridge of any number of holes, each with its planks first', () => {
    const gaps = Array.from({ length: 8 }, () => ({ options: ['a', 'b'] }));
    const station = stationOf(question('MISSING_WORD', { text: '___ '.repeat(8), gaps }));

    expect(station?.mechanic).toBe('BRIDGE');
    expect(station?.spots.filter(spot => spot.kind === 'hole').length).toBe(8);
    expect(station?.spots.filter(spot => spot.kind === 'plank').length).toBe(16);
  });

  it('reads and writes the plank of each hole in the dialog shape', () => {
    expect(placedPlank({ selectedIndexes: [2, -1] }, 0)).toBe(2);
    expect(placedPlank(undefined, 1)).toBe(-1);
    expect(withPlank(undefined, 2, 1, 0)).toEqual({ selectedIndexes: [-1, 0] });
    expect(withPlank({ selectedIndexes: [-1, 0] }, 2, 1, -1)).toBeUndefined();
  });

  it('turns an ordering into one scroll per element and an altar, up to six distinct ones', () => {
    const station = stationOf(question('ORDERING', { items: ['a', 'b', 'c'] }));

    expect(station?.mechanic).toBe('SCROLLS');
    expect(station?.spots.map(spot => spot.kind)).toEqual(['scroll', 'scroll', 'scroll', 'altar']);
    expect(orderingItems(question('ORDERING', { items: ['a', 'a'] }))).toBeNull();
    expect(
      orderingItems(question('ORDERING', { items: ['1', '2', '3', '4', '5', '6', '7'] })),
    ).toBeNull();
  });

  it('completes a collected order with the rest as they lie, and nothing collected is no answer', () => {
    const items = ['push', 'add', 'commit'];
    expect(withCollected(items, ['commit'])).toEqual({ order: ['commit', 'push', 'add'] });
    expect(withCollected(items, [])).toBeUndefined();
    expect(savedOrder({ order: ['add', 'commit', 'push'] }, items)).toEqual([
      'add',
      'commit',
      'push',
    ]);
    expect(savedOrder({ order: ['add'] }, items)).toEqual([]);
  });

  it('turns an open answer into a lectern of its own', () => {
    expect(stationOf(question('OPEN_ANSWER', {}))).toEqual({
      mechanic: 'LECTERN',
      spots: [],
    });
  });

  it('turns a matching into crates and then pedestals, with at least as many pedestals', () => {
    const fits = { left: ['a', 'b'], right: ['x', 'y', 'z'] };
    expect(stationOf(question('MATCHING', fits))?.spots.map(spot => spot.kind)).toEqual([
      'item',
      'item',
      'pedestal',
      'pedestal',
      'pedestal',
    ]);
    expect(stationOf(question('RANDOM_MATCHING', fits))?.mechanic).toBe('DELIVERY');
    expect(
      stationOf(question('MATCHING', { left: ['a', 'b', 'c'], right: ['x', 'y'] })),
    ).toBeNull();
  });

  it('keeps one crate per pedestal, and no pair is no answer', () => {
    const one = { pairs: [{ left: 'a', right: 'x' }] };
    expect(withDelivery(one, 'b', 'x')).toEqual({ pairs: [{ left: 'b', right: 'x' }] });
    expect(withDelivery(one, 'a', 'y')).toEqual({ pairs: [{ left: 'a', right: 'y' }] });
    expect(withDelivery(one, 'a', '')).toBeUndefined();
  });

  it('gives a calculator to a calculated question, as to a numeric one', () => {
    for (const type of ['CALCULATED', 'CALCULATED_SIMPLE']) {
      expect(stationOf(question(type, { values: { b: 7 } }))).toEqual({
        mechanic: 'CALCULATOR',
        spots: [],
      });
    }
  });

  it('turns a calculated multiple choice into one checkpoint with formatted options', () => {
    const station = stationOf(
      question('CALCULATED_MULTIPLE_CHOICE', { values: { b: 7 }, options: [12.5, 9, 14, 16] }),
    );

    expect(station?.mechanic).toBe('DOORS');
    expect(station?.spots).toEqual([
      {
        kind: 'door',
        letter: '',
        label: '',
        response: undefined,
        options: [
          { letter: 'A', label: '12,50', response: { selectedIndex: 0 } },
          { letter: 'B', label: '9,00', response: { selectedIndex: 1 } },
          { letter: 'C', label: '14,00', response: { selectedIndex: 2 } },
          { letter: 'D', label: '16,00', response: { selectedIndex: 3 } },
        ],
      },
    ]);
  });

  it('turns a cloze with the four subtypes into the spots of each blank, in order', () => {
    const station = stationOf(
      question('CLOZE', {
        text: 'a ___ b ___ c ___ d ___',
        blanks: [
          { type: 'MULTIPLE_CHOICE', payload: { options: ['x', 'y'] } },
          { type: 'TRUE_FALSE', payload: {} },
          { type: 'SHORT_ANSWER', payload: {} },
          { type: 'NUMERIC', payload: {} },
        ],
      }),
    );

    expect(station?.mechanic).toBe('CLOZE');
    expect(station?.spots).toEqual([
      { kind: 'door', letter: 'A', label: 'x', response: { selectedIndex: 0 }, gap: 0 },
      { kind: 'door', letter: 'B', label: 'y', response: { selectedIndex: 1 }, gap: 0 },
      { kind: 'door', letter: 'V', label: 'Verdadero', response: { value: true }, gap: 1 },
      { kind: 'door', letter: 'F', label: 'Falso', response: { value: false }, gap: 1 },
      { kind: 'typewriter', gap: 2 },
      { kind: 'calculator', gap: 3 },
    ]);
  });

  it('walks a cloze of any number of blanks, one spot after the other', () => {
    const blank = { type: 'NUMERIC', payload: {} };
    const blanks = Array.from({ length: 12 }, () => blank);
    const station = stationOf(question('CLOZE', { text: '___ '.repeat(12), blanks }));

    expect(station?.mechanic).toBe('CLOZE');
    expect(station?.spots.length).toBe(12);
  });

  it('keeps the dialog for a cloze with a subtype not walkable, or with blanks that do not match', () => {
    const blank = { type: 'NUMERIC', payload: {} };
    expect(
      stationOf(
        question('CLOZE', {
          text: '___ ___',
          blanks: [blank, { type: 'LONG_ANSWER', payload: {} }],
        }),
      ),
    ).toBeNull();
    expect(
      stationOf(
        question('CLOZE', { text: '___', blanks: [{ type: 'NUMERIC', payload: {} }, blank] }),
      ),
    ).toBeNull();
  });

  it('tells a door from the blank it answers, and the blanks answered', () => {
    const door = {
      kind: 'door',
      letter: 'V',
      label: 'Verdadero',
      response: { value: true },
      gap: 1,
    } as const;
    const response = { blanks: [{ index: 1, response: { value: true } }] };

    expect(isChosen(door, response)).toBe(true);
    expect(isChosen(door, { blanks: [{ index: 0, response: { value: true } }] })).toBe(false);
    expect(clozeComplete(response, 2)).toBe(false);
    expect(
      clozeComplete(
        {
          blanks: [
            { index: 0, response: { value: true } },
            { index: 1, response: { value: false } },
          ],
        },
        2,
      ),
    ).toBe(true);
    expect(
      blankCountOf(
        stationOf(
          question('CLOZE', {
            text: '___ ___',
            blanks: [
              { type: 'NUMERIC', payload: {} },
              { type: 'NUMERIC', payload: {} },
            ],
          }),
        )!.spots,
      ),
    ).toBe(2);
  });

  it('shows the answer of each blank as the sign does', () => {
    const options = { payload: { options: ['JVM', 'CLR'] } };
    expect(blankAnswerText(options, { selectedIndex: 1 })).toBe('CLR');
    expect(blankAnswerText({}, { value: false }, WORDS)).toBe('Falso');
    expect(blankAnswerText({}, { value: 3.5 })).toBe('3,5');
    expect(blankAnswerText({}, { answer: 'O(n)' })).toBe('O(n)');
    expect(blankAnswerText({}, undefined)).toBeNull();
  });
});
