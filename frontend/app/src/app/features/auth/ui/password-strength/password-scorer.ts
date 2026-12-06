import { LEET, WORD_RANKS } from './password-dictionary';

/** What makes a weak password easy to guess. Only drives a warning: nothing is ever rejected. */
export type WeaknessKind = 'sequence' | 'repeat' | 'keyboard' | 'common' | 'personal' | 'block';

export interface PasswordAssessment {
  /** 0 (very weak) to 4 (very strong). */
  score: 0 | 1 | 2 | 3 | 4;
  /** Estimated guessing effort in bits: log2 of the attempts an attacker would need. */
  bits: number;
  /** What dominates a weak password, or null when it is not weak or has no clear pattern. */
  reason: WeaknessKind | null;
}

/** Bits needed to reach each score: 28 → 1, 42 → 2, 56 → 3, 70 → 4. */
const SCORE_THRESHOLDS = [28, 42, 56, 70];
/** At or below this score the meter explains why. */
const MAX_WARNED_SCORE = 1;
/** Longer passwords are analysed up to here; the rest is priced by `tailBits`. */
const MAX_ANALYSED_CHARS = 64;
/** Nothing past this is scored: it keeps every keystroke cheap, however long the paste. */
const MAX_SCORED_CHARS = 128;
const MIN_RUN = 4;
const MIN_WORD = 3;
const MAX_WORD = 16;
const KEYBOARD_ROWS = ['qwertyuiop', 'asdfghjkl', 'zxcvbnm', '1234567890'].flatMap(row => [
  row,
  [...row].reverse().join(''),
]);
const TRAILING_SYMBOLS = '!?.*#$@_-';
/** Kinds that count as "why", in the order that breaks ties. */
const WARNED_KINDS: readonly WeaknessKind[] = [
  'personal',
  'common',
  'sequence',
  'keyboard',
  'repeat',
  'block',
];

type MatchKind = WeaknessKind | 'year' | 'suffix';

interface Match {
  start: number;
  end: number;
  bits: number;
  kind: MatchKind;
}

interface Search {
  bits: number;
  matches: Match[];
}

interface Context {
  /** Bits of one character that matches nothing: the alphabet the whole password draws from. */
  bruteBits: number;
  /** Lowercase words about the user (name, email, student number), at least 3 characters. */
  personal: readonly string[];
}

function alphabetSize(password: string): number {
  let size = 0;
  if (/[a-z]/.test(password)) size += 26;
  if (/[A-Z]/.test(password)) size += 26;
  if (/\d/.test(password)) size += 10;
  if (/[^a-zA-Z\d]/.test(password)) size += 33;
  return Math.max(size, 10);
}

function personalWords(userInputs: readonly string[]): string[] {
  const words = new Set<string>();
  for (const input of userInputs) {
    // An e-mail contributes its local part only: "gmail", "com" or "utn" say nothing about the user.
    const text = input.includes('@') ? input.slice(0, input.indexOf('@')) : input;
    for (const part of foldCase(text).split(/[^\p{L}\p{N}]+/u)) {
      const word = part.normalize('NFD').replace(/\p{M}/gu, '');
      if (word.length >= MIN_WORD) words.add(word);
    }
  }
  return [...words];
}

/** Same length as the input, so indexes line up: one UTF-16 unit in, one out. */
function foldCase(value: string): string {
  return value
    .split('')
    .map(char => {
      const lower = char.toLowerCase();
      return lower.length === 1 ? lower : char;
    })
    .join('');
}

function stripAccents(value: string): string {
  return value
    .split('')
    .map(char => char.normalize('NFD')[0] ?? char)
    .join('');
}

/** Extra bits for a word typed with unusual capitals: "Hola" and "HOLA" are cheap, "hOlA" is not. */
function caseBits(word: string): number {
  const upper = [...word].filter(char => char !== char.toLowerCase()).length;
  if (upper === 0) return 0;
  const startsOnly = upper === 1 && /^\p{Lu}/u.test(word);
  if (startsOnly || upper === word.length) return 1;
  return 1 + Math.log2(word.length * upper);
}

function leetBits(substitutions: number): number {
  return substitutions === 0 ? 0 : 1 + substitutions * 0.5;
}

function undoLeet(value: string): string {
  return value
    .split('')
    .map(char => LEET[char] ?? char)
    .join('');
}

/** Runs of consecutive digits or letters, ascending or descending (1234, dcba), from `start`. */
function sequenceLength(value: string, start: number): number {
  const first = value.charCodeAt(start);
  const step = value.charCodeAt(start + 1) - first;
  const isDigit = (char: string): boolean => char >= '0' && char <= '9';
  const isLetter = (char: string): boolean => char >= 'a' && char <= 'z';
  const kindOf = isDigit(value[start]) ? isDigit : isLetter(value[start]) ? isLetter : null;
  if (!kindOf || (step !== 1 && step !== -1) || !kindOf(value[start + 1])) return 1;
  let end = start + 1;
  while (
    end + 1 < value.length &&
    kindOf(value[end + 1]) &&
    value.charCodeAt(end + 1) - value.charCodeAt(end) === step
  ) {
    end++;
  }
  return end - start + 1;
}

/** Longest stretch from `start` that follows adjacent keys on one row, in either direction. */
function keyboardLength(value: string, start: number): number {
  let best = 0;
  for (let length = MIN_RUN; start + length <= value.length; length++) {
    if (!KEYBOARD_ROWS.some(row => row.includes(value.slice(start, start + length)))) break;
    best = length;
  }
  return best;
}

function findMatches(original: string, context: Context, allowBlocks: boolean): Match[] {
  const lower = foldCase(original);
  const plain = stripAccents(lower);
  const leet = undoLeet(plain);
  const matches: Match[] = [];
  const length = original.length;

  for (let start = 0; start < length; start++) {
    const sequence = sequenceLength(lower, start);
    if (sequence >= MIN_RUN) {
      const bits = 5 + Math.log2(sequence);
      matches.push({ start, end: start + sequence, bits, kind: 'sequence' });
    }

    const keyboard = keyboardLength(lower, start);
    if (keyboard >= MIN_RUN) {
      matches.push({
        start,
        end: start + keyboard,
        bits: 5 + Math.log2(keyboard),
        kind: 'keyboard',
      });
    }

    let repeat = 1;
    while (start + repeat < length && lower[start + repeat] === lower[start]) repeat++;
    if (repeat >= MIN_RUN) {
      matches.push({ start, end: start + repeat, bits: 4 + Math.log2(repeat), kind: 'repeat' });
    }

    const year = original.slice(start, start + 4);
    if (/^\d{4}$/.test(year) && (year.startsWith('19') || year.startsWith('20'))) {
      matches.push({ start, end: start + 4, bits: 7, kind: 'year' });
    }

    for (let size = MIN_WORD; size <= MAX_WORD && start + size <= length; size++) {
      const slice = original.slice(start, start + size);
      const asTyped = plain.slice(start, start + size);
      const unleeted = leet.slice(start, start + size);
      const substitutions = [...asTyped].filter((char, i) => char !== unleeted[i]).length;
      const rank = WORD_RANKS.get(asTyped) ?? WORD_RANKS.get(unleeted);
      const shape = caseBits(slice) + leetBits(WORD_RANKS.has(asTyped) ? 0 : substitutions);
      if (rank !== undefined) {
        matches.push({
          start,
          end: start + size,
          bits: 2 + Math.log2(rank + 2) + shape,
          kind: 'common',
        });
      }
      if (context.personal.includes(asTyped) || context.personal.includes(unleeted)) {
        matches.push({ start, end: start + size, bits: 4 + shape, kind: 'personal' });
      }
    }

    if (allowBlocks) {
      for (let unit = 2; start + 2 * unit <= length; unit++) {
        const chunk = lower.slice(start, start + unit);
        let times = 1;
        while (lower.startsWith(chunk, start + times * unit)) times++;
        if (times >= 2) {
          const inner = search(original.slice(start, start + unit), context, false);
          matches.push({
            start,
            end: start + times * unit,
            bits: inner.bits + Math.log2(times) + 1,
            kind: 'block',
          });
        }
      }
    }
  }

  // The habits of how a password ends: a few digits, then maybe a symbol ("Hola2024!", "clave1").
  let symbols = 0;
  while (
    symbols < Math.min(2, length) &&
    TRAILING_SYMBOLS.includes(original[length - 1 - symbols])
  ) {
    symbols++;
  }
  for (let count = 1; count <= symbols; count++) {
    matches.push({ start: length - count, end: length, bits: 3 * count, kind: 'suffix' });
  }
  const digitsEnd = length - symbols;
  let digits = 0;
  while (digits < Math.min(4, digitsEnd) && /\d/.test(original[digitsEnd - 1 - digits])) digits++;
  for (let count = 1; count <= digits; count++) {
    matches.push({
      start: digitsEnd - count,
      end: length,
      bits: 1 + 2 * count + 3 * symbols,
      kind: 'suffix',
    });
  }
  return matches;
}

/** Cheapest way to explain `original`: patterns where they exist, plain characters elsewhere. */
function search(original: string, context: Context, allowBlocks: boolean): Search {
  const length = original.length;
  const byEnd: Match[][] = Array.from({ length: length + 1 }, () => []);
  for (const match of findMatches(original, context, allowBlocks)) byEnd[match.end].push(match);

  const best: number[] = [0];
  const via: (Match | null)[] = [null];
  for (let end = 1; end <= length; end++) {
    best[end] = best[end - 1] + context.bruteBits;
    via[end] = null;
    for (const match of byEnd[end]) {
      const total = best[match.start] + match.bits;
      if (total < best[end]) {
        best[end] = total;
        via[end] = match;
      }
    }
  }

  const matches: Match[] = [];
  for (let end = length; end > 0;) {
    const match = via[end];
    if (match) {
      matches.push(match);
      end = match.start;
    } else {
      end--;
    }
  }
  return { bits: best[length], matches };
}

/**
 * Bits of what goes past `MAX_ANALYSED_CHARS`. Plain characters, unless the tail keeps repeating
 * what came before it (the same block, of any length up to the analysed part): then only the
 * characters that break the repetition count, so a long repeated password is not "very strong".
 */
function tailBits(password: string, bruteBits: number): number {
  const from = Math.min(password.length, MAX_ANALYSED_CHARS);
  let best = (password.length - from) * bruteBits;
  for (let period = 1; period <= from && best > 0; period++) {
    let broken = 0;
    for (let i = from; i < password.length; i++) {
      if (password[i] !== password[i - period]) broken++;
    }
    best = Math.min(best, broken * bruteBits + Math.log2(period) + 1);
  }
  return best;
}

function dominantReason(matches: readonly Match[]): WeaknessKind | null {
  let reason: WeaknessKind | null = null;
  let covered = 0;
  for (const kind of WARNED_KINDS) {
    const total = matches
      .filter(match => match.kind === kind)
      .reduce((sum, match) => sum + match.end - match.start, 0);
    if (total > covered) {
      covered = total;
      reason = kind;
    }
  }
  return reason;
}

/**
 * Estimates how long a password would resist guessing. It splits the password into the cheapest
 * mix of habits an attacker tries first (common words with capitals and look-alike digits,
 * sequences, keyboard walks, repeated characters or blocks, years, a few digits or a symbol at the
 * end, words about the user) and plain characters priced by the alphabet the password uses.
 * `userInputs` are things the person knows or typed elsewhere in the form (name, email, student
 * number). The result only grades the meter and picks the warning; no password is ever rejected.
 */
export function assessPassword(
  fullPassword: string,
  userInputs: readonly string[] = [],
): PasswordAssessment {
  const password = fullPassword.slice(0, MAX_SCORED_CHARS);
  if (password.length === 0) return { score: 0, bits: 0, reason: null };

  const bruteBits = Math.log2(alphabetSize(password));
  const analysed = password.slice(0, MAX_ANALYSED_CHARS);
  const { bits: analysedBits, matches } = search(
    analysed,
    { bruteBits, personal: personalWords(userInputs) },
    true,
  );
  const bits = analysedBits + tailBits(password, bruteBits);

  const score = SCORE_THRESHOLDS.filter(threshold => bits >= threshold).length as 0 | 1 | 2 | 3 | 4;
  return { score, bits, reason: score <= MAX_WARNED_SCORE ? dominantReason(matches) : null };
}
