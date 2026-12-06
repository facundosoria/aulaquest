/**
 * Small code examples of what each automatic evaluation of the grading plan looks at: one snippet it
 * flags and one it accepts, shown in the expanded row so a teacher sees the difference at a glance.
 *
 * The snippets use English identifiers and a language-neutral, Java-like syntax that reads fine in
 * Java, C# and JavaScript; only their comments are in Spanish, like the rest of the copy a teacher reads. Where a criterion is about files or text (not
 * code) the snippet is a file tree or a short rule. They illustrate the DEFAULT parameters of the
 * catalog; a teacher who changes a parameter changes where the line is drawn.
 *
 * The map is keyed by the stable id of the evaluation: the dimension (`CORRECTNESS`) or the id of
 * the catalog criterion (`short_functions`). AI criteria are free text written by the teacher and
 * have no example. The catalog itself comes from the backend at runtime, so the spec of this file
 * lists the ids of the known catalog to keep a new criterion from shipping without its example.
 */

/** A pair of snippets: what the evaluation flags and what it accepts. */
export interface PlanExample {
  /** Code the evaluation flags. */
  readonly bad: string;
  /** The same idea written so the evaluation accepts it. */
  readonly good: string;
}

/** Joins the lines of a snippet; keeps the examples readable in this file. */
const lines = (...rows: readonly string[]): string => rows.join('\n');

/** Examples of the dimensions the plan can weigh and of the criteria of the catalog, by id. */
export const PLAN_EXAMPLES: Readonly<Record<string, PlanExample>> = {
  // Dimensions.
  CORRECTNESS: {
    bad: lines(
      'int add(int a, int b) {',
      '  return a * b;',
      '}',
      '',
      'assertEquals(5, add(2, 3));   // falla: devuelve 6',
    ),
    good: lines(
      'int add(int a, int b) {',
      '  return a + b;',
      '}',
      '',
      'assertEquals(5, add(2, 3));   // pasa',
    ),
  },
  COMPLEXITY: {
    bad: lines(
      'void pay(Order o) {',
      '  if (o != null)',
      '    for (Item i : o.items)',
      '      if (i.stock > 0)',
      '        while (i.stock > 0)   // 4 niveles',
      '          i.stock--;',
      '}',
    ),
    good: lines(
      'void pay(Order o) {',
      '  if (o == null) return;',
      '  for (Item i : o.items)',
      '    restock(i);',
      '}',
    ),
  },
  STYLE: {
    bad: lines('int tmp = price * qty;', 'String data = customer.getName();'),
    good: lines('int total = price * qty;', 'String customerName = customer.getName();'),
  },

  // Catalog criteria.
  short_functions: {
    bad: lines(
      'void ship(Order o, int a, int b, int c, int d) {   // 5 parámetros', // i18n-exempt: code sample
      '  if (o != null)',
      '    for (Item i : o.items)',
      '      if (i.stock > a)',
      '        while (b > c)   // 4 niveles',
      '          b--;',
      '}',
    ),
    good: lines(
      'void ship(Order order, Rates rates) {',
      '  if (order == null) return;',
      '  for (Item item : order.items)',
      '    send(item, rates);',
      '}',
    ),
  },
  single_responsibility: {
    bad: lines(
      'class OrderManager {',
      '  void create() { ... }',
      '  void sendEmail() { ... }',
      '  void printInvoice() { ... }',
      '  void saveToDatabase() { ... }',
      '  // ... 12 métodos más', // i18n-exempt: code sample
      '}',
    ),
    good: lines(
      'class OrderService { void create() { ... } }',
      'class Mailer { void send() { ... } }',
      'class InvoicePrinter { void print() { ... } }',
      'class OrderRepository { void save() { ... } }',
    ),
  },
  clear_naming: {
    bad: lines(
      'class customer_order {        // no es PascalCase',
      '  int d;                      // muy corto',
      '  int Total_Price() { ... }   // no es camelCase',
      '}',
    ),
    good: lines('class CustomerOrder {', '  int days;', '  int totalPrice() { ... }', '}'),
  },
  no_dead_code: {
    bad: lines(
      'class Cart {',
      '  private int discount;        // nunca se lee',
      '  int total(int price, int qty) {   // qty no se usa',
      '    int unused = 0;            // nunca se lee',
      '    return price * 10;',
      '  }',
      '}',
    ),
    good: lines(
      'class Cart {',
      '  int total(int price, int qty) {',
      '    return price * qty;',
      '  }',
      '}',
    ),
  },
  error_handling: {
    bad: lines(
      'try {',
      '  save(order);',
      '} catch (Exception e) {   // demasiado genérico', // i18n-exempt: code sample
      '}                         // vacío: oculta el error', // i18n-exempt: code sample
    ),
    good: lines(
      'try {',
      '  save(order);',
      '} catch (IOException e) {',
      '  throw new SaveException("save failed", e);   // conserva la causa',
      '}',
    ),
  },
  no_debug_code: {
    bad: lines(
      'int total(int a, int b) {',
      '  System.out.println("a=" + a);   // salida de depuración', // i18n-exempt: code sample
      '  return a + b;',
      '}',
    ),
    good: lines('int total(int a, int b) {', '  return a + b;', '}'),
  },
  no_duplicated_code: {
    bad: lines(
      'int sumA() { int s = 0; for (int x : a) s += x * 2; return s; }',
      'int sumB() { int s = 0; for (int x : b) s += x * 2; return s; }   // copiado',
    ),
    good: lines('int sum(int[] xs) { int s = 0; for (int x : xs) s += x * 2; return s; }'),
  },
  inheritance_polymorphism: {
    bad: lines(
      'class Circle { double area() { ... } }',
      'class Square { double area() { ... } }   // sin tipo común', // i18n-exempt: code sample
    ),
    good: lines(
      'abstract class Shape { abstract double area(); }',
      'class Circle extends Shape { double area() { ... } }',
      'class Square extends Shape { double area() { ... } }',
    ),
  },
  student_tests: {
    bad: lines(
      '@Test void addsTwoNumbers() {',
      '  assertEquals(5, add(2, 3));',
      '}',
      '// 1 test escrito, se esperan 3',
    ),
    good: lines(
      '@Test void addsTwoNumbers() { assertEquals(5, add(2, 3)); }',
      '@Test void addsNegatives() { assertEquals(-1, add(2, -3)); }',
      '@Test void addsZero() { assertEquals(7, add(7, 0)); }',
    ),
  },
  text_count: {
    bad: lines(
      '// regla: contar "TODO", máximo 0', // i18n-exempt: code sample
      '// TODO: arreglar después', // i18n-exempt: code sample
      'int total = compute();',
    ),
    good: lines('// regla: contar "TODO", máximo 0', 'int total = compute();'), // i18n-exempt: code sample
  },
  project_structure: {
    bad: lines(
      '// regla: README.md sí, target/ no', // i18n-exempt: code sample
      'project/',
      '  src/Main.java',
      '  target/classes/',
    ),
    good: lines('// regla: README.md sí, target/ no', 'project/', '  README.md', '  src/Main.java'), // i18n-exempt: code sample
  },
};

/**
 * Example of an evaluation, or `undefined` when it has none (an AI criterion, or an id the table
 * does not know). Callers render nothing for `undefined`.
 * @param id dimension (`CORRECTNESS`) or catalog criterion (`short_functions`) id
 * @returns the pair of snippets, when registered
 */
export const planExampleFor = (id: string): PlanExample | undefined =>
  Object.prototype.hasOwnProperty.call(PLAN_EXAMPLES, id) ? PLAN_EXAMPLES[id] : undefined;
