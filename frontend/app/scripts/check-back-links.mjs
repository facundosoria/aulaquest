#!/usr/bin/env node
/**
 * Navigation policy for back links, checked on the sources on every `npm run lint:all` / `npm run verify`.
 *
 * The breadcrumb of the top bar is the way up. A back link stays only where it adds something the
 * breadcrumb cannot: a tab or filters to return to, or where the user came from.
 *
 * Header back links are drawn automatically by `<app-page>` (core/layout/page/), which encapsulates
 * `<app-back-link>`. Direct usage of `<app-back-link>` in feature screens is forbidden and tracked
 * by an allow-list that may only shrink as screens migrate to `<app-page>` (SPEC-navigation-page-header §4 Phase 0).
 *
 *  - no `<generic-back-link>`: the kit one takes no `queryParams` and `[href]` on it reloads the whole
 *    app; `<app-back-link>` does both well (and is replaced by the kit one once it takes the query).
 *  - no hand-drawn arrow SVG: the kit has the `arrow-left` icon, which `<app-back-link>` already uses.
 *  - `<app-back-link>` only inside `core/layout/page/` or the allow-list below.
 *
 * Run directly: `node scripts/check-back-links.mjs`
 */
import { readFile, readdir } from 'node:fs/promises';
import { join, relative } from 'node:path';
import { fileURLToPath } from 'node:url';

const SRC_ROOT = fileURLToPath(new URL('../src/app', import.meta.url));
const KIT_BACK_LINK = /<generic-back-link/;
const APP_BACK_LINK = /<app-back-link/;
const HAND_DRAWN_ARROW = 'm12 19-7-7 7-7';
/** The step back of the offer form is a wizard step, not navigation between screens. */
const ALLOWED_ARROW = ['offer-form.component.ts'];

/**
 * Screens not migrated to `<app-page>` yet that still use `<app-back-link>` directly.
 * This list may only shrink (SPEC-navigation-page-header §4 Phase 0).
 */
const UNMIGRATED_APP_BACK_LINKS = new Set([
  'features/accounting/pages/accounting-page/accounting-page.component.html',
  'features/challenges/pages/submission-tracking-page/submission-tracking-page.component.html',
  'features/challenges/practical-challenges/evidence/pages/evidence-panel-page/evidence-panel-page.component.ts',
  'features/challenges/theoretical-challenges/pages/attempt-review-page/attempt-review-page.component.ts',
  'features/challenges/ui/challenge-history-heading/challenge-history-heading.component.ts',
  'features/community/pages/post-editor-page/post-editor-page.component.html',
  'features/course-calibration/pages/calibration-run-page/calibration-run-page.component.html',
  'features/courses/pages/course-html-page-view-page/course-html-page-view-page.component.ts',
  'features/courses/pages/section-html-page-editor-page/section-html-page-editor-page.component.html',
  'features/harbor/pages/harbor-page/harbor-page.component.ts',
  'features/marketplace/pages/auction-detail-manage-page/auction-detail-manage-page.component.ts',
  'features/marketplace/pages/edit-goal-page/edit-goal-page.component.ts',
  'features/marketplace/pages/goal-detail-manage-page/goal-detail-manage-page.component.ts',
  'features/marketplace/pages/publish-goal-page/publish-goal-page.component.ts',
  'features/marketplace/ui/offer-editor-head/offer-editor-head.component.ts',
  'features/profile/pages/active-sessions-page/active-sessions-page.component.html',
]);

async function collect(dir, out = []) {
  for (const entry of await readdir(dir, { withFileTypes: true })) {
    if (entry.name === 'node_modules' || entry.name.startsWith('.')) continue;
    const path = join(dir, entry.name);
    if (entry.isDirectory()) await collect(path, out);
    else if (/\.(ts|html)$/.test(entry.name) && !entry.name.endsWith('.spec.ts')) out.push(path);
  }
  return out;
}

const kitBackLinks = [];
const handDrawnArrows = [];
const unexpectedAppBackLinks = [];
const seenAppBackLinks = new Set();

for (const path of await collect(SRC_ROOT)) {
  const source = await readFile(path, 'utf-8');
  const relPath = relative(SRC_ROOT, path).replaceAll('\\', '/');
  if (relPath.endsWith('.spec.ts')) continue;

  if (KIT_BACK_LINK.test(source)) {
    kitBackLinks.push(path);
  }
  if (source.includes(HAND_DRAWN_ARROW) && !ALLOWED_ARROW.some(name => path.endsWith(name))) {
    handDrawnArrows.push(path);
  }
  if (APP_BACK_LINK.test(source)) {
    // The roadmap keeps its own visual language and is outside the migration (SPEC §7).
    if (
      relPath.startsWith('core/layout/page/') ||
      relPath.startsWith('core/layout/main-layout/') ||
      relPath.startsWith('features/roadmap/')
    ) {
      // Allowed: <app-back-link> is encapsulated inside <app-page>
    } else if (UNMIGRATED_APP_BACK_LINKS.has(relPath)) {
      seenAppBackLinks.add(relPath);
    } else {
      unexpectedAppBackLinks.push(relPath);
    }
  }
}

const staleAllowListEntries = [...UNMIGRATED_APP_BACK_LINKS].filter(f => !seenAppBackLinks.has(f));

const show = paths => paths.map(path => `  ${relative(process.cwd(), path)}`).join('\n');
if (kitBackLinks.length > 0) {
  console.error(
    `<generic-back-link> (use <app-page> header or <app-back-link>):\n${show(kitBackLinks)}`,
  );
}
if (handDrawnArrows.length > 0) {
  console.error(
    `Hand-drawn back arrow (use <generic-icon name="arrow-left">):\n${show(handDrawnArrows)}`,
  );
}
if (unexpectedAppBackLinks.length > 0) {
  console.error(
    `<app-back-link> used outside core/layout/page/ (wrap screen in <app-page> instead):\n` +
      unexpectedAppBackLinks.map(p => `  src/app/${p}`).join('\n'),
  );
}
if (staleAllowListEntries.length > 0) {
  console.error(
    `Stale allow-list entry in scripts/check-back-links.mjs (file no longer uses <app-back-link>):\n` +
      staleAllowListEntries.map(p => `  ${p}`).join('\n'),
  );
}

if (
  kitBackLinks.length > 0 ||
  handDrawnArrows.length > 0 ||
  unexpectedAppBackLinks.length > 0 ||
  staleAllowListEntries.length > 0
) {
  process.exit(1);
}
console.log('Back links follow the navigation policy.');
