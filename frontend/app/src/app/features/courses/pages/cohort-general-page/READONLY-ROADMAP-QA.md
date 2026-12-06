# Issue 2757 — Read-only course content

A read-only viewer does not request the roadmap list. Automatically selecting a
single commission, or receiving a group query parameter, must not interpret that
unrequested list as an empty server response.

The General page derives its roadmap empty state only when its roadmap-list
request is enabled. Read-only viewers continue using the existing course section
read flow. Students and writers retain their roadmap list behavior.

Regression coverage includes a read-only professor and an archived-course gestor,
each with a single commission and an explicit group query. Existing student cases
continue to distinguish an empty list or a missing roadmap from request failures.

Run the cohort-general-page component suite and npm run verify separately.
Manual QA should confirm that a read-only account sees sections and their content
without write controls in the affected course. This local change has not yet been
validated in the deployed UI.
