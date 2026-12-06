---
name: TPI Desktop editor shell
description: Restrained task-focused chrome extending the incumbent desktop UI
colors:
  surface: '#1e1f21'
  background: '#141516'
  text: '#e4e2dc'
  accent: '#c47a68'
typography:
  body:
    fontFamily: 'IBM Plex Sans, system-ui, sans-serif'
    fontSize: '14px'
    fontWeight: 400
  status:
    fontFamily: 'IBM Plex Sans, system-ui, sans-serif'
    fontSize: '12px'
  compact-status:
    fontFamily: 'IBM Plex Sans, system-ui, sans-serif'
    fontSize: '11px'
  close-control:
    fontFamily: 'IBM Plex Sans, system-ui, sans-serif'
    fontSize: '22px'
spacing:
  compact: '8px'
  control: '12px'
---

# Editor shell design

## Overview

Extend the incumbent restrained UI Kit rather than introducing a visual world. Product chrome recedes behind the editor and student application.

## Colors

The shell imports the existing token stylesheet. Accent marks selected navigation, not decoration. Error text uses the existing accessible danger-text token. A system light preference uses neutral light surfaces.

## Typography

Use the incumbent sans family and compact fixed-size labels. Status is subordinate to navigation.

## Layout

A 48px strip aligns tabs left and status/actions right. At narrow widths reduce padding rather than hiding essential actions. Native content occupies the remaining client area; dedicated tools occupy the right portion. An 8px trusted separator between preview and tools provides a stable drag target while preserving useful minimum widths for both panes.

## Components

Tabs expose selected state and roving keyboard focus. Close is separate from tab activation. Reload is disabled when no live application is available. Error content is readable inline, not a blocking modal. The vertical tools separator exposes range semantics, pointer resizing, and Arrow/Home/End keyboard resizing; its width preference is retained only by the current editor instance and clamps responsively.

## Do's and Don'ts

Preserve live native contents when switching tabs. Do not frame student content, add arbitrary URL controls or inject privileged UI into it.
