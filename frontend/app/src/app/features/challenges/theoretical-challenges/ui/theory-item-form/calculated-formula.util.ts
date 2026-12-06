import {
  CALCULATED_MAX_FORMULA_LENGTH,
  CALCULATED_MAX_VARIABLES,
  CALCULATED_RESERVED_NAMES,
  CalculatedVariableType,
} from '../../data-access/theory-bank.models';

/** Maximum absolute value allowed for a calculated variable bound (`CalculatedDefinitionRules`). */
export const CALCULATED_MAX_VARIABLE_BOUND = 1_000_000_000;

/** Number of evenly spaced points used by the backend to verify linearity in `CALCULATED_SIMPLE`. */
export const LINEARITY_SAMPLE_COUNT = 5;

/** Relative tolerance used when comparing segment slopes for linearity (`1e-5`). */
export const LINEARITY_RELATIVE_TOLERANCE = 1e-5;

/** Floor for slope magnitude comparisons so constant functions (`slope === 0`) tolerate float noise. */
const LINEARITY_ZERO_SLOPE_FLOOR = 1e-7;

/** Deterministic sample count matching the backend's 32 finite-evaluation probes. */
const FINITE_SAMPLE_TARGET = 32;

/** Required syntax for calculated variable names (case-sensitive ASCII identifier). */
export const CALCULATED_VARIABLE_NAME_PATTERN = /^[a-zA-Z_][a-zA-Z0-9_]*$/;

/** Built-in constant names supported by exp4j without custom extensions. */
export const CALCULATED_FORMULA_CONSTANTS: readonly string[] = ['pi', 'e', 'π', 'φ'];

/** Built-in function names supported by exp4j without custom extensions. */
export const CALCULATED_FORMULA_FUNCTIONS: readonly string[] = [
  'sin',
  'cos',
  'tan',
  'cot',
  'asin',
  'acos',
  'atan',
  'sinh',
  'cosh',
  'tanh',
  'abs',
  'sqrt',
  'cbrt',
  'floor',
  'ceil',
  'log',
  'log10',
  'log2',
  'log1p',
  'exp',
  'expm1',
  'signum',
  'pow',
];

const FORMULA_CONSTANTS_MAP: ReadonlyMap<string, number> = new Map([
  ['pi', Math.PI],
  ['e', Math.E],
  ['π', Math.PI],
  ['φ', (1 + Math.sqrt(5)) / 2],
]);

interface FormulaFunctionSpec {
  readonly arity: number;
  readonly apply: (args: readonly number[]) => number;
}

const FORMULA_FUNCTIONS_MAP: ReadonlyMap<string, FormulaFunctionSpec> = new Map([
  ['sin', { arity: 1, apply: ([x]) => Math.sin(x) }],
  ['cos', { arity: 1, apply: ([x]) => Math.cos(x) }],
  ['tan', { arity: 1, apply: ([x]) => Math.tan(x) }],
  [
    'cot',
    {
      arity: 1,
      apply: ([x]): number => {
        const tangent = Math.tan(x);
        return tangent === 0 ? Number.NaN : 1 / tangent;
      },
    },
  ],
  ['asin', { arity: 1, apply: ([x]) => Math.asin(x) }],
  ['acos', { arity: 1, apply: ([x]) => Math.acos(x) }],
  ['atan', { arity: 1, apply: ([x]) => Math.atan(x) }],
  ['sinh', { arity: 1, apply: ([x]) => Math.sinh(x) }],
  ['cosh', { arity: 1, apply: ([x]) => Math.cosh(x) }],
  ['tanh', { arity: 1, apply: ([x]) => Math.tanh(x) }],
  ['abs', { arity: 1, apply: ([x]) => Math.abs(x) }],
  ['sqrt', { arity: 1, apply: ([x]) => Math.sqrt(x) }],
  ['cbrt', { arity: 1, apply: ([x]) => Math.cbrt(x) }],
  ['floor', { arity: 1, apply: ([x]) => Math.floor(x) }],
  ['ceil', { arity: 1, apply: ([x]) => Math.ceil(x) }],
  ['log', { arity: 1, apply: ([x]) => Math.log(x) }],
  ['log10', { arity: 1, apply: ([x]) => Math.log10(x) }],
  ['log2', { arity: 1, apply: ([x]) => Math.log2(x) }],
  ['log1p', { arity: 1, apply: ([x]) => Math.log1p(x) }],
  ['exp', { arity: 1, apply: ([x]) => Math.exp(x) }],
  ['expm1', { arity: 1, apply: ([x]) => Math.expm1(x) }],
  ['signum', { arity: 1, apply: ([x]) => Math.sign(x) }],
  ['pow', { arity: 2, apply: ([base, exp]) => Math.pow(base, exp) }],
]);

/** Variable descriptor required by formula validation (name + numeric range + optional type). */
export interface FormulaVariable {
  name: string;
  min: number;
  max: number;
  type?: CalculatedVariableType;
}

/**
 * Outcome returned by {@link validateCalculatedFormula}.
 * - `empty`: formula is blank after trimming.
 * - `tooLong`: trimmed formula exceeds {@link CALCULATED_MAX_FORMULA_LENGTH}.
 * - `braces`: formula contains `{`, `}`, `[`, or `]` (variables must be written without braces).
 * - `syntax`: lexical or grammatical syntax error (operators, parentheses, numbers, function calls).
 * - `undeclaredVariable`: formula references an identifier not present in `declaredVariables`.
 * - `invalidVariables`: variable count, names, or ranges violate backend limits.
 * - `notFinite`: formula evaluates to `NaN` or `±Infinity` on sampled points within the ranges.
 * - `notLinear`: `requireLinear` is true and 5-point slopes diverge beyond `1e-5` relative tolerance.
 * - `unusedVariable`: one or more declared variables are never referenced in the formula.
 */
export type CalculatedFormulaError =
  | 'empty'
  | 'tooLong'
  | 'braces'
  | 'syntax'
  | 'undeclaredVariable'
  | 'invalidVariables'
  | 'notFinite'
  | 'notLinear'
  | 'unusedVariable';

/** Supported binary operators in a calculated formula. */
export type BinaryOperator = '+' | '-' | '*' | '/' | '%' | '^';

/** Supported unary operators in a calculated formula. */
export type UnaryOperator = '+' | '-';

/** Parsed abstract syntax tree node for a calculated formula. */
export type FormulaAstNode =
  | { readonly kind: 'number'; readonly value: number }
  | { readonly kind: 'constant'; readonly name: string }
  | { readonly kind: 'variable'; readonly name: string }
  | { readonly kind: 'unary'; readonly operator: UnaryOperator; readonly operand: FormulaAstNode }
  | {
      readonly kind: 'binary';
      readonly operator: BinaryOperator;
      readonly left: FormulaAstNode;
      readonly right: FormulaAstNode;
    }
  | { readonly kind: 'call'; readonly name: string; readonly args: readonly FormulaAstNode[] };

/** Result of parsing a calculated formula before semantic range/linearity checks. */
export type FormulaParseResult =
  | { readonly ok: true; readonly ast: FormulaAstNode; readonly usedVariables: readonly string[] }
  | { readonly ok: false; readonly error: 'empty' | 'tooLong' | 'braces' | 'syntax' };

type Token =
  | { readonly kind: 'number'; readonly value: number }
  | { readonly kind: 'identifier'; readonly value: string }
  | { readonly kind: 'operator'; readonly value: BinaryOperator }
  | { readonly kind: 'lparen' }
  | { readonly kind: 'rparen' }
  | { readonly kind: 'comma' }
  | { readonly kind: 'eof' };

/**
 * Whether a formula contains `{`, `}`, `[`, or `]`.
 * exp4j interprets them as parentheses, so the frontend rejects them explicitly to keep
 * variable names unbraced in formulas (`pasos * 2`, while `{pasos}` stays in statements).
 * @param formula raw or trimmed formula string
 * @returns true when any brace or bracket character is present
 */
export const hasFormulaBraces = (formula: string): boolean => /[{}[\]]/.test(formula);

/**
 * Whether a variable name satisfies backend syntax and is not a reserved exp4j function or constant.
 * @param name candidate variable name
 * @returns true when valid and unreserved
 */
export const isValidCalculatedVariableName = (name: string): boolean =>
  CALCULATED_VARIABLE_NAME_PATTERN.test(name) && !CALCULATED_RESERVED_NAMES.includes(name);

const isDigit = (ch: string): boolean => ch >= '0' && ch <= '9';
const isAsciiIdentStart = (ch: string): boolean =>
  (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z') || ch === '_';
const isAsciiIdentPart = (ch: string): boolean => isAsciiIdentStart(ch) || isDigit(ch);

const tokenizeFormula = (source: string): Token[] | null => {
  const tokens: Token[] = [];
  let index = 0;

  while (index < source.length) {
    const ch = source[index];
    if (/\s/.test(ch)) {
      index++;
      continue;
    }

    if (isDigit(ch) || ch === '.') {
      const parsedNumber = readNumberToken(source, index);
      if (!parsedNumber) return null;
      tokens.push({ kind: 'number', value: parsedNumber.value });
      index = parsedNumber.nextIndex;
      continue;
    }

    if (ch === 'π' || ch === 'φ') {
      tokens.push({ kind: 'identifier', value: ch });
      index++;
      continue;
    }

    if (isAsciiIdentStart(ch)) {
      let end = index + 1;
      while (end < source.length && isAsciiIdentPart(source[end])) {
        end++;
      }
      tokens.push({ kind: 'identifier', value: source.slice(index, end) });
      index = end;
      continue;
    }

    if (ch === '+' || ch === '-' || ch === '*' || ch === '/' || ch === '%' || ch === '^') {
      tokens.push({ kind: 'operator', value: ch });
      index++;
      continue;
    }

    if (ch === '(') {
      tokens.push({ kind: 'lparen' });
      index++;
      continue;
    }

    if (ch === ')') {
      tokens.push({ kind: 'rparen' });
      index++;
      continue;
    }

    if (ch === ',') {
      tokens.push({ kind: 'comma' });
      index++;
      continue;
    }

    return null;
  }

  tokens.push({ kind: 'eof' });
  return tokens;
};

const readNumberToken = (
  source: string,
  start: number,
): { readonly value: number; readonly nextIndex: number } | null => {
  let index = start;
  let digitCount = 0;
  let dotCount = 0;

  while (index < source.length) {
    const ch = source[index];
    if (isDigit(ch)) {
      digitCount++;
      index++;
    } else if (ch === '.') {
      dotCount++;
      if (dotCount > 1) return null;
      index++;
    } else {
      break;
    }
  }

  if (digitCount === 0) return null;

  if (index < source.length && (source[index] === 'e' || source[index] === 'E')) {
    let expIndex = index + 1;
    if (expIndex < source.length && (source[expIndex] === '+' || source[expIndex] === '-')) {
      expIndex++;
    }
    const expDigitsStart = expIndex;
    while (expIndex < source.length && isDigit(source[expIndex])) {
      expIndex++;
    }
    if (expIndex > expDigitsStart) {
      index = expIndex;
    }
  }

  const value = Number(source.slice(start, index));
  if (Number.isNaN(value)) return null;
  return { value, nextIndex: index };
};

class RecursiveDescentParser {
  private position = 0;
  private readonly usedVariableSet = new Set<string>();

  constructor(private readonly tokens: readonly Token[]) {}

  parse(): { readonly ast: FormulaAstNode; readonly usedVariables: readonly string[] } | null {
    const ast = this.parseExpression();
    if (!ast || this.current().kind !== 'eof') {
      return null;
    }
    return { ast, usedVariables: [...this.usedVariableSet] };
  }

  private current(): Token {
    return this.tokens[this.position] ?? { kind: 'eof' };
  }

  private peek(offset: number): Token {
    return this.tokens[this.position + offset] ?? { kind: 'eof' };
  }

  private advance(): Token {
    const token = this.current();
    this.position++;
    return token;
  }

  private parseExpression(): FormulaAstNode | null {
    let left = this.parseTerm();
    if (!left) return null;

    while (true) {
      const token = this.current();
      if (token.kind !== 'operator' || (token.value !== '+' && token.value !== '-')) {
        return left;
      }
      this.advance();
      const right = this.parseTerm();
      if (!right) return null;
      left = { kind: 'binary', operator: token.value, left, right };
    }
  }

  private canStartImplicitFactor(token: Token): boolean {
    return token.kind === 'number' || token.kind === 'identifier' || token.kind === 'lparen';
  }

  private parseTerm(): FormulaAstNode | null {
    let left = this.parsePower();
    if (!left) return null;

    while (true) {
      const token = this.current();
      if (
        token.kind === 'operator' &&
        (token.value === '*' || token.value === '/' || token.value === '%')
      ) {
        this.advance();
        const right = this.parsePower();
        if (!right) return null;
        left = { kind: 'binary', operator: token.value, left, right };
        continue;
      }

      // exp4j enables implicit multiplication by default (e.g. `2x`, `3(x+1)`, `2pi`, `(x+1)(x-1)`).
      if (this.canStartImplicitFactor(token)) {
        const right = this.parsePower();
        if (!right) return null;
        left = { kind: 'binary', operator: '*', left, right };
        continue;
      }

      return left;
    }
  }

  private parsePower(): FormulaAstNode | null {
    // In exp4j, unary `+`/`-` binds tighter than `^` (`-2^2` === `(-2)^2` === `4`).
    const base = this.parseUnary();
    if (!base) return null;

    const token = this.current();
    if (token.kind === 'operator' && token.value === '^') {
      this.advance();
      // Right-associative and allows unary exponent (e.g. `2^-3`, `2^3^2`), matching exp4j precedence.
      const exponent = this.parsePower();
      if (!exponent) return null;
      return { kind: 'binary', operator: '^', left: base, right: exponent };
    }
    return base;
  }

  private parseUnary(): FormulaAstNode | null {
    const token = this.current();
    if (token.kind === 'operator' && (token.value === '+' || token.value === '-')) {
      this.advance();
      const operand = this.parseUnary();
      return operand ? { kind: 'unary', operator: token.value, operand } : null;
    }
    return this.parsePrimary();
  }

  private parsePrimary(): FormulaAstNode | null {
    const token = this.current();
    switch (token.kind) {
      case 'number':
        this.advance();
        return { kind: 'number', value: token.value };
      case 'lparen':
        return this.parseParenthesized();
      case 'identifier':
        return this.parseIdentifier();
      default:
        return null;
    }
  }

  private parseParenthesized(): FormulaAstNode | null {
    this.advance();
    const inner = this.parseExpression();
    if (!inner || this.current().kind !== 'rparen') {
      return null;
    }
    this.advance();
    return inner;
  }

  private parseIdentifier(): FormulaAstNode | null {
    const ident = this.advance();
    if (ident.kind !== 'identifier') return null;

    if (FORMULA_FUNCTIONS_MAP.has(ident.value)) {
      if (this.current().kind !== 'lparen') {
        return null;
      }
      return this.parseFunctionCall(ident.value);
    }

    if (FORMULA_CONSTANTS_MAP.has(ident.value)) {
      return { kind: 'constant', name: ident.value };
    }

    if (!CALCULATED_VARIABLE_NAME_PATTERN.test(ident.value)) {
      return null;
    }

    this.usedVariableSet.add(ident.value);
    return { kind: 'variable', name: ident.value };
  }

  private parseFunctionCall(name: string): FormulaAstNode | null {
    const fnSpec = FORMULA_FUNCTIONS_MAP.get(name);
    if (!fnSpec) return null;

    this.advance(); // consume '('
    if (this.current().kind === 'rparen') {
      return null;
    }

    const args: FormulaAstNode[] = [];
    while (true) {
      const arg = this.parseExpression();
      if (!arg) return null;
      args.push(arg);

      if (this.current().kind !== 'comma') break;
      this.advance();
      if (this.peek(0).kind === 'rparen') return null;
    }

    if (this.current().kind !== 'rparen' || args.length !== fnSpec.arity) {
      return null;
    }
    this.advance();
    return { kind: 'call', name, args };
  }
}

/**
 * Lexes and parses a calculated formula into an AST without using `eval` or `new Function`.
 * Rejects empty formulas, formulas longer than 500 characters, and `{` / `}` / `[` / `]`.
 * @param formula raw formula string as typed by the author
 * @returns parsed AST and referenced variable identifiers, or the first structural error
 */
export const parseCalculatedFormula = (formula: string): FormulaParseResult => {
  const trimmed = formula.trim();
  if (trimmed === '') {
    return { ok: false, error: 'empty' };
  }
  if (trimmed.length > CALCULATED_MAX_FORMULA_LENGTH) {
    return { ok: false, error: 'tooLong' };
  }
  if (hasFormulaBraces(trimmed)) {
    return { ok: false, error: 'braces' };
  }

  const tokens = tokenizeFormula(trimmed);
  if (!tokens) {
    return { ok: false, error: 'syntax' };
  }

  const parsed = new RecursiveDescentParser(tokens).parse();
  if (!parsed) {
    return { ok: false, error: 'syntax' };
  }

  return { ok: true, ast: parsed.ast, usedVariables: parsed.usedVariables };
};

const isReadonlyMap = (
  values: ReadonlyMap<string, number> | Readonly<Record<string, number>>,
): values is ReadonlyMap<string, number> => values instanceof Map;

const readVariableValue = (
  values: ReadonlyMap<string, number> | Readonly<Record<string, number>>,
  name: string,
): number => {
  if (isReadonlyMap(values)) {
    return values.get(name) ?? Number.NaN;
  }
  return Object.hasOwn(values, name) ? values[name] : Number.NaN;
};

/**
 * Evaluates a parsed formula AST against concrete variable values.
 * Division or modulo by zero and out-of-domain function calls yield `NaN` or non-finite numbers,
 * matching exp4j failure semantics rather than masking errors like `1 / (1 / 0)`.
 * @param node AST root produced by {@link parseCalculatedFormula}
 * @param values map or plain object of variable names to numeric values
 * @returns numeric evaluation result (may be `NaN` or `±Infinity` on domain/overflow errors)
 */
export const evaluateFormulaAst = (
  node: FormulaAstNode,
  values: ReadonlyMap<string, number> | Readonly<Record<string, number>> = {},
): number => {
  switch (node.kind) {
    case 'number':
      return node.value;
    case 'constant':
      return FORMULA_CONSTANTS_MAP.get(node.name) ?? Number.NaN;
    case 'variable':
      return readVariableValue(values, node.name);
    case 'unary': {
      const value = evaluateFormulaAst(node.operand, values);
      return node.operator === '-' ? -value : +value;
    }
    case 'binary':
      return evaluateBinary(
        node.operator,
        evaluateFormulaAst(node.left, values),
        evaluateFormulaAst(node.right, values),
      );
    case 'call': {
      const fnSpec = FORMULA_FUNCTIONS_MAP.get(node.name);
      if (!fnSpec) return Number.NaN;
      const evaluatedArgs = node.args.map(arg => evaluateFormulaAst(arg, values));
      if (evaluatedArgs.some(arg => !Number.isFinite(arg))) {
        return Number.NaN;
      }
      return fnSpec.apply(evaluatedArgs);
    }
  }
};

const evaluateBinary = (operator: BinaryOperator, left: number, right: number): number => {
  if (!Number.isFinite(left) || !Number.isFinite(right)) {
    return Number.NaN;
  }
  switch (operator) {
    case '+':
      return left + right;
    case '-':
      return left - right;
    case '*':
      return left * right;
    case '/':
      return right === 0 ? Number.NaN : left / right;
    case '%':
      return right === 0 ? Number.NaN : left % right;
    case '^':
      return Math.pow(left, right);
  }
};

const hasAtMostTwoDecimals = (value: number): boolean =>
  Number.isFinite(value) && Number(value.toFixed(2)) === value;

const isVariableValid = (variable: FormulaVariable): boolean => {
  if (!isValidCalculatedVariableName(variable.name)) {
    return false;
  }
  const { min, max } = variable;
  if (!Number.isFinite(min) || !Number.isFinite(max) || min >= max) {
    return false;
  }
  if (
    Math.abs(min) > CALCULATED_MAX_VARIABLE_BOUND ||
    Math.abs(max) > CALCULATED_MAX_VARIABLE_BOUND
  ) {
    return false;
  }
  if (variable.type === 'INTEGER') {
    return Number.isInteger(min) && Number.isInteger(max);
  }
  return hasAtMostTwoDecimals(min) && hasAtMostTwoDecimals(max);
};

const areVariablesValid = (
  variables: readonly FormulaVariable[],
  requireLinear: boolean,
): boolean => {
  if (variables.length === 0 || variables.length > CALCULATED_MAX_VARIABLES) {
    return false;
  }
  if (requireLinear && variables.length !== 1) {
    return false;
  }
  const seen = new Set<string>();
  for (const variable of variables) {
    if (!isVariableValid(variable) || seen.has(variable.name)) {
      return false;
    }
    seen.add(variable.name);
  }
  return true;
};

const quantizeSample = (raw: number, variable: FormulaVariable): number => {
  if (variable.type === 'INTEGER') {
    const rounded = Math.round(raw);
    return Math.min(variable.max, Math.max(variable.min, rounded)) || 0;
  }
  const rounded = Math.round(raw * 100) / 100;
  const clamped = Math.min(variable.max, Math.max(variable.min, rounded));
  return clamped === 0 ? 0 : clamped;
};

const closestToZero = (variable: FormulaVariable): number => {
  if (variable.min <= 0 && variable.max >= 0) {
    return 0;
  }
  return Math.abs(variable.min) <= Math.abs(variable.max) ? variable.min : variable.max;
};

const createDeterministicGenerator = (): (() => number) => {
  let state = 0x9e3779b9;
  return () => {
    state = (state + 0x6d2b79f5) | 0;
    let t = Math.imul(state ^ (state >>> 15), 1 | state);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4_294_967_296;
  };
};

const buildFiniteSamples = (
  variables: readonly FormulaVariable[],
): ReadonlyMap<string, number>[] => {
  const samples: ReadonlyMap<string, number>[] = [];
  const pushRow = (values: readonly number[]): void => {
    const row = new Map<string, number>();
    variables.forEach((variable, index) => row.set(variable.name, values[index]));
    samples.push(row);
  };

  pushRow(variables.map(v => v.min));
  pushRow(variables.map(v => v.max));

  for (const fraction of [0.25, 0.5, 0.75]) {
    pushRow(variables.map(v => quantizeSample(v.min + (v.max - v.min) * fraction, v)));
  }

  pushRow(variables.map(closestToZero));

  const midpoints = variables.map(v => quantizeSample(v.min + (v.max - v.min) * 0.5, v));
  variables.forEach((variable, index) => {
    if (variable.min < 0 && variable.max > 0) {
      const row = [...midpoints];
      row[index] = 0;
      pushRow(row);
    }
  });

  const nextRandom = createDeterministicGenerator();
  while (samples.length < FINITE_SAMPLE_TARGET) {
    pushRow(
      variables.map(variable => {
        const unit = nextRandom();
        if (variable.type === 'INTEGER') {
          const span = variable.max - variable.min + 1;
          return Math.min(variable.max, variable.min + Math.floor(unit * span));
        }
        return quantizeSample(variable.min + unit * (variable.max - variable.min), variable);
      }),
    );
  }

  return samples;
};

const isFiniteOverSamples = (
  ast: FormulaAstNode,
  variables: readonly FormulaVariable[],
): boolean => {
  const samples = buildFiniteSamples(variables);
  return samples.every(sample => Number.isFinite(evaluateFormulaAst(ast, sample)));
};

type LinearityResult = 'linear' | 'notLinear' | 'notFinite';

const checkSingleVariableLinearity = (
  ast: FormulaAstNode,
  variable: FormulaVariable,
): LinearityResult => {
  const points: number[] = [];
  const outputs: number[] = [];
  const span = variable.max - variable.min;
  const scope = new Map<string, number>();

  for (let i = 0; i < LINEARITY_SAMPLE_COUNT; i++) {
    const x = i === LINEARITY_SAMPLE_COUNT - 1 ? variable.max : variable.min + (span * i) / 4;
    scope.set(variable.name, x);
    const y = evaluateFormulaAst(ast, scope);
    if (!Number.isFinite(y)) {
      return 'notFinite';
    }
    points.push(x);
    outputs.push(y);
  }

  const overallDx = points[LINEARITY_SAMPLE_COUNT - 1] - points[0];
  if (!(overallDx > 0)) {
    return 'notLinear';
  }
  const referenceSlope = (outputs[LINEARITY_SAMPLE_COUNT - 1] - outputs[0]) / overallDx;

  for (let i = 0; i < LINEARITY_SAMPLE_COUNT; i++) {
    for (let j = i + 1; j < LINEARITY_SAMPLE_COUNT; j++) {
      const dx = points[j] - points[i];
      if (!(dx > 0)) continue;
      const slope = (outputs[j] - outputs[i]) / dx;
      const scale = Math.max(Math.abs(slope), Math.abs(referenceSlope), LINEARITY_ZERO_SLOPE_FLOOR);
      if (Math.abs(slope - referenceSlope) > LINEARITY_RELATIVE_TOLERANCE * scale) {
        return 'notLinear';
      }
    }
  }

  return 'linear';
};

/**
 * Validates a calculated question formula against backend rules (`Exp4jFormulaEvaluator` and
 * `CalculatedDefinitionRules`): length, disallowed `{}`/`[]`, arithmetic syntax, declared vs
 * used variables, variable bounds, finite results on samples across the ranges, and 5-point
 * slope linearity for `CALCULATED_SIMPLE` (`requireLinear = true`).
 * @param formula formula text (trimmed internally)
 * @param declaredVariables declared variables with their numeric `[min, max]` bounds and type
 * @param requireLinear whether the formula must be linear in its single variable (`CALCULATED_SIMPLE`)
 * @returns error code describing the failure, or `null` when valid
 */
export const validateCalculatedFormula = (
  formula: string,
  declaredVariables: readonly FormulaVariable[],
  requireLinear: boolean,
): CalculatedFormulaError | null => {
  const parsed = parseCalculatedFormula(formula);
  if (!parsed.ok) {
    return parsed.error;
  }

  const declaredNames = new Set(
    declaredVariables
      .map(variable => variable.name)
      .filter(name => isValidCalculatedVariableName(name)),
  );
  if (parsed.usedVariables.some(name => !declaredNames.has(name))) {
    return 'undeclaredVariable';
  }

  if (!areVariablesValid(declaredVariables, requireLinear)) {
    return 'invalidVariables';
  }

  if (!isFiniteOverSamples(parsed.ast, declaredVariables)) {
    return 'notFinite';
  }

  if (requireLinear) {
    const linearity = checkSingleVariableLinearity(parsed.ast, declaredVariables[0]);
    if (linearity === 'notFinite') {
      return 'notFinite';
    }
    if (linearity === 'notLinear') {
      return 'notLinear';
    }
  }

  const usedSet = new Set(parsed.usedVariables);
  if (declaredVariables.some(variable => !usedSet.has(variable.name))) {
    return 'unusedVariable';
  }

  return null;
};
