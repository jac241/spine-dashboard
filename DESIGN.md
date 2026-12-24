---
name: "MyJeffersonHealth Spine"
description: "High-contrast clinical design system for Thomas Jefferson Health System Spine Care, pairing Jefferson Deep Navy, sterile white surfaces, and electric blue telemetry accents."
---

## Overview

MyJeffersonHealth Spine is built for two distinct yet unified clinical experiences integrated with Epic MyChart: a **mobile-first Patient Suite** spanning three care phases (Outpatient Spine Health, Pre-Op Preparation, and 1-Year Post-Op Recovery), and a **desktop-first Surgeon Command View** for surgical schedules, live vitals, spinal imaging previews, and post-op alerts. The aesthetic is clean, clinical, and modern—grounded in crisp sterile white surfaces, Jefferson Deep Navy (`#152456`) structural anchors, and electric blue accents reserved strictly for critical data points, active states, and primary actions.

## Colors

The palette anchors on **Jefferson Deep Navy** (`#152456`) for authoritative navigation, headers, and primary actions, **Sterile White** (`#FFFFFF` and `#F7F9FC`) for clinical clarity, and **Electric Blue** (`#0050CC` / `#0266FF`) to spotlight critical telemetry, active recovery milestones, and primary interactive controls. Semantic status colors (`success`, `warning`, `error`) are reserved exclusively for clinical states—never decorative fills—and are always paired with explicit labels or icons.

```yaml
colors:
  light:
    primary: "#152456"
    on-primary: "#FFFFFF"
    primary-container: "#D6E3FF"
    on-primary-container: "#071C36"
    secondary: "#0050CC"
    on-secondary: "#FFFFFF"
    secondary-container: "#0266FF"
    on-secondary-container: "#FFFFFF"
    tertiary: "#364764"
    on-tertiary: "#FFFFFF"
    tertiary-container: "#ECF1FF"
    on-tertiary-container: "#1F314D"
    success: "#0F766E"
    on-success: "#FFFFFF"
    success-container: "#CCFBF1"
    on-success-container: "#134E4A"
    warning: "#B45309"
    on-warning: "#FFFFFF"
    warning-container: "#FEF3C7"
    on-warning-container: "#78350F"
    error: "#BA1A1A"
    on-error: "#FFFFFF"
    error-container: "#FFDAD6"
    on-error-container: "#93000A"
    background: "#F7F9FC"
    on-background: "#191C21"
    surface: "#FFFFFF"
    surface-dim: "#E1E2EA"
    surface-bright: "#FFFFFF"
    surface-container-lowest: "#FFFFFF"
    surface-container-low: "#F5F7FA"
    surface-container: "#EFF2F7"
    surface-container-high: "#E6EAF2"
    surface-container-highest: "#DCE1EB"
    on-surface: "#191C21"
    surface-variant: "#E1E2EA"
    on-surface-variant: "#44474D"
    outline: "#75777E"
    outline-variant: "#C4C6CE"
    inverse-surface: "#0B1F3A"
    inverse-on-surface: "#F2F0F3"
    inverse-primary: "#B5C7EA"
  dark:
    primary: "#B5C7EA"
    on-primary: "#071C36"
    primary-container: "#0B1F3A"
    on-primary-container: "#D6E3FF"
    secondary: "#8AA8FF"
    on-secondary: "#002B75"
    secondary-container: "#0266FF"
    on-secondary-container: "#FFFFFF"
    tertiary: "#9AACCE"
    on-tertiary: "#1F314D"
    tertiary-container: "#364764"
    on-tertiary-container: "#ECF1FF"
    success: "#5EEAD4"
    on-success: "#042F2E"
    success-container: "#134E4A"
    on-success-container: "#CCFBF1"
    warning: "#FCD34D"
    on-warning: "#451A03"
    warning-container: "#78350F"
    on-warning-container: "#FEF3C7"
    error: "#FFB4AB"
    on-error: "#690005"
    error-container: "#93000A"
    on-error-container: "#FFDAD6"
    background: "#0D131D"
    on-background: "#E4E2E5"
    surface: "#111927"
    surface-dim: "#0D131D"
    surface-bright: "#263144"
    surface-container-lowest: "#0A0F18"
    surface-container-low: "#151F2E"
    surface-container: "#1A2536"
    surface-container-high: "#222E42"
    surface-container-highest: "#2C3950"
    on-surface: "#E4E2E5"
    surface-variant: "#364764"
    on-surface-variant: "#C4C6CE"
    outline: "#8E9098"
    outline-variant: "#364764"
    inverse-surface: "#E4E2E5"
    inverse-on-surface: "#191C21"
    inverse-primary: "#0B1F3A"
```

## Typography

A three-role clinical type system ensures seamless visual consistency across both Patient and Surgeon views. **Wix Madefor Display** delivers crisp geometric authority for page titles and section headings. **Instrument Sans** provides high legibility for care instructions, clinical notes, and navigation. **Red Hat Mono** is used for vitals, pain scores, timestamps, vertebral levels (e.g., L4–L5), and telemetry readouts, always paired with `tabular-nums`.

```yaml
typography:
  display-lg:
    fontFamily: "Wix Madefor Display"
    fontSize: 36px
    fontWeight: 700
    lineHeight: 44px
    letterSpacing: -0.5px
  display-lg-mobile:
    fontFamily: "Wix Madefor Display"
    fontSize: 28px
    fontWeight: 700
    lineHeight: 34px
    letterSpacing: -0.25px
  headline-lg:
    fontFamily: "Wix Madefor Display"
    fontSize: 24px
    fontWeight: 600
    lineHeight: 32px
    letterSpacing: -0.25px
  headline-md:
    fontFamily: "Wix Madefor Display"
    fontSize: 20px
    fontWeight: 600
    lineHeight: 28px
    letterSpacing: -0.1px
  title-md:
    fontFamily: "Wix Madefor Display"
    fontSize: 16px
    fontWeight: 600
    lineHeight: 24px
    letterSpacing: 0px
  body-lg:
    fontFamily: "Instrument Sans"
    fontSize: 16px
    fontWeight: 400
    lineHeight: 24px
    letterSpacing: 0px
  body-md:
    fontFamily: "Instrument Sans"
    fontSize: 14px
    fontWeight: 400
    lineHeight: 20px
    letterSpacing: 0px
  label-lg:
    fontFamily: "Instrument Sans"
    fontSize: 14px
    fontWeight: 600
    lineHeight: 20px
    letterSpacing: 0.1px
  label-md:
    fontFamily: "Instrument Sans"
    fontSize: 12px
    fontWeight: 600
    lineHeight: 16px
    letterSpacing: 0.25px
  label-sm:
    fontFamily: "Instrument Sans"
    fontSize: 12px
    fontWeight: 600
    lineHeight: 16px
    letterSpacing: 0.4px
  mono-lg:
    fontFamily: "Red Hat Mono"
    fontSize: 28px
    fontWeight: 600
    lineHeight: 34px
    letterSpacing: -0.5px
  mono-md:
    fontFamily: "Red Hat Mono"
    fontSize: 14px
    fontWeight: 500
    lineHeight: 20px
    letterSpacing: 0px
  mono-sm:
    fontFamily: "Red Hat Mono"
    fontSize: 12px
    fontWeight: 500
    lineHeight: 16px
    letterSpacing: 0.25px
```

## Layout & Spacing

Both views share a unified **12-column Fluid Grid** on desktop (`max-w-[1440px]`, `24px` page margins, `20px`–`24px` grid gutters) anchored by a persistent top clinical header and a compact view switcher between **Patient View** and **Surgeon View**. Spacing adheres strictly to a `4px` base grid (`8px`, `12px`, `16px`, `24px`, `32px`). Below `1024px`, multi-column clinical grids collapse cleanly to single-column stacks while preserving card hierarchy.

```yaml
spacing:
  gutter-xs: 4px
  gutter-sm: 8px
  gutter-md: 16px
  gutter-lg: 24px
  gutter-xl: 32px
  section: 40px
  page-margin: 24px
```

## Elevation & Depth

Hierarchy relies on **tonal surface contrast** and **crisp 1px hairline borders** (`outline-variant`) rather than heavy drop shadows. The page canvas sits on cool sterile `background` (`#F7F9FC`), while primary clinical cards sit on pure white `surface` (`#FFFFFF`) with subtle `outline-variant` borders. Deep navy (`primary`) containers are used for high-priority clinical headers or active imaging viewports, creating unmistakable focal anchors without visual clutter.

## Shapes

Corner radii are disciplined and technical: `8px` (`DEFAULT`) for interactive controls and inputs, `12px` (`md`) for clinical data cards and imaging frames, and `9999px` (`full`) for status pills and avatars.

```yaml
rounded:
  sm: 4px
  DEFAULT: 8px
  md: 12px
  lg: 16px
  full: 9999px
```

## Motion & Micro-interaction

Motion is crisp, deterministic, and clinical—never bouncy or decorative. Interactive state transitions resolve in `120ms`, while panel or view switches decelerate smoothly over `200ms`. `prefers-reduced-motion` is respected across all transitions.

```yaml
motion:
  state-change:
    duration: 120ms
    delay: 0ms
    timingFunction: ease-out
  surface-enter:
    duration: 200ms
    delay: 0ms
    timingFunction: cubic-bezier(0.2, 0, 0, 1)
  surface-exit:
    duration: 150ms
    delay: 0ms
    timingFunction: cubic-bezier(0.3, 0, 1, 1)
```

## Voice & Content Strategy

- **Tone of voice:** Calm, precise, and reassuring in the Patient View; concise, scannable, and telemetry-first in the Surgeon View. Avoid marketing buzzwords.
- **Capitalisation:** Sentence case for instructions, alerts, and table cells; Title Case for clinical section headings and patient/surgeon names.
- **Numbers & Clinical Units:** Always use `tabular-nums` (`mono-lg`, `mono-md`, `mono-sm`) for pain scores (`3/10`), vitals (`118/76 mmHg`, `72 bpm`, `98% SpO2`), vertebral levels (`L4–L5`), and surgical times (`08:30 AM`).
- **Action Labels:** Verb-first, specific outcomes (`Log Pain Score`, `Review MRI Series`, `Acknowledge Alert`, `Confirm Care Step`).

## Components

Component implementations live as individual HTML sticker sheet files in
`components/`. Each file contains the canonical, styled HTML components with
`<!-- COMPONENT: name -->` comment markers. Read each file before use.

- **Badge** → `@components/badge.html` — `badge-numeric`, `badge-dot`
- **Button** → `@components/button.html` — `button-primary`, `button-icon`, `button-with-icon`
- **Card** → `@components/card.html` — `card-elevated`, `card-action`, `card-interactive`, `card-interactive-2`
- **Table** → `@components/table.html` — `table-standard`, `table-interactive`, `table-selectable`
