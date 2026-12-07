# Teacher My Quiz migration

Visual reference: `#screen-cuestionario-nuevo-profesor`, `#quiz-bank-dialog`,
`js/teacher-quiz.js`, and the untracked local `Panel de Cuestionario Neón
Retro.png` in the `feature/desafios-docente` mock branch.

Ownership was coordinated in frontend issue #270 with the historical el equipo del módulo owners.
The UI-kit edit/trash icon gap is tracked in UI-kit issue #51.

Only the composition of the quiz lives here. Creating the challenge and its
settings belong to el equipo del módulo and are not touched by this page.

## Real route and data

The existing route remains `/challenges/theoretical/authoring/:challengeId`.
No routes, backend contracts, DTOs, services, or endpoint paths were changed.

The page continues to use:

- the route's real Motor `challengeId`;
- `GET /api/theoretical-challenge/items` for the paginated, searchable bank;
- `GET /api/theoretical-challenge/items/{itemId}` for an on-demand preview, the
  editor of a bank question, the student view and the arcade mechanics;
- `POST /api/theoretical-challenge/items` for each new question when the
  questionnaire is saved;
- `PUT /api/theoretical-challenge/items/{itemId}` for each bank question edited
  in the composer, which the bank saves as a new version;
- `POST /api/theoretical-challenge/contents` through the existing
  `ContentCatalogService.compose()` mutation.

No mock bank, mock question, `localStorage`, synthetic backend/domain identifier,
or fallback challenge is included. Ephemeral UI keys exist only in component memory.

## Differences and contract dependencies

| Mock behavior                             | Angular behavior / dependency                                                                                                                                                                                                                                                                         |
| ----------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Editable quiz title                       | Omitted. `ComposeContentRequest`, `ContentSummary`, and `ComposedContent` have no title field.                                                                                                                                                                                                        |
| Cohort selector                           | Omitted as requested; it is not part of the theoretical-content contract.                                                                                                                                                                                                                             |
| Save local draft                          | The existing API composes a content on save; the action is labeled **Guardar cuestionario**, not draft. A server draft lifecycle needs an approved backend contract.                                                                                                                                  |
| Resume/discard an in-progress quiz        | Omitted. There is no draft identifier, load endpoint, or discard mutation.                                                                                                                                                                                                                            |
| Pending question stored in the local quiz | Kept in component memory as the request the editor built. On save, new questions are created and edited ones updated through the real bank API before the content is composed.                                                                                                                        |
| Mock bank and local duplicate set         | Real server bank; already selected item versions remain visible with an **Agregada** state and disabled action.                                                                                                                                                                                       |
| Inline mock preview                       | The page loads the real item detail only when its preview is opened.                                                                                                                                                                                                                                  |
| Code under the statement                  | Offered again: an "Agregar bloque de código" button under the statement opens the block (language and source). The code travels inside the statement as a fence; a block left blank is not saved.                                                                                                     |
| Three mock question types                 | Team decision while the composer is WIP, until further notice: new questions and the bank filter use multiple choice, short answer, open answer, matching, ordering, missing word and cloze. The backend accepts every type (HU12, HU13, HU37, HU38, HU40); bank questions of other types still show. |

## Layout: one workspace, no steps

The former four-step stepper (mode, questions, points, review) is replaced by a
single screen that fits the viewport on desktop, so every decision is visible at
once and nothing is repeated:

| Area                | What it holds                                                                                                                                       |
| ------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------- |
| Header              | Back action, title, and the quiz settings: presentation (classic/arcade), navigation, level (arcade only) and the multiple choice rule of the quiz. |
| Bank panel (left)   | Search as you type (debounced), type filter, preview in place, add one question or mark several and add them together, pagination.                  |
| Quiz panel (right)  | Drag or keyboard reordering, scale 0–10 / 0–100, progress towards the full score, "Repartir equitativamente" and "Nueva pregunta".                  |
| Footer              | What still blocks the save, with a link to that question, the student view and **Guardar cuestionario**.                                            |
| Editor drawer       | New question (type chosen first with option cards) or edit of a chosen one, reusing `TheoryItemFormComponent` and its validation.                   |
| Student view drawer | The quiz as the student answers it, with the points of each question and without the correct answers.                                               |

Below 60rem the panels stack and the page scrolls instead.

The bank panel (`ui/quiz-composer/quiz-bank-panel`) and the question row
(`ui/quiz-composer/quiz-question-row`) are presentational; the page owns the
selection, the points and the save.

## Points

Points split themselves (`data-access/quiz-points.ts`): the full score is shared
evenly among the questions whose points the professor did not type, and the
leftover cents go to the first one, so the sum always matches the scale. Typing a
value fixes it; the toggle on each row gives it back to the automatic split, and
"Repartir equitativamente" drops every fixed value. Changing the scale converts the fixed
values and splits the rest again. The stored contract does not change: points are
still sent on the 0–100 scale through `toStoredCents`.

## Multiple choice rule of the quiz

The professor picks, once for the quiz, how new multiple choice questions are
graded, with the same controls as the editor of each question: a select with
**Una correcta** or **Varias correctas** and, for several, the checkbox **Dar
puntaje parcial por cada acierto**. A wrong option always leaves the question at 0. The values are the existing `criterion.scoring.mode` of the bank:

| Select           | Partial score | Mode                    | Example with 3 correct answers         |
| ---------------- | ------------- | ----------------------- | -------------------------------------- |
| Una correcta     | —             | `SINGLE`                | Only one option is correct.            |
| Varias correctas | on            | `PARTIAL_WRONG_CANCELS` | 2 right: 2/3. Any wrong one: 0.        |
| Varias correctas | off           | `ALL_OR_NOTHING`        | 2 right: 0. All 3: full. Any wrong: 0. |

The editor of a question also offers **Pesos por opción (avanzado)** (`WEIGHTED`).

New questions are seeded with `criterion: { scoring: { mode, floor: 0 } }`: a
question never goes below 0, so it never takes points from the rest of the quiz.
The checkbox that made a question subtract points (floor −100 %) is no longer
offered for new multiple choice questions; it only appears on a question saved
with it, so the professor can take it off. Questions already in the bank keep
their own mode.

## Leaving and saving

Because no server draft contract exists, leaving the page loses the current
composition. When the questionnaire contains questions, a confirmation dialog
warns before the page's Back action navigates away. The same dialog covers every
other way out of the route (sidebar, navbar, browser Back) through
`unsavedChangesGuard` (shared in `challenges/data-access`), a `canDeactivate` guard that asks the page and resumes
the navigation once it is confirmed; it also closes any open drawer.

When the bank rejects a new or edited question during the save, the composition
stops, the questions already saved are kept as bank questions (so a retry never
creates them twice), and the editor opens on the rejected one with the fields the
service refused.

A save in flight is cancelled when the route is reused for another challenge or
the page is left, and a finished save only navigates to the quiz list while the
page still shows the composition it saved.
