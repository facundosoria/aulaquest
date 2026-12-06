import { describe, expect, it } from 'vitest';

import { TestCard } from './test-card.model';
import {
  calculateEvenClassPoints,
  findAvailableClassesWithFreeMethods,
  nameFromClass,
} from './class-distribution';

describe('class-distribution', () => {
  it('formats readable names from class names and test files', () => {
    expect(nameFromClass('SumaTest', 'Prueba')).toBe('Suma');
    expect(nameFromClass('BasicDijkstraTest', 'Prueba')).toBe('Basic dijkstra');
    expect(nameFromClass('grafo.test.js', 'Prueba')).toBe('Grafo');
    expect(nameFromClass('Test', 'Prueba')).toBe('Test');
    expect(nameFromClass('.test.js', 'Prueba')).toBe('Prueba');
  });

  it('filters classes to only those with free methods not used by existing cards', () => {
    const classes: Record<string, readonly string[]> = {
      'ar.edu.utn.SumaTest': ['m1', 'm2'],
      'ar.edu.utn.RestaTest': ['m3'],
      'ar.edu.utn.MultiTest': ['m4', 'm5'],
    };

    const existingCards: TestCard[] = [
      {
        uid: 'c-1',
        typeId: 'methods',
        name: 'Prueba',
        id: 'p1',
        idEdited: false,
        points: 30,
        scoring: 'proportional',
        visibility: 'tests',
        className: 'ar.edu.utn.RestaTest',
        methods: ['m3'],
        collapsed: false,
      },
      {
        uid: 'c-2',
        typeId: 'methods',
        name: 'Prueba 2',
        id: 'p2',
        idEdited: false,
        points: 30,
        scoring: 'proportional',
        visibility: 'tests',
        className: 'ar.edu.utn.SumaTest',
        methods: ['m1'],
        collapsed: false,
      },
    ];

    const available = findAvailableClassesWithFreeMethods(classes, existingCards);

    expect(available).toEqual([
      {
        className: 'ar.edu.utn.SumaTest',
        freeMethods: ['m2'],
        totalMethods: 2,
      },
      {
        className: 'ar.edu.utn.MultiTest',
        freeMethods: ['m4', 'm5'],
        totalMethods: 2,
      },
    ]);
  });

  it('does not offer a class already claimed whole by a non-methods card', () => {
    const classes: Record<string, readonly string[]> = {
      'ar.edu.utn.SumaTest': ['m1', 'm2'],
      'ar.edu.utn.RestaTest': ['m3'],
    };
    const wholeClassCard: TestCard = {
      uid: 'c-1',
      typeId: 'class',
      name: 'Suma',
      id: 'suma',
      idEdited: false,
      points: 50,
      scoring: 'proportional',
      visibility: 'tests',
      className: 'ar.edu.utn.SumaTest',
      methods: [],
      collapsed: false,
    };

    expect(findAvailableClassesWithFreeMethods(classes, [wholeClassCard])).toEqual([
      { className: 'ar.edu.utn.RestaTest', freeMethods: ['m3'], totalMethods: 1 },
    ]);
  });

  it('does not offer a class claimed whole by a methods card without methods', () => {
    const classes: Record<string, readonly string[]> = { 'ar.edu.utn.SumaTest': ['m1', 'm2'] };
    const emptyMethodsCard: TestCard = {
      uid: 'c-1',
      typeId: 'methods',
      name: 'Suma',
      id: 'suma',
      idEdited: false,
      points: 50,
      scoring: 'proportional',
      visibility: 'tests',
      className: 'ar.edu.utn.SumaTest',
      methods: [],
      collapsed: false,
    };

    expect(findAvailableClassesWithFreeMethods(classes, [emptyMethodsCard])).toEqual([]);
  });

  it('distributes remaining points evenly across picked classes with remainder', () => {
    // Current total is 40 points, so 60 points remain. 4 classes picked: 60 / 4 = 15 each.
    expect(calculateEvenClassPoints(40, 4)).toEqual([15, 15, 15, 15]);

    // Current total 90 points, so 10 points remain. 3 classes picked, in cents -> [3.34, 3.33, 3.33].
    expect(calculateEvenClassPoints(90, 3)).toEqual([3.34, 3.33, 3.33]);

    // Already 100 points, 2 picked: base is 1 point minimum each -> [1, 1].
    expect(calculateEvenClassPoints(100, 2)).toEqual([1, 1]);

    // Cents: 66.67 used and 1 new class -> the rest is exactly 33.33.
    expect(calculateEvenClassPoints(66.67, 1)).toEqual([33.33]);

    // Nothing used and 3 classes -> the leftover cent goes to the first one.
    expect(calculateEvenClassPoints(0, 3)).toEqual([33.34, 33.33, 33.33]);

    // The picked classes always complete exactly 100.
    for (const [used, picked] of [
      [12.5, 7],
      [33.33, 4],
      [0, 6],
      [66.67, 2],
      [40, 4],
    ]) {
      const total = used + calculateEvenClassPoints(used, picked).reduce((a, b) => a + b, 0);
      expect(Math.round(total * 100)).toBe(10000);
    }

    // 0 picked: empty array.
    expect(calculateEvenClassPoints(50, 0)).toEqual([]);
  });
});
