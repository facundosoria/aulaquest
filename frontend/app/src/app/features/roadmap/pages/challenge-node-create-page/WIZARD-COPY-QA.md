# Wizard review copy — issue #2738

## Scope

Only the Roadmap challenge-node wizard, its review helpers, adjacent specs and the
challengeNodeCreate dictionaries in es/en/pt are changed. No grading semantics,
HTTP fields, Challenges/Courses module, feature flags or duplicate-node rules change.

## Corrected behavior

- Existing/linked challenges use the shared grading-mode, rounding and timeout
  translations, just like the Rules screen, instead of rendering wire enums.
- The inherited threshold description respects settings.thresholdInclusive:
  false means score > threshold; true means score >= threshold. A value of 60
  therefore passes at equality only when the existing setting says so. The wizard
  does not reinterpret or overwrite that setting.
- The ordinary one-question summary was already singular in develop. Its coverage
  remains, and the one-question random-draw summary is now singular as well.
- Prerequisite chips distinguish content nodes, challenge nodes, milestones, units
  and nested subsections. Nested sections are identified by the existing picker
  parent path, not by a new contract alias or a guessed section type.
- Picking a challenge already linked anywhere in the open roadmap shows an
  informational callout naming its existing node. When editing, only the edited node is excluded: its own unique link does not show a notice, but a link to another node still does. Existing retry/reuse and selection behavior is kept;
  this is disclosure, not a new uniqueness rule or a mutation.

## Automated checks

Run the adjacent component and review-helper suites and core/i18n/dictionaries.spec.ts.
Regressions cover grading modes, rounding, timeout actions, both equality policies,
zero rewards, one-question draws, content/subsection labels and the existing-link
notice without writes. Keep full verify separate from tests; never run ng build locally.

## Manual acceptance on the corrected version

1. Link an existing challenge; review must show translated grading, rounding and
   timeout values, not AUTOMATIC/HALF_UP/SUBMIT. Confirm the general rules are still
   inherited unless explicitly edited.
2. Review a quiz with one question with and without random draw, then a multi-question
   quiz; check singular/plural and unchanged counts/points.
3. For 60 as the threshold, check the explanation with thresholdInclusive false and
   true; compare it with Rules. Do not change another team's grading implementation.
4. Select a content prerequisite, a challenge, a unit and a nested subsection; check
   the chip labels describe each item and saved rules retain their existing IDs/types.
5. Pick an already linked challenge and verify the notice names its node. Return to
   another challenge and verify the notice goes away. Do not create duplicates to
   test this on shared courses: use authorized disposable local fixtures.
6. Check translated callout announcement, keyboard, focus and zoom on the actual
   source/deployed SHA. The browser-access limit prevented agent visual acceptance;
   source tests and an older deployment do not establish those outcomes.

The notice is informational and introduces no request, so it does not silence or
repeat the global HTTP-error channel. No new styling or generic UI is introduced.

The Portuguese Roadmap material label uses the same `roadmapLabels.material.video` key as Spanish and English. The previous `VIDEO_EXTERNAL` translation key mismatch was also confirmed in develop `3900fb4442` before this correction. The linked-challenge notice regression mounts the actual page template so it checks rendered copy, not only computed state.

## Review follow-up

The linked-node lookup excludes only the current node ID, including when that node
appears before another match in the roadmap. Regressions cover editing with an
unlocked identity, keeping the node's own unique link, and retaining a warning for
a shared challenge. No save or creation is triggered by the notice.

For manual QA, repeat the notice check while editing a node: select a challenge
linked to a different node, then return to the original unique challenge. Confirm
the notice names the other node and disappears for the unique original link.
