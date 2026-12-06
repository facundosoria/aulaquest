# Help center handoff

Updated: 2026-11-04. The recovered implementation has been merged with develop and the challenge guide translated into English and Portuguese. Runtime and validation details below describe the original session; recheck them before use.

## Session instructions and scope

The user is building the professor help experience and wants to continue the remaining help
screens/articles in another session. The challenge creation guide was drafted in Spanish and
has been refined through several rounds of feedback. Preserve that work and use its final layout
as the reference for further articles, verifying each article against the real product.

- Use Rioplatense voseo in Spanish. The recovered challenge guide is translated into English and
  Portuguese; keep all supported dictionaries synchronized for further changes.
- Do not send ntfy notifications: the user explicitly disabled them during this session.
- Preserve the editable draft and any subsequent changes made by other contributors.
- Keep existing routes, sidebar and stable article IDs unless explicitly asked to change them.
- Help availability follows capabilities, not hardcoded role checks. Do not broaden access simply
  because an article is intended for professors.

## Product facts confirmed by the user

- The challenge catalog no longer exists. Do not direct people to it or describe it as an entry
  point. A registry of help articles in code is unrelated to that removed product feature.
- Create challenges from **Cursos → open the course → General → Añadir a sección → Desafío →
  Crear uno nuevo**.
- Publish from the roadmap itself.
- Sharing was removed. Do not document a share action.
- If another entry point or behavior cannot be found in the current feature code/screens, ask the
  user instead of inventing it.

## Implemented challenge guide

Article ID: `create-challenge`; required capability: `authorChallenges`.
Direct link: `/o/<organization-slug>/help?article=create-challenge`.

There are five main steps:

1. Open the course and choose the section.
2. Complete general fields.
3. Configure common rules.
4. Choose the challenge type and follow its instructions.
5. Save, incorporate into the course and publish from the roadmap.

Common rules use `GenericDataList` with two columns and dense spacing, with short definitions:
passing grade, attempts/retries, time limit, timeout behavior, opening/deadline, rewards, items,
and artificial intelligence. **Items and AI are separate entries.**

The type selector uses **`GenericSegmented` buttons**. Selecting Teórico or Práctico changes the
instructions below. The user rejected both disclosures and a carousel for this selector.

### Theoretical content

Four numbered steps:

1. Open the questionnaire editor.
2. Add a question, either new or from the bank. All question types appear inside this single step
   as bullet points, each with a brief description: multiple choice, true/false, short answer,
   numeric answer, open answer, matching, ordering and fill in the blanks.
3. Assign points; explain correction criteria for open answers.
4. Review the full questionnaire and save.

Do not turn individual question types back into separate numbered steps.

### Practical content

Seven numbered steps:

1. Choose language and technology.
2. Choose the challenge type. All modalities appear inside this single step as bullet points with
   brief descriptions: algorithms with automated tests, bug fixing, refactoring and SQL.
3. Write the instructions.
4. Prepare starter code and files.
5. Configure tests.
6. Review the rubric, correction and AI.
7. Preview and save.

Keep the modality-specific requirements: a bug-fixing test must detect the initial bug;
refactoring starts with functioning code; SQL requires prepared data. Previewing a draft does
not save changes or enable student attempts.

### Layout decisions to preserve

- Centered content, maximum width `80rem`. The user rejected both the initial narrow layout and
  the later full-width text. Keep comfortable line lengths and responsive spacing.
- Short descriptions, clear headings and grouped bullets instead of long paragraphs.
- Type instructions are numbered rows, with the heading above its description, separated by a
  subtle divider. Common rules are definitions rather than another numbered sequence.
- Scope the outer step layout to `.steps > li`. The previous `.steps li` selector accidentally
  affected nested lists and placed headings beside descriptions.
- Decorative previews remain below the selected instructions. The text must stand on its own.

## Where the guides come from

Since 2026-11-22 the Help Center reads the manual of the person's audience from `llm-service`
(`/api/llm/v1/help/features`), switched by `helpFromManual` in `src/environments/` (token
`HELP_FROM_MANUAL`, `data-access/help-source.config.ts`). With it on, the hand-written guides
described below are not shown: an audience with no active manual sees the "no manual yet" state.
Setting it to `false` brings the hand-written guides back. Each role reads its own manual: in local
dev, `proxy.conf.cjs` (the proxy of `npm run dev`) sends `/api/llm/v1/help` with the id and role of
the person signed in, not the fixed docente of the `/api/llm` entry. `npm run dev:help-mock` serves the manual
from the mock server (`npm run mock:auth`) through `proxy.conf.help-mock.cjs`. The migration plan
and what is left of it are in `docs/SPEC-help-center-manual-sections.md` §9.

## Files and content model

- `data-access/help-guides.ts`: `HELP_GUIDES` registers article IDs, categories, required
  capabilities and preview kinds. Order controls article/category order. Availability uses
  **all-of** semantics: every listed capability must pass `PermissionsService.can()`.
- `pages/help-center-page/help-center-page.component.{ts,html,css}`: search, filters and article
  rendering. Other guides still use `steps = [0, 1, 2]`; only `create-challenge` uses
  `challengeGuideSteps = [0, 1, 2, 3, 4]`. Its common rules, type steps and option IDs are explicit
  arrays in the component. Update those arrays when adding/removing corresponding content.
- `src/assets/i18n/es.json`: new Spanish content under `helpCenter.guides.create-challenge`.
  Includes `steps`, `sharedRules.steps`, `typeSelector`, `theoretical.steps/options` and
  `practical.steps/options`. Options have `label` and `description`; steps have `title` and `body`.
- `src/assets/i18n/{en,pt}.json`: English and Portuguese translations of the expanded guide.
- `ui/help-preview/help-preview.component.{ts,html,css}`: fictional example views, rendered inside
  `inert` and `aria-hidden`, with a translated caption. Reuse actual presentational feature
  components and `@2026-p4-fe/ui`; do not mount page containers or fetch real data. `inert` does
  not prevent initialization effects or requests.
- `BORRADOR-GUIA-PROFESOR.md`: recovered user-editable Spanish draft. Preserve it.
  It predates the final visual changes and still mentions disclosures; the implementation and
  decisions recorded above supersede that presentation detail.
- `data-access/help-guides.spec.ts`: capability filtering, search normalization and help dictionary
  coverage. `src/app/core/layout/sidebar/sidebar.component.spec.ts` covers scoped navigation.

Search indexes translated article title, goal, tip, step titles/bodies and category title. For the
challenge guide it also indexes common rules, both type instructions and option labels/descriptions.
Preserve that coverage when expanding content, even for the type that is not currently selected.

## Remaining help screens/articles

These registered articles still contain starter instructions and need review/expansion against
current product flows. They have not received the same detailed content pass as challenge creation:

| Article ID        | Subject                     | Required capabilities                                              |
| ----------------- | --------------------------- | ------------------------------------------------------------------ |
| `explore-course`  | Course navigation/content   | `listOwnCohorts`, `readCourseContent`, `configureCohortParameters` |
| `invite-students` | Student invitations         | `listOwnCohorts`, `configureCohortParameters`                      |
| `review-grades`   | Grade review                | `listOwnCohorts`, `correctAttempts`                                |
| `invite-user`     | Backoffice user invitations | `openBackoffice`, `readUsers`, `createUsers`                       |
| `change-role`     | Backoffice role changes     | `openBackoffice`, `readUsers`, `manageUserRoles`                   |
| `export-report`   | Backoffice report export    | `openBackoffice`, `useReportBuilder`                               |

Prioritize the professor-facing course, student and grade articles with the user. Backoffice
articles exist but are a separate capability scope; do not assume all professors can access them.
The user has not yet specified which remaining article to tackle first.

For each article:

1. Inspect the actual feature, labels, guards and available actions. Confirm uncertain behavior.
2. Draft concise instructions in Spanish and incorporate the user's content feedback.
3. Implement with existing generic components, semantic lists and accessible controls. Follow
   `docs/design/SKILL.md` and the applicable accessibility/standardization skills before UI edits.
4. Keep article IDs stable. If more than three steps are required, deliberately update rendering,
   search and relevant coverage; merely adding dictionary keys does not render them.
5. If adding an article/category/preview, update `HelpGuide`, `HELP_GUIDES`, capability coverage and
   matching dictionary structure. Keep all supported dictionaries in sync, unless the user explicitly requests a temporary draft.

## Validation status and next checks

The latest running Angular development-server recompilation completed successfully after the
question/modality grouping changes. `git diff --check` passed. This does not establish full lint,
test or visual approval. Browser automation via Orca reported `browser_unavailable`; no automated
visual inspection was completed. Existing compiler warnings outside help were present.

The original recovery session did not run the full test suite. The help dictionary parity and nested
challenge content are covered by the help guide spec; recheck the current results before release.

Before every frontend test/verify command, check `free -m` (at least 3 GB available RAM). Wrap the
command in a user systemd scope with 8 GB RAM, 2 GB swap and two CPU cores:

```sh
free -m
systemd-run --user --scope -p MemoryMax=8G -p MemorySwapMax=2G -p CPUQuota=200% -- \
  npm run verify
```

Stop and report if `systemd-run` is unavailable or memory is insufficient. Do not send ntfy.
Never run `ng build`. Use the Angular test runner for component specs; direct Vitest invocation
does not initialize Angular TestBed for the sidebar spec. Check search, filters, direct article
links, capability denial, segmented selection, keyboard navigation, mobile reflow and 200% zoom
when validating the UI. Switching languages needs another check after translations are completed.

The later conversation also proposed other teacher-facing articles; see `PROPUESTAS-RESTO-DE-PANTALLAS.md`.

## Local runtime context

At the end of the implementation session:

- App URL: `http://192.168.0.84:8000/o/tup/help`.
- `front-local-webapp-1` mounts this `develop-2` working tree at `/app` and runs the development server.
- `front-local-edge-1` and `front-local-mesh-1` were healthy.
- `help-center-netbird-relay` forwards host port 8000 to port 8001.
- `front-local-ingress-1` was deliberately stopped because it conflicted on port 8000.

Recheck live container state if needed; these are session observations, not a request to change the
stack or restart historical backend containers. Check the current Git status before continuing.
