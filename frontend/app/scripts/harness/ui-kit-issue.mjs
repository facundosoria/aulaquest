#!/usr/bin/env node
/**
 * Opens (or previews) an issue in the UI-kit repo when a component, variant, color, token or
 * font size is missing. Follows the template in docs/design/SKILL.md.
 *
 * Usage:
 *   npm run ui-kit:issue -- --type component --name GenericXxx --feature courses \
 *       --use-case "Needs X on screen Y" --api "input() a, output() b" \
 *       --a11y "role=..., keyboard ..." --why "GenericCard cannot ..."
 *   npm run ui-kit:issue -- --type token --name "--tpi-warning-soft" --feature ... --use-case ...
 *   add --dry-run to print the issue without creating it
 *
 * Types: component | variant | token (color, font size, spacing, radius, shadow)
 * The command prints the created issue number: tag the code with `ui-kit#N` (see check-tokens /
 * check-ui-kit-usage) so the gates accept the temporary workaround.
 */
import { spawnSync } from 'node:child_process';

const REPO = '2026-P4-FE/2026-PIV-TPI-UI-KIT';
const argv = process.argv.slice(2);

function flag(name) {
  const index = argv.indexOf(`--${name}`);
  const value = index >= 0 ? argv[index + 1] : undefined;
  // Token names legitimately start with "--" (e.g. --tpi-warning-soft); other flags never do.
  if (value === undefined || (value.startsWith('--') && name !== 'name')) return undefined;
  return value;
}

const type = flag('type') ?? 'component';
const name = flag('name');
const feature = flag('feature');
const useCase = flag('use-case');
const dryRun = argv.includes('--dry-run');

if (!['component', 'variant', 'token'].includes(type) || !name || !feature || !useCase) {
  console.error(
    'Usage: npm run ui-kit:issue -- --type component|variant|token --name <GenericXxx|--token-name> ' +
      '--feature <feature> --use-case "<why>" [--api "..."] [--a11y "..."] [--why "..."] [--dry-run]',
  );
  process.exit(1);
}

const titles = {
  component: `feat(ui): add ${name} component`,
  variant: `feat(ui): add variant/input to ${name}`,
  token: `feat(theme): add token ${name}`,
};

const body = [
  `## ${type === 'token' ? 'Token' : 'Component / change'}`,
  name,
  '',
  '## Use case',
  `Feature: \`${feature}\`. ${useCase}`,
  '',
  '## Proposed API',
  flag('api') ??
    (type === 'token'
      ? 'Value for light/dark themes (to be defined by the UI-kit team).'
      : 'inputs/outputs/slots/variants aligned with existing Generic* components (to be detailed).'),
  '',
  '## States',
  'default, hover, focus, active, disabled, loading, error, empty (as applicable).',
  '',
  '## Accessibility requirements',
  flag('a11y') ?? 'role, accessible name, keyboard interaction, focus management (WCAG 2.2 AA).',
  '',
  '## Why existing components/tokens do not cover it',
  flag('why') ?? 'TBD by the requester.',
  '',
  '_Opened from the TPI FE harness (`npm run ui-kit:issue`)._',
].join('\n');

if (dryRun) {
  console.log(`[dry-run] ${REPO}\nTITLE: ${titles[type]}\n\n${body}`);
  process.exit(0);
}

const result = spawnSync(
  'gh',
  [
    'issue',
    'create',
    '--repo',
    REPO,
    '--title',
    titles[type],
    '--label',
    'enhancement',
    '--body',
    body,
  ],
  { encoding: 'utf8' },
);
if (result.status !== 0) {
  console.error(result.stderr || 'gh failed. Is the GitHub CLI installed and authenticated?');
  process.exit(result.status ?? 1);
}
console.log(result.stdout.trim());
console.log('\nTag the temporary workaround with this number, e.g. ui-kit#<N>.');
