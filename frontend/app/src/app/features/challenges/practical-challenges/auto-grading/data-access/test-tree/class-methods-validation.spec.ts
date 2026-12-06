import { TEST_CLASSES } from './testing/test-classes.fixture';
import { countClassMethodsErrors, validateClassMethods } from './class-methods-validation';

const TREE = { status: 'tree' as const, classes: TEST_CLASSES };
const MANUAL = { status: 'manual' as const, classes: [] };
const BASIC = 'ar.edu.utn.dijkstra.BasicDijkstraTest';

describe('validateClassMethods', () => {
  it('accepts a class of the tree with one of its methods', () => {
    const errors = validateClassMethods(
      { typeId: 'methods', className: BASIC, methods: ['testGrafoVacio'] },
      TREE,
    );

    expect(errors).toEqual({ className: null, methods: [] });
    expect(countClassMethodsErrors(errors)).toBe(0);
  });

  it('requires at least one method on a methods card', () => {
    const errors = validateClassMethods({ typeId: 'methods', className: BASIC, methods: [] }, TREE);

    expect(errors.methods).toEqual([{ code: 'required' }]);
  });

  it('ignores the methods of a whole-class card', () => {
    const errors = validateClassMethods({ typeId: 'class', className: BASIC, methods: [] }, TREE);

    expect(errors).toEqual({ className: null, methods: [] });
  });

  it('flags a class that is no longer in the tree', () => {
    const errors = validateClassMethods(
      { typeId: 'class', className: 'ar.edu.utn.Gone', methods: [] },
      TREE,
    );

    expect(errors.className).toBe('notInTree');
  });

  it('requires a class', () => {
    expect(
      validateClassMethods({ typeId: 'class', className: '', methods: [] }, MANUAL).className,
    ).toBe('required');
  });

  it('validates typed names like the Sandbox in manual mode', () => {
    const errors = validateClassMethods(
      { typeId: 'methods', className: 'ar.edu.9utn.Foo', methods: ['ok', 'class', 'ok'] },
      MANUAL,
    );

    expect(errors.className).toBe('invalid');
    expect(errors.methods).toEqual([
      { code: 'invalidName', name: 'class' },
      { code: 'duplicate', name: 'ok' },
    ]);
    expect(countClassMethodsErrors(errors)).toBe(3);
  });

  it('flags more than 100 methods on one card', () => {
    const methods = Array.from({ length: 101 }, (_, index) => `m${index}`);
    const errors = validateClassMethods({ typeId: 'methods', className: 'Foo', methods }, MANUAL);

    expect(errors.methods).toEqual([{ code: 'tooMany' }]);
  });
});

describe('validateClassMethods with Vitest selectors', () => {
  const VITEST_TREE = {
    status: 'tree' as const,
    classes: [
      {
        name: 'src/sum.spec.ts',
        methods: ['sums two numbers', 'keeps the sign'],
        component: 'web',
      },
    ],
  };

  it('accepts a component test file and one of its titles', () => {
    const errors = validateClassMethods(
      { typeId: 'methods', className: 'src/sum.spec.ts', methods: ['sums two numbers'] },
      VITEST_TREE,
      'vitest',
    );

    expect(errors).toEqual({ className: null, methods: [] });
  });

  it('accepts a typed test file path in manual mode', () => {
    expect(
      validateClassMethods(
        { typeId: 'class', className: 'src/sum.spec.ts', methods: [] },
        MANUAL,
        'vitest',
      ).className,
    ).toBeNull();
  });

  it('refuses a typed name that is not a test file path', () => {
    expect(
      validateClassMethods(
        { typeId: 'class', className: 'src/sum.ts', methods: [] },
        MANUAL,
        'vitest',
      ).className,
    ).toBe('invalid');
  });

  it('keeps a test title with spaces and refuses a blank one', () => {
    const errors = validateClassMethods(
      { typeId: 'methods', className: 'src/sum.spec.ts', methods: ['sums two numbers', ' '] },
      VITEST_TREE,
      'vitest',
    );

    expect(errors.methods).toEqual([{ code: 'invalidName', name: ' ' }]);
  });

  it('keeps the Java rules when no selector kind is given', () => {
    expect(
      validateClassMethods({ typeId: 'class', className: 'src/sum.spec.ts', methods: [] }, MANUAL)
        .className,
    ).toBe('invalid');
  });
});
