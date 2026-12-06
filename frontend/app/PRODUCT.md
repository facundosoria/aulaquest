# Product

<!-- impeccable:product-schema 1 -->

## Platform

web

## Users

- **Platform superadmin**: operates the whole service. Creates organizations, invites each organization's first administrator, configures allowed email domains and branding, and suspends or reactivates organizations. Works from the `/platform` console.
- **Organization administrators**: run one tenant (university or institution) inside its own organization scope.
- **Teachers and students**: use the gamified learning experience inside a tenant.

## Product Purpose

A multitenant, gamified learning platform for universities and educational institutions, born at UTN TUP (Tecnicatura Universitaria en Programación). Each institution runs as an isolated organization with its own users, branding, and email domains. Success for the platform console means the superadmin can see the state of every organization and act on what needs attention without hunting for it.

## Operating Context

- The platform console lives under `/platform`, separate from organization-scoped routes.
- Organization data comes from the Users service (`/platform/organizations`): status (`ACTIVE` / `SUSPENDED`), creation and update dates, initial admin invitation (state, expiry), allowed email domains, and optional branding (display name, logo, primary color).
- The Users API exposes no per-organization usage metrics (students, activity, XP) yet. Anything that needs them requires a new backend endpoint.
- Platform audit log is available at `/platform/audit`.

## Capabilities and Constraints

- Angular 22 standalone, zoneless, signals; Vitest for tests.
- UI comes only from `@2026-p4-fe/ui` and the `--tpi-*` tokens. No hardcoded colors, font sizes, or font families. Missing components, tokens, or variants are proposed as issues in the ui-kit repo (`ui-kit#N`), never improvised silently.
- Mobile first.
- All code, identifiers, and comments in English; UI copy goes through i18n.

## Brand Commitments

- Tone: professional, with personality.
- Tenant branding (logo, primary color) belongs to each organization; the platform must stay legible regardless of the colors a tenant picks.
- Product name: the sign-in screen is headed by the fantasy name **Aulaquest** (`auth.login.title`, in every dictionary), with no subtitle. It does not say "TPI 2026" or tell the person to use their institutional email; the email field's own label and placeholder already do.

## Evidence on Hand

- Real organization records from the Users service (e.g. UTN, UBA, TUP cohorts in local dev).
- No usage analytics, testimonials, or growth data exist; do not fabricate them.

## Product Principles

1. Show what needs action before what merely exists.
2. Use only data the backend actually provides; mark gaps instead of faking them.
3. Each tenant should be recognizable at a glance, without tenant colors compromising contrast.
4. Shared UI lives in the kit: extend the library instead of forking components locally.

## Accessibility & Inclusion

WCAG 2.2 AA minimum: 4.5:1 text contrast, 3:1 for UI components and graphics, full keyboard operation, and `prefers-reduced-motion` respected.
