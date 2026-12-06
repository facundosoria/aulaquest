/**
 * Rules of the UI patterns gate (see check-ui-patterns.mjs). Pure functions: they read the text of
 * a template (a .html file or the inline template of a .ts file) and return what they find, with
 * no file system, no network and no baseline. The counts of each rule were calibrated against the
 * UI standardization audit (docs/audits/ui-standardization/README.md, section 5.1).
 */

const KIT_NAME = /^generic-/;

/** Replaces HTML comments with spaces, keeping the line breaks, so offsets and lines still match. */
export function blankComments(source) {
  return source.replace(/<!--[\s\S]*?-->/g, comment => comment.replace(/[^\n]/g, ' '));
}

/** Every start tag of `source` with its name, attribute text and 1-based line. */
export function startTags(source) {
  const clean = blankComments(source);
  const tags = [];
  const tagRe = /<([a-z][a-z0-9-]*)(?=[\s>/])((?:"[^"]*"|'[^']*'|[^>"'])*)>/g;
  for (const match of clean.matchAll(tagRe)) {
    const line = clean.slice(0, match.index).split('\n').length;
    tags.push({ name: match[1], attrs: ` ${match[2]}`, line });
  }
  return tags;
}

const has = (attrs, ...names) =>
  names.some(name => new RegExp(`\\s\\[?${name}\\]?=`).test(attrs) || attrs.endsWith(` ${name}`));

/**
 * Inputs of every kit component, read from the text of its .d.ts:
 * `{ 'generic-select': Set(['label', 'ariaLabel', ...]) }`.
 */
export function readKitInputs(dts) {
  const inputs = {};
  for (const match of dts.matchAll(/ɵɵComponentDeclaration<\w+, "([^"]+)", [^\n]*/g)) {
    inputs[match[1]] = new Set(
      [...match[0].matchAll(/"(\w+)": \{ "alias"/g)].map(input => input[1]),
    );
  }
  return inputs;
}

/**
 * Each rule: `test(tag, context)` is true when the tag is a deviation. `context.file` is the path
 * relative to the repo root and `context.kitInputs` the result of `readKitInputs`.
 */
export const TAG_RULES = {
  'select-name': {
    message: 'generic-select without an accessible name: add `label` or `ariaLabel`',
    test: tag => tag.name === 'generic-select' && !has(tag.attrs, 'label', 'ariaLabel'),
  },
  'host-aria-label': {
    message: 'aria-label on a kit host that already has `ariaLabel` or `label`: use that input',
    test: (tag, { kitInputs = {} }) => {
      const inputs = kitInputs[tag.name];
      return (
        KIT_NAME.test(tag.name) &&
        inputs !== undefined &&
        (inputs.has('ariaLabel') || inputs.has('label')) &&
        /\s(aria-label|\[attr\.aria-label\])=/.test(tag.attrs)
      );
    },
  },
  'back-link-href': {
    message: 'generic-back-link with `href` reloads the app: use `[link]` for in-app routes',
    test: tag =>
      tag.name === 'generic-back-link' &&
      (/\s\[href\]=/.test(tag.attrs) || /\shref="\//.test(tag.attrs)),
  },
  'spinner-label': {
    message: 'generic-spinner without a translated `label`',
    test: tag => tag.name === 'generic-spinner' && !has(tag.attrs, 'label'),
  },
  'icon-only-name': {
    message: 'icon-only button without `ariaLabel`',
    test: tag =>
      (tag.name === 'generic-button' || tag.name === 'button') &&
      /\s\[?iconOnly\]?(\s|=|\/|$)/.test(tag.attrs) &&
      !has(tag.attrs, 'ariaLabel'),
  },
  'button-navigates': {
    message:
      'generic-button that navigates: use `<a genericButton routerLink>` or `GenericBackLink`',
    test: tag =>
      tag.name === 'generic-button' &&
      (/\s\[?routerLink\]?=/.test(tag.attrs) ||
        /\(click\)="[^"]*(navigate|navigateByUrl)\(/.test(tag.attrs)),
  },
  'table-caption': {
    message: 'generic-table without `caption`',
    test: tag => tag.name === 'generic-table' && !has(tag.attrs, 'caption'),
  },
  'pagination-labels': {
    message:
      'generic-pagination without `navLabel`: its labels are left in the kit default language',
    test: tag => tag.name === 'generic-pagination' && !has(tag.attrs, 'navLabel'),
  },
  'native-title': {
    message: 'native `title` as help: use `GenericTooltip` (it does not show with the keyboard)',
    test: tag =>
      !tag.name.includes('-') &&
      !['iframe', 'abbr', 'svg'].includes(tag.name) &&
      /\s(title|\[title\]|\[attr\.title\])=/.test(tag.attrs),
  },
  'legacy-tone': {
    message: 'legacy tone or `solid` appearance: use primary, secondary, success, danger or soft',
    test: tag =>
      KIT_NAME.test(tag.name) &&
      (/\s(variant|tone)="(cyan|magenta|green|red)"/.test(tag.attrs) ||
        /\sappearance="solid"/.test(tag.attrs)),
  },
  'modal-open-without-close': {
    message: 'generic-modal forced open without `(closed)`, `(openChange)` or `[(open)]`',
    test: tag =>
      tag.name === 'generic-modal' &&
      /\s\[open\]="true"/.test(tag.attrs) &&
      !/\s(\(closed\)|\(openChange\)|\[\(open\)\])=/.test(tag.attrs),
  },
  'nested-main': {
    message: '<main> inside a feature: the shell already renders it',
    // The auth screens are outside the shell, so they own their <main>.
    test: (tag, { file }) =>
      tag.name === 'main' &&
      file.startsWith('src/app/features/') &&
      !file.startsWith('src/app/features/auth/'),
  },
};

/** Text rules: they look at the source line by line instead of at tags. */
export const LINE_RULES = {
  'locale-literal': {
    message: "literal 'es-AR': read the locale from I18nPort",
    test: (line, { file }) => file.startsWith('src/app/features/') && /['"`]es-AR['"`]/.test(line),
  },
};

export const RULE_NAMES = [...Object.keys(TAG_RULES), ...Object.keys(LINE_RULES)];

/** A line or the one before it carries `ui-kit#N`: a known gap of the kit, accepted. */
function exempt(lines, line) {
  return /ui-kit#\d+/.test(lines[line - 1] ?? '') || /ui-kit#\d+/.test(lines[line - 2] ?? '');
}

/**
 * Deviations of `source` for the given rules: `[{ rule, line, message }]`.
 *
 * @param source text of a .html file or a .ts file with an inline template.
 * @param context `{ file, kitInputs }`.
 * @param rules names of the rules to run; none by default.
 */
export function scanSource(source, context, rules = []) {
  const lines = source.split('\n');
  const found = [];
  const tagRules = rules.filter(rule => rule in TAG_RULES);
  if (tagRules.length > 0) {
    for (const tag of startTags(source)) {
      for (const rule of tagRules) {
        if (TAG_RULES[rule].test(tag, context) && !exempt(lines, tag.line)) {
          found.push({ rule, line: tag.line, message: TAG_RULES[rule].message });
        }
      }
    }
  }
  for (const rule of rules.filter(name => name in LINE_RULES)) {
    lines.forEach((text, index) => {
      if (LINE_RULES[rule].test(text, context) && !exempt(lines, index + 1)) {
        found.push({ rule, line: index + 1, message: LINE_RULES[rule].message });
      }
    });
  }
  return found.sort((a, b) => a.line - b.line);
}

/**
 * `stale-kit-ref`: `ui-kit#N` references whose issue is closed or is a pull request. It reads a
 * cache file, never the network: the cache is refreshed by hand, so `verify` does not depend on
 * GitHub being reachable. `cache` is `{ "102": { "state": "closed", "pullRequest": true } }`.
 */
export function staleKitRefs(source, cache) {
  const found = [];
  source.split('\n').forEach((text, index) => {
    for (const match of text.matchAll(/ui-kit#(\d+)/g)) {
      const entry = cache[match[1]];
      if (entry && (String(entry.state).toLowerCase() === 'closed' || entry.pullRequest === true)) {
        found.push({
          rule: 'stale-kit-ref',
          line: index + 1,
          message: `ui-kit#${match[1]} is ${entry.pullRequest ? 'a pull request' : 'closed'}: check if the workaround is still needed`,
        });
      }
    }
  });
  return found;
}

/**
 * The cache can be the raw output of `gh issue list --json number,state` (an array of
 * `{ number, state: "CLOSED" }`) or the object `staleKitRefs` reads, indexed by issue number.
 * Either way the result is indexed by number, so the documented command works as it is.
 */
export function normalizeIssueCache(raw) {
  if (!Array.isArray(raw)) return raw;
  return Object.fromEntries(
    raw.map(({ number, state, pullRequest, isPullRequest }) => [
      number,
      { state, pullRequest: pullRequest === true || isPullRequest === true },
    ]),
  );
}
