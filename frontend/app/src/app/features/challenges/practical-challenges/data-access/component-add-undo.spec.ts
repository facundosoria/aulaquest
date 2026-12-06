import { draftFilesSignature } from './authoring-draft.store';
import {
  ComponentAddUndoStack,
  ComponentAddUndoSnapshot,
  changedSince,
  starterOnlyComponents,
  starterTestsOf,
} from './component-add-undo';

const snapshot = (
  name: string,
  files = [{ path: 'a.txt', content: name }],
): ComponentAddUndoSnapshot => {
  const merged = [...files, { path: `${name}/pom.xml`, content: '<project/>' }];
  return {
    files,
    openPaths: ['a.txt'],
    selectedPath: 'a.txt',
    pending: [],
    starters: [],
    componentName: name,
    afterSignature: draftFilesSignature(merged),
  };
};

describe('ComponentAddUndoStack', () => {
  it('pop returns the last snapshot and leaves earlier ones', () => {
    const stack = new ComponentAddUndoStack();
    stack.push(snapshot('web-1'));
    stack.push(snapshot('web-2'));

    expect(stack.latest()?.componentName).toBe('web-2');
    expect(stack.pop()?.componentName).toBe('web-2');
    expect(stack.latest()?.componentName).toBe('web-1');
    expect(stack.size()).toBe(1);
    expect(stack.pop()?.componentName).toBe('web-1');
    expect(stack.pop()).toBeNull();
    expect(stack.size()).toBe(0);
  });

  it('clear forgets every snapshot', () => {
    const stack = new ComponentAddUndoStack();
    stack.push(snapshot('web-1'));

    stack.clear();

    expect(stack.latest()).toBeNull();
    expect(stack.size()).toBe(0);
  });

  it('keeps only the most recent snapshots', () => {
    const stack = new ComponentAddUndoStack();
    for (let index = 0; index < 30; index++) stack.push(snapshot(`web-${index}`));

    expect(stack.size()).toBeLessThan(30);
    expect(stack.latest()?.componentName).toBe('web-29');
  });
});

describe('changedSince', () => {
  const merged = [
    { path: 'a.txt', content: 'x' },
    { path: 'web/pom.xml', content: '<project/>' },
  ];
  const added = {
    ...snapshot('web'),
    afterSignature: draftFilesSignature(merged),
  };

  it('is false right after the add and true after an edit', () => {
    expect(changedSince(added, merged)).toBe(false);
    expect(changedSince(added, [...merged].reverse())).toBe(false);
    expect(changedSince(added, [{ ...merged[0], content: 'edited' }, merged[1]])).toBe(true);
    expect(changedSince(added, [merged[0]])).toBe(true);
  });
});

describe('starterTestsOf', () => {
  it('keeps only the starter test sources proposed under the tests folder of the component', () => {
    const proposed = [
      { path: '.tpi/composition.json', content: '{}' },
      { path: 'tests/grading.yml', content: 'suites: []' },
      {
        path: 'tests/components/api/src/test/java/ar/edu/utn/hidden/ApiStarterTest.java',
        content: 'class ApiStarterTest {}',
      },
      { path: 'tests/components/api/hidden/ApiStarterTests.cs', content: 'class T {}' },
      { path: 'tests/components/api/hidden/HiddenTests.csproj', content: '<Project/>' },
      { path: 'tests/components/api/hidden/packages.lock.json', content: '{}' },
      { path: 'tests/components/api/hidden/api-starter.test.js', content: 'test()' },
      { path: 'tests/components/api/tests/hidden/api-starter.test.ts', content: 'test()' },
      { path: 'tests/components/api-2/hidden/api-2-starter.test.ts', content: 'other' },
      { path: 'components/api/src/StarterService.java', content: 'class S {}' },
    ];

    expect(starterTestsOf('api', proposed).map(file => file.path)).toEqual([
      'tests/components/api/src/test/java/ar/edu/utn/hidden/ApiStarterTest.java',
      'tests/components/api/hidden/ApiStarterTests.cs',
      'tests/components/api/hidden/api-starter.test.js',
      'tests/components/api/tests/hidden/api-starter.test.ts',
    ]);
  });
});

describe('starterOnlyComponents', () => {
  const records = [
    {
      componentId: 'api',
      files: [{ path: 'tests/components/api/hidden/api-starter.test.ts', content: 'starter' }],
    },
  ];

  it('names a component whose starter is still in the draft exactly as proposed', () => {
    expect(starterOnlyComponents(records, records[0].files)).toEqual(['api']);
  });

  it('forgets a component whose starter was edited or deleted', () => {
    expect(
      starterOnlyComponents(records, [{ ...records[0].files[0], content: 'real tests' }]),
    ).toEqual([]);
    expect(starterOnlyComponents(records, [])).toEqual([]);
  });
});
