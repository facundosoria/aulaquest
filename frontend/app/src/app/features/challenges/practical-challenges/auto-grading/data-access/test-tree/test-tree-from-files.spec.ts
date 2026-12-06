import { describe, expect, it } from 'vitest';

import { TestClass } from './test-tree.models';
import { COMPONENT_TESTS_ROOT, TEST_SOURCE_ROOTS, testTreeFromFiles } from './test-tree-from-files';

const DIJKSTRA_TEST = `package ar.edu.utn.dijkstra;

import org.junit.jupiter.api.Test;

class BasicDijkstraTest {
  @Test
  void testGrafoVacio() {
    assertTrue(true);
  }

  @Test
  public void testNodoAislado() throws Exception {}

  private Graph helper() { return null; }
}
`;

describe('testTreeFromFiles', () => {
  it('reads only the private tests root', () => {
    expect(TEST_SOURCE_ROOTS).toEqual(['tests/src/test/java/']);
  });

  it('lists each private test class with its test methods in source order', () => {
    const tree = testTreeFromFiles([
      {
        path: 'tests/src/test/java/ar/edu/utn/dijkstra/BasicDijkstraTest.java',
        content: DIJKSTRA_TEST,
      },
      { path: 'tests/grading.yml', content: 'version: 1' },
    ]);

    expect(tree).toEqual([
      {
        name: 'ar.edu.utn.dijkstra.BasicDijkstraTest',
        methods: ['testGrafoVacio', 'testNodoAislado'],
      },
    ]);
  });

  it('ignores the public tests, which live in the student repo', () => {
    const tree = testTreeFromFiles([
      { path: 'src/test/java/ar/edu/utn/visible/SumaParesTest.java', content: DIJKSTRA_TEST },
      { path: 'src/main/java/ar/edu/utn/Main.java', content: 'class Main {}' },
    ]);

    expect(tree).toEqual([]);
  });

  it('sorts the classes by name and keeps one class per fully qualified name', () => {
    const tree = testTreeFromFiles([
      {
        path: 'tests/src/test/java/b/Second.java',
        content: 'class Second { @Test void two() {} }',
      },
      { path: 'tests/src/test/java/a/First.java', content: 'class First { @Test void one() {} }' },
      {
        path: 'tests/src/test/java/a/First.java',
        content: 'class First { @Test void other() {} }',
      },
    ]);

    expect(tree).toEqual([
      { name: 'a.First', methods: ['one'] },
      { name: 'b.Second', methods: ['two'] },
    ]);
  });

  it('reads every JUnit 5 test annotation and skips annotation arguments and modifiers', () => {
    const content = `class ParamsTest {
      @org.junit.jupiter.api.Test void plain() {}
      @ParameterizedTest(name = "case {0}")
      @ValueSource(ints = {1, 2})
      @DisplayName("odd (numbers)")
      public static void parameterized(int value) {}
      @RepeatedTest(3) void repeated() {}
      @TestFactory Stream<DynamicTest> factory() { return null; }
      @TestTemplate void template() {}
      @Testing void notATest() {}
    }`;

    const tree = testTreeFromFiles([{ path: 'tests/src/test/java/ParamsTest.java', content }]);

    expect(tree[0].methods).toEqual(['plain', 'parameterized', 'repeated', 'factory', 'template']);
  });

  it('ignores test methods of nested classes, comments and strings', () => {
    const content = `class OuterTest {
      // @Test void commented() {}
      /* @Test void blockCommented() {} */
      @Test void outer() { String s = "@Test void inString() {"; char c = '{'; }
      @Nested class Inner {
        @Test void inner() {}
      }
    }`;

    const tree = testTreeFromFiles([{ path: 'tests/src/test/java/OuterTest.java', content }]);

    expect(tree).toEqual([{ name: 'OuterTest', methods: ['outer'] }]);
  });

  it('gives no classes when the template has no private test file', () => {
    expect(testTreeFromFiles([])).toEqual([]);
    expect(
      testTreeFromFiles([{ path: 'tests/src/test/java/README.md', content: '@Test' }]),
    ).toEqual([]);
  });

  it('keeps a test class that has no test method yet, with an empty method list', () => {
    const tree = testTreeFromFiles([
      { path: 'tests/src/test/java/a/EmptyTest.java', content: 'class EmptyTest {' },
    ]);

    expect(tree).toEqual([{ name: 'a.EmptyTest', methods: [] }]);
  });
});

describe('testTreeFromFiles with composition components', () => {
  const VITEST_SUITE = `import { describe, it } from 'vitest';
describe('sum', () => {
  it('sums two numbers', () => {});
  it('keeps the sign', () => {});
});
`;

  it('reads the component folder of the hidden tests', () => {
    expect(COMPONENT_TESTS_ROOT).toBe('tests/components/');
  });

  it('groups each component test class under the id of its folder', () => {
    const tree = testTreeFromFiles([
      {
        path: 'tests/components/orders/src/test/java/ar/edu/utn/OrdersTest.java',
        content: 'class OrdersTest { @Test void placesOrder() {} }',
      },
      {
        path: 'tests/components/web/src/sum.spec.ts',
        content: VITEST_SUITE,
      },
      { path: 'tests/src/test/java/ar/edu/utn/LegacyTest.java', content: 'class LegacyTest {}' },
    ]);

    expect(tree).toEqual([
      { name: 'ar.edu.utn.LegacyTest', methods: [] },
      {
        name: 'ar.edu.utn.OrdersTest',
        methods: ['placesOrder'],
        component: 'orders',
        selectorKind: 'java',
      },
      {
        name: 'src/sum.spec.ts',
        methods: ['sum > sums two numbers', 'sum > keeps the sign'],
        component: 'web',
        selectorKind: 'vitest',
      },
    ]);
  });

  it('gives each component class the dialect of its own test file', () => {
    const tree = testTreeFromFiles([
      {
        path: 'tests/components/orders/src/test/java/ar/edu/utn/OrdersTest.java',
        content: 'class OrdersTest { @Test void placesOrder() {} }',
      },
      { path: 'tests/components/web/src/sum.spec.ts', content: VITEST_SUITE },
      { path: 'tests/src/test/java/ar/edu/utn/LegacyTest.java', content: 'class LegacyTest {}' },
    ]);

    expect(tree.find(testClass => testClass.component === 'orders')?.selectorKind).toBe('java');
    expect(tree.find(testClass => testClass.component === 'web')?.selectorKind).toBe('vitest');
    expect('selectorKind' in tree.find(testClass => testClass.component === undefined)!).toBe(
      false,
    );
  });

  it('names a component test file by its path below the component, the selector the Sandbox reads', () => {
    const tree = testTreeFromFiles([
      { path: 'tests/components/web/tests/deep/sum.spec.ts', content: VITEST_SUITE },
    ]);

    expect(tree).toEqual([
      {
        name: 'tests/deep/sum.spec.ts',
        methods: ['sum > sums two numbers', 'sum > keeps the sign'],
        component: 'web',
        selectorKind: 'vitest',
      },
    ]);
  });

  it('ignores component sources that are not tests', () => {
    const tree = testTreeFromFiles([
      { path: 'tests/components/web/src/sum.ts', content: 'export const sum = 1;' },
      {
        path: 'tests/components/orders/src/main/java/ar/edu/utn/Solution.java',
        content: 'class X {}',
      },
      { path: 'tests/components/web/README.md', content: "it('not a test', () => {})" },
    ]);

    expect(tree).toEqual([]);
  });

  it('leaves the tree of a challenge without a composition exactly as before', () => {
    const tree = testTreeFromFiles([
      {
        path: 'tests/src/test/java/ar/edu/utn/OrdersTest.java',
        content: 'class OrdersTest { @Test void one() {} }',
      },
      { path: 'tests/grading.yml', content: 'schemaVersion: 1' },
    ]);

    expect(tree).toEqual([{ name: 'ar.edu.utn.OrdersTest', methods: ['one'] }]);
    expect('component' in tree[0]).toBe(false);
  });
});

describe('testTreeFromFiles with plain Vitest and C# hidden tests', () => {
  const tree = (path: string, content: string): TestClass[] =>
    testTreeFromFiles([{ path, content }]);

  it('lists a Vitest file under tests/hidden by its path below tests/', () => {
    expect(
      tree('tests/hidden/index.spec.js', "describe('sum', () => { it('adds', () => {}); });"),
    ).toEqual([{ name: 'hidden/index.spec.js', methods: ['sum > adds'] }]);
  });

  it('ignores files under tests/hidden that are not Vitest or C# tests', () => {
    expect(tree('tests/hidden/helper.js', "it('x', () => {})")).toEqual([]);
  });

  it('names a C# test class after its file-scoped namespace and lists its test methods', () => {
    const content = `using Microsoft.VisualStudio.TestTools.UnitTesting;
namespace Exercise.Hidden;

[TestClass]
public class AdditionTests
{
    [TestMethod]
    public void AddsTwoNumbers() { Assert.AreEqual(3, 1 + 2); }

    public void NotATest() {}

    [TestMethod]
    public async Task AddsAsync() {}
}
`;

    expect(tree('tests/hidden/AdditionTests.cs', content)).toEqual([
      { name: 'Exercise.Hidden.AdditionTests', methods: ['AddsTwoNumbers', 'AddsAsync'] },
    ]);
  });

  it('reads a block namespace and a class without namespace', () => {
    const block = `namespace A.B {
  [TestClass]
  public class OneTests { [TestMethod] public void One() {} }
}
[TestClass] public class Bare { [TestMethod] public void Two() {} }`;

    expect(tree('tests/hidden/Block.cs', block)).toEqual([
      { name: 'A.B.OneTests', methods: ['One'] },
      { name: 'Bare', methods: ['Two'] },
    ]);
  });

  it('reads TestMethod combined with DataRow, separate DataRow lines and DataTestMethod', () => {
    const content = `namespace N;
[TestClass]
public class Rows
{
    [TestMethod, DataRow(1, "a]b"), DataRow(2, "c")]
    public void Combined(int x, string s) {}

    [TestMethod]
    [DataRow(1)]
    [DataRow(2)]
    public void Separate(int x) {}

    [DataTestMethod]
    [DataRow(new[] { 1 })]
    public void Legacy(int[] x) {}

    [DataRow(1)]
    public void OnlyRows(int x) {}
}`;

    expect(tree('tests/hidden/Rows.cs', content)).toEqual([
      { name: 'N.Rows', methods: ['Combined', 'Separate', 'Legacy'] },
    ]);
  });

  it('ignores a class without [TestClass], nested and generic classes, comments and strings', () => {
    const content = `namespace N;
public class Helper { [TestMethod] public void NotListed() {} }
// [TestClass] public class Commented {}
[TestClass]
public class Outer
{
    [TestMethod] public void Kept() {}
    var s = "[TestMethod] void InString()";
    [TestClass] public class Inner { [TestMethod] public void InInner() {} }
    [TestMethod] public void KeptAfterInner() {}
}
[TestClass] public class Generic<T> { [TestMethod] public void G() {} }`;

    expect(tree('tests/hidden/Mixed.cs', content)).toEqual([
      { name: 'N.Outer', methods: ['Kept', 'KeptAfterInner'] },
    ]);
  });
});

describe('testTreeFromFiles with C# component tests', () => {
  const students = (namespace: string): string => `namespace ${namespace};
[TestClass]
public class StudentsTests
{
    [TestMethod] public void ListsStudents() {}
    [TestMethod] public void CreatesStudent() {}
}`;

  it('lists a C# class under a component beside a Vitest one, with the Java dialect', () => {
    const tree = testTreeFromFiles([
      { path: 'tests/components/api/hidden/StudentsTests.cs', content: students('Api.Hidden') },
      {
        path: 'tests/components/web/greeting.test.ts',
        content: "it('greets', () => {});",
      },
    ]);

    expect(tree).toEqual([
      {
        name: 'Api.Hidden.StudentsTests',
        methods: ['ListsStudents', 'CreatesStudent'],
        component: 'api',
        selectorKind: 'java',
      },
      {
        name: 'greeting.test.ts',
        methods: ['greets'],
        component: 'web',
        selectorKind: 'vitest',
      },
    ]);
  });

  it('keeps the same C# class name once per component', () => {
    const tree = testTreeFromFiles([
      { path: 'tests/components/api/hidden/StudentsTests.cs', content: students('Same') },
      { path: 'tests/components/api2/StudentsTests.cs', content: students('Same') },
    ]);

    expect(tree.map(item => [item.component, item.name])).toEqual([
      ['api', 'Same.StudentsTests'],
      ['api2', 'Same.StudentsTests'],
    ]);
  });
});
