# Product

<!-- impeccable:product-schema 1 -->

## Platform

web

## Users

Students solving practical programming challenges in the Electron desktop application.

## Product Purpose

Students run, inspect, reload and stop their frontend without interrupting the code-server IDE.

## Operating Context

The Electron application hosts code-server and one integrated preview tab per previewable component (each `BROWSER_DEV_SERVER` dev server and each previewable backend; the tab id is `preview:<alias>`).

## Capabilities and Constraints

The editor and frontend retain isolated sessions and safe navigation policies. Every dev server of the stack gets its own frontend preview tab, and closing one stops only that component. The main process owns window composition and lifecycle; student content receives no privileged preload.

## Accessibility & Inclusion

The integrated shell supports keyboard tab navigation, accessible controls and light/dark system themes.
