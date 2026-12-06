# Roadmap challenge editor implementation plan

## Scope and reference

The UVS reference was inspected through a student session. A closed activity
remains visible with dates, attempt limits and a time limit. This observation
does not define the teacher form or change the TPI domain contract.

The existing QA challenge in the authorized AulaQuest course was opened for
inspection. Visiting its steps and cancelling prompted a discard confirmation
although no fields had been edited.

## Implementation

1. Compare the loaded challenge and node values with their initial edit state.
2. Exclude step navigation from unsaved changes.
3. Keep departure confirmation for challenge, dates, publication and rule edits.
4. Explain that publication still requires dates and prerequisites to be met.
5. Cover untouched editing and editing followed by restoring the original value.

## Validation

The user ran the editor suite with 220 passing tests and npm run verify.
Report directory: roadmap-editor-5ec54746c6134790aeef312977df954f.
Verify runs lint and repository controls. The editor tests were run separately.

Visual verification with the updated local frontend is pending. The development
server started against the shared gateway, but the teacher could not sign in
locally with the credentials that work on the shared site. No updated visual
result is claimed from the shared deployment.

## Manual QA

1. Open the existing QA challenge and visit its steps.
2. Cancel without editing. No discard confirmation should appear.
3. Change a date or publication setting and cancel. Confirmation must appear.
4. Restore the original value. Cancelling should leave without confirmation.
5. Check the publication hint and keyboard navigation.
6. Discard the test edits without saving shared course data.

## Remaining boundaries

This change preserves the existing node contract. Independent hiding semantics
require confirmed acceptance criteria and are outside this patch. The automatic
tests cover the departure state, while visual QA and UI review remain pending.
