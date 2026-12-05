---
name: PDF Toolkit
description: A calm, document-first PDF workspace for Android and the web, in light and dark.
colors:
  light:
    background: "#F5F5F2"
    surface: "#FFFFFF"
    ink: "#16171B"
    muted: "#5D6068"
    hairline: "#E2E2DD"
    accent: "#4F50E0"
    accent-container: "#E9E9FF"
    success: "#17804D"
    error: "#CF3128"
  dark:
    background: "#0C0D0F"
    surface: "#16171A"
    ink: "#EDEDEA"
    muted: "#A2A5AD"
    hairline: "#2A2C31"
    accent: "#9D9EFF"
    accent-container: "#292A55"
    success: "#63D59D"
    error: "#FF8A80"
  brand: "#EF4A36"
  categories:
    organize: { light: ["#E7EEFF", "#2556D4"], dark: ["#1B2646", "#9FB9FF"] }
    edit: { light: ["#F0EAFF", "#6B3FD3"], dark: ["#2A2145", "#C9B4FF"] }
    convert: { light: ["#E3F5EB", "#14784A"], dark: ["#15332A", "#7DDBAA"] }
    protect: { light: ["#FFE9ED", "#C0264C"], dark: ["#3D1A23", "#FF9EB1"] }
    optimize: { light: ["#FFF1DC", "#9C5600"], dark: ["#3A2A12", "#FFC978"] }
typography:
  family: DM Sans (variable)
  numbers: IBM Plex Mono, only for page numbers, sizes and counts
  display: 34/40 SemiBold, -0.8 tracking
  heading: 26/32 SemiBold, -0.5 tracking
  title: 16/22 SemiBold
  body: 16/24 and 14/21
rounded:
  field: 10px
  chip: 12px
  card-small: 18px
  card: 24px
  dialog: 32px
---

# PDF Toolkit design system

Source of truth: `shared/src/commonMain/kotlin/org/example/project/pdf/DesignTheme.kt`, `DesignComponents.kt`, `DesignIcons.kt`, and `AppShell.kt`.

## Principles

1. **The document is the hero.** Chrome stays quiet: neutral surfaces, hairline edges, no decorative gradients.
2. **One primary action per screen.** Primary buttons are ink pills (black in light mode, near-white in dark mode). The indigo accent marks selection, focus, and progress, never decoration.
3. **Colour carries meaning.** Each tool category has one tint, used only on its icon tile. Green means done, red means error, brand red appears only in the logo.
4. **No explanatory filler.** A screen shows a title, at most one line of description, and the controls. Limits and warnings appear next to the control they affect, when they apply.
5. **Light and dark are equal.** Every token has both values. Theme changes cross-fade over 380 ms.

## Surfaces and elevation

Cards are `surface` with a 1 px hairline and no shadow. Shadow is reserved for things that float: a page being dragged, sheets, dialogs, and the welcome illustration. Thumbnails get a small 3 dp shadow so pages read as paper.

## Icons

One outline set on a 24 grid, 1.8 stroke, round caps (`ToolkitIcons`). Icons sit inside a category-tinted rounded tile on Home and in tool headings.

## Motion

All motion uses springs, so interrupted gestures stay smooth.

| Token | Spring | Used for |
|---|---|---|
| press | damping 0.6, stiffness 900 | Buttons and tiles shrink to 96% while pressed and spring back |
| emphasized | 0.82 / 420 | Content entering, cards settling, thumbnails revealing |
| smooth | 1.0 / 520 | Card resizing (`animateContentSize`), grid reflow |
| bouncy | 0.5 / 380 | Success badge |

| Moment | Behaviour |
|---|---|
| Navigate forward / back | New screen slides in from the direction of travel with a fade; the old one drifts the other way. |
| Open a tool | The tool's icon tile morphs from its Home tile into the tool heading (shared bounds). |
| Search | Results and tiles reflow with `animateItem`. |
| Options change | The surrounding card resizes smoothly. |
| Working | Indeterminate accent bar plus a scan line over a page glyph. |
| Result ready | Check circle pops in and its tick draws itself; confirm haptic. |
| Theme switch | Every colour cross-fades; the toggle icon swaps with a scale spring. |

With reduced motion, transitions become 120 ms fades and decorative loops stop.

## Screens

| Screen | Composition |
|---|---|
| Welcome (first run only) | Three pages fan out, "Every PDF tool. No uploads.", one line, **Get started**. No splash, no slides. |
| Home | Logo, theme toggle, Settings. File drop card (or the selected file's card). Search field. Tools grouped by category in a 2/3/4-column grid. |
| Search | Every action (about 90) is searchable by name and synonyms, e.g. "page numbers", "unlock", "jpg". Results open the owning tool. |
| Tool | Back button, tool heading with its icon, tool controls in cards, one primary action, result card. |
| Settings | Appearance (System / Light / Dark), purchases, ad privacy, a one-line privacy note. |
| Open PDF from link | Catalog entry under Convert. URL field and **Open PDF**. Returns Home with the file selected. |

## Layout

Phone: 16–20 dp gutters, 2-column tool grid. Tablet: 3 columns. Desktop web: centred 1160 px, 4 columns; tool content max 720 px. Touch targets at least 44 dp.
