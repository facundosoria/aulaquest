# Roadmap setup policy and navigation — issue #2743

## Scope

The existing course setting `multipleRoadmapsAllowed` determines whether another
roadmap may be created. This change adds no feature flag and changes no HTTP wire
contract, backend rule, Courses module, permission or global route.

With one or more existing roadmaps and the setting disabled, setup shows an
explanation and a link to the course roadmaps page containing the setting. It does
not offer a new draft, Add, or Confirm. Mutation entry points enforce the same rule
when invoked directly. Existing roadmaps remain intact.

Roadmaps, groups and settings must all finish loading successfully before setup
accepts mutations. A failed settings read uses the screen's error state and retry;
that request is quiet so the interceptor does not repeat the error. An open
confirmation closes when a refreshed policy no longer permits creation.

## Creation and partial-save behavior

A course with no roadmaps can still create its first shared roadmap while the
multiple-roadmap setting is off. The existing initial per-group setup workflow is
preserved: its confirmed multi-draft operation enables multiple roadmaps before
creating additional ones. The fix prevents an existing course from using setup to
bypass a disabled policy or enable it implicitly.

If a roadmap was created successfully but group assignment failed, a retry keeps
the created id. Even if the course policy subsequently disallows more roadmaps,
the page can finish that pending assignment without sending another create or
changing the setting. Add is not offered in that state.

The backend remains authoritative when the setting changes elsewhere or another
request creates a roadmap after the initial list read. `ROADMAP_MULTIPLE_NOT_ALLOWED`
selects the existing translated business message and the settings link, hides
creation controls and stops futile retries. Other recognized management errors
also retain their agreed translated explanations. Raw server detail is never used
as UI copy.

## Navigation

`roadmaps/setup` belongs to the **Course roadmaps** tab, not the learning map.
Choosing the chest from setup navigates to `roadmaps?tab=cofre`, so the URL and
route-derived breadcrumb no longer identify the setup page. Unrelated query
context is kept; a stale `roadmap` selection is removed. Returning to Course
roadmaps opens the list. Choosing the learning map from setup opens the primary
map without carrying a stale selection.

Chest navigation from the normal map or badges page retains the existing route
and viewport behavior. No change is made to the shared breadcrumb implementation.

## Automated verification

The focused suites are adjacent to the two affected pages:

- `roadmap-setup-page.component.spec.ts`: initial setup, name validation, group
  coverage, partial-save retries, blocked courses with one/two existing roadmaps,
  allowed existing courses, delayed settings, settings failure/retry, a policy
  refresh during confirmation, backend policy rejection, translated management
  errors and assignment-only recovery after the policy changes.
- `course-editor-page.component.spec.ts`: tab selection for setup, setup-to-chest
  navigation, query preservation, stale roadmap removal and existing map/badges/
  roadmaps/chest behavior.

Run tests separately from `npm run verify`: frontend verify runs lint and harness
controls, not tests or a production build. Do not run `ng build` locally. Use the
agreed Node and Angular worker limits for both operations.

## Manual acceptance on the corrected version

Use an authorized test course and a user allowed to manage its roadmaps. Do not
change another team's course or alter a shared course policy without its owner's
approval. Record the commit/deployed SHA, role, course and date; testing a previous
deployment is not evidence for this change.

1. With existing roadmaps and the setting off, open setup directly. Confirm the
   Course roadmaps tab is selected, the limitation is explained, the settings link
   reaches the existing toggle, and no draft/Add/Confirm control is offered.
2. With the setting on, open setup and confirm the normal form remains available.
   Check first-roadmap setup separately on an authorized empty fixture.
3. Delay or fail the settings GET using browser tooling. The form must not permit
   writes while the policy is unknown. A failure must show one notice with Retry;
   retry must read only the failed resource and respect its returned value.
4. Simulate the documented 409 on the create request, without changing real shared
   data. Confirm the explanation names the multiple-roadmap setting, no raw server
   detail is displayed, and another create is not offered as a retry.
5. Open the chest from setup. Confirm the URL no longer contains `/setup`, the
   breadcrumb no longer says Configure roadmaps, and the chest tab is selected.
   Return to Course roadmaps and the learning map. Repeat normal map/chest and
   badges/chest navigation to check their existing behavior.
6. Use keyboard only: reach Back and the settings link, confirm visible focus and
   activate with Enter. Check the state at 200% zoom and a narrow viewport; verify
   that the explanatory text and link wrap without hiding the next action.

Rendered checks, screen-reader announcements, zoom and actual breadcrumb appearance
remain manual checks until recorded against the corrected version. Source tests
and static UI inspection do not establish those outcomes.

## Design review boundaries

The change composes the existing institutional callout, link/button directive,
spinner and error-state components; it adds no CSS or design tokens. The source
detector is useful for mechanical checks but cannot prove rendered contrast,
keyboard focus, zoom or screen-reader behavior. The remaining acceptance work
above must be completed before marking a UI PR ready for approval.
