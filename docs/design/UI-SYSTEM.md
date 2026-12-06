# PDF Toolkit UI system — Ink, Paper & Ember

The single source of truth for how every screen in the app and website looks, moves and speaks. Use it for new tools, reviews, and design hand-offs.

Code lives in `shared/src/commonMain/kotlin/org/example/project/pdf/`:

| File | Owns |
|---|---|
| `DesignTheme.kt` | Colour schemes, type scale, shapes, motion tokens, theme switching |
| `DesignIcons.kt` | The outline icon set (`ToolkitIcons`) |
| `DesignComponents.kt` | Workspace, headings, cards, messages, buttons, search, file entry, shadows |
| `DesignControls.kt` | Segmented control, sliders, steppers, chips, disclosure, page grid, reorder list, action bar |
| `HomeDesign.kt` | Mono labels, Home docks, bento, grouped tool lists, book preview |
| `AppShell.kt` | Navigation, transitions, Home, Settings, Welcome |

---

## 1. Point of view

A PDF app is a tool for serious documents: contracts, forms, IDs, invoices. It should feel like a **precise instrument**, not a promotions page. Three ideas carry the whole system:

1. **Ink and paper.** Monochrome surfaces in warm paper (light) or deep ink (dark). The document is the only thing with real, physical depth.
2. **One signal colour.** Ember orange (`#F2481B` / `#FF6235`) means "this is live": brand mark, selection, progress, the status dot. Nothing else is coloured.
3. **An editorial voice.** Large, calm sans headlines; small uppercase **monospace** labels for structure, status and numbers (`01 · MOST USED`, `READY`, `PDF · UP TO 20 MB`).

### What we avoid (the "service app" look)

- Rainbow icon tiles, per-category colours, gradient fills on UI chrome
- Glows, aurora backgrounds, glossy highlights
- More than one primary button on screen
- Paragraphs of helper text; marketing copy inside tools
- Paged lists with Previous/Next buttons
- Icons without labels for anything that isn't universal

---

## 2. Tokens

### Colour

| Role | Light | Dark | Use |
|---|---|---|---|
| `background` | `#F5F4F0` paper | `#0A0A0B` ink | Screen |
| `surface` | `#FFFFFF` | `#151516` | Cards, sheets, docks |
| `surfaceContainer` | `#F0EFEA` | `#1B1B1D` | Icon chips, inset areas, tracks |
| `surfaceContainerHigh` | `#E9E8E2` | `#232325` | Round icon buttons, dark-mode chips |
| `onSurface` | `#111112` | `#F1F0EB` | Text and icons |
| `onSurfaceVariant` | `#6A6964` | `#9B9A95` | Secondary text, mono labels |
| `outlineVariant` | `#E3E1DA` | `#27272A` | Hairlines and card borders |
| `primary` | `#111112` | `#F1F0EB` | The primary button (ink pill) |
| `secondary` (Ember) | `#F2481B` | `#FF6235` | Selection, progress, live status, the mark |
| `secondaryContainer` | `#FFE6DC` | `#3A170C` | Selected backgrounds |
| `tertiary` (Success) | `#1F8A4C` | `#4CC985` | Done, ready |
| `error` | `#C8241A` | `#FF7B70` | Errors only |

Rules:

- Ember never fills large areas. At most one ember element per region.
- Success green and error red appear only in status: messages, badges, dots.
- Text on paper stays at least 4.5:1 contrast; mono labels use `onSurfaceVariant`.

### Type

| Style | Size / line | Weight | Use |
|---|---|---|---|
| `displaySmall` | 34/40, −0.8 | SemiBold | Home headline ("Open a PDF") |
| `headlineMedium` | 26/32, −0.5 | SemiBold | Tool title |
| `titleLarge` | 19/25 | SemiBold | Card titles, file names |
| `titleMedium` / `titleSmall` | 16/22, 14/20 | SemiBold | Rows, buttons |
| `bodyLarge` / `bodyMedium` / `bodySmall` | 16/24, 14/21, 12/17 | Regular | Text |
| **Mono label** (`MonoLabel`) | 11/14, +1.3 tracking, uppercase | Medium, IBM Plex Mono | Section numbers, status, metadata, units |

DM Sans is the only sans. IBM Plex Mono is used **only** through `MonoLabel` and for numbers (page numbers, sizes, counts, degrees).

### Spacing, shape and elevation

- Spacing scale: 4, 8, 12, 16, 20, 24, 32. Screen gutters are 20 on phones; content is centred at 720–760 max width.
- Radii: field 10, chip 12, small card 18, card 24–28, pill 50%.
- Elevation is **physical**:
  - Paper (document previews, page stacks): real shadow 12–18.
  - Cards: 1 px hairline plus a soft 6–12 shadow (`cardShadow`), applied **outside** the `Surface`, because a Surface clips anything drawn inside it.
  - Pressed cards drop to about 2 so they feel pushed in.
  - Bars gain a surface and hairline only while content scrolls under them.

### Motion

All movement uses springs (`Motion` in `DesignTheme.kt`) so gestures can be interrupted.

| Token | Spring | Use |
|---|---|---|
| `press` | 0.6 / 900 | Press scale (0.96–0.985), lift changes |
| `emphasized` | 0.82 / 420 | Content entering, cards settling, thumbnails |
| `smooth` | 1.0 / 520 | Size changes, reflow, shades |
| `bouncy` | 0.5 / 380 | Success badge only |

| Moment | Behaviour |
|---|---|
| Navigate | Slides in the direction of travel (in from 1/5 of the width; out to 1/9) with a fade |
| Open a tool | Its icon or bento art morphs into the tool heading (shared bounds) |
| First arrival on Home | Bento tiles and groups cascade in, 35–70 ms apart, capped at 700 ms |
| Choosing a file | The empty dock is replaced; the page rises and turns into a book; actions cascade in |
| Working | The primary button becomes a progress pill with Cancel |
| Done | The tick draws itself; confirm haptic; the screen scrolls to the result |
| Reduce motion | 120 ms fades; loops stop; cascades and parallax off |

Haptics: `ContextClick` for taps, `SegmentTick` for steps and reorders, `LongPress` when picking something up, `Confirm` for success.

---

## 3. Components

| Component | When to use | Don't |
|---|---|---|
| `ToolkitWorkspace(bottomBar)` | Every tool screen. Scrolls content; pins one action bar | Put the primary button inside the content |
| `ToolHeading` | Top of every tool: icon chip, title, at most one line | Add explanations |
| `ToolActionBar` | The one primary action, which changes label by stage (Run, Save, Done) | Show two primary buttons |
| `RetroPanel` | A group of related options | Nest panels |
| `ChooseFileCard` | Empty state inside a tool | Use on Home (Home has its own dock) |
| `PdfFileCard` | The chosen file inside a tool; becomes the Home dock automatically | |
| `SegmentedControl` | 2–4 exclusive options | More than 4, or long labels |
| `ChoiceChips` | 5+ exclusive options (formats) | Multi-select |
| `SliderRow` / `NumberStepper` | Continuous or small integer values | Free-text number fields |
| `SwitchRow` | On/off settings | Checkboxes for settings |
| `Disclosure` | Advanced options (typed ranges, fine-tuning) | Hiding the main control |
| `PageGrid` | Picking pages. Tap toggles; long-press and drag selects a run | Typing ranges as the main path |
| `ReorderableColumn` | Ordering files or images | Up/Down buttons |
| `ToolMessage` | Inline success or error | Toasts for errors |
| `Hint` | One short caveat that matters (privacy, data loss) | General guidance |
| `MonoLabel` | Section numbers, status, metadata | Sentences |
| `SuccessBadge` / `PdfResultActions` | Result ready | |

### Writing

- Labels are verbs or nouns, sentence case: "Compress PDF", "Choose file", "Pages to use".
- Button labels state the outcome and count: "Split into 3 files", "Extract 4 pages".
- Mono labels are short facts: `READY`, `LOCKED`, `PDF · UP TO 20 MB`, `02 · ORGANIZE`.
- Errors say what to do: "Enter pages from 1 to 12."

---

## 3a. Home (approved design, December 2026)

Approved on the canvas *PDF Toolkit — Home redesign directions* (https://claude.ai/artifact/3MFu8pwq3JisCQwRqjBXNT). Dark theme = **Midnight**; light theme = **Paper (golden)**. Code: `HomeDesign.kt` and `AppShell.kt`.

| Part | Spec |
|---|---|
| Header | Ember mark 30 dp + "Toolkit" (titleMedium); 40 dp Search and Settings buttons (raised white in light, lit ink `#17171A` in dark) |
| Greeting | "Everything stays on this phone" (bodyMedium, muted) over "What are we / working on?" (displaySmall). Stays the same when a file is open |
| Hero card, empty | 184 dp, radius 28. Dark: `#1E1C2A→#121216` with violet `#7C6CFF` light top-right and ember `#F2481B` light bottom-left. Light: `#FFF4DE→#FBE7C2` with gold `#F2BE5C` and `#FFD696` lights. Mono tag "NEW DOCUMENT", "Open a PDF", one line, pill "Choose file" with a dot button, fanned pages on the right |
| Hero card, file open | Same surface. First page (104 × 136) with page edges and an eye badge; tap opens the preview. Then READY or LOCKED chip, replace and close buttons, file name, and PAGES, SIZE, PROTECTION rows |
| Tools | "Tools" or "Do something with it" + "All 19 ›". 4 × 2 squircles (62 dp, radius 20, 6 dp shadow; dark tiles get a lit top edge) |
| Recent | One card list: thumbnail, name, "12 pages · 2.4 MB", age in mono, chevron. Up to five; hidden while a file is open |
| All tools | Search plus grouped lists of every tool; reached from Search or "All 19 ›" |

---

## 4. Screen templates

### Home

```
[mark] PDF TOOLKIT                          (☾) (⚙)
● ON-DEVICE · NO UPLOADS
Open a PDF                                   ← displaySmall
┌──────────────────────────────────────────────┐
│ [paper stack]  Choose a file          (+)    │  ← tap anywhere; top sheet lifts
│                PDF · UP TO 20 MB             │
└──────────────────────────────────────────────┘
( Search 90 actions )
01 · MOST USED
┌ Merge ┐ ┌ Split ┐                              ← bento with looping illustrations
┌ Compress ┐ ┌ Scan ┐
02 · ORGANIZE
┌ [icon] Extract pages             › ┐            ← inset group with hairlines
│ [icon] Organize pages            › │
└ … ─────────────────────────────────┘
```

With a file open, the dock shows `● READY`, the real first page as a book, the name, replace/close buttons, and a 4 × 2 action grid (Compress, Split, Organize, Convert, Merge, Protect, Sign, Stamp).

### Tool

```
(‹)
[icon chip]
Tool title                                    ← headlineMedium
One optional line.
[file card]
[panel: the controls]
[result card, scrolled into view when ready]
──────────────────────────────────────────────  ← bar lifts while content scrolls under it
[      Primary action (changes by stage)      ]
```

### Result

The success badge, the file card with a preview, "Continue with another tool", then the bar turns into Save/Download and finally Done.

---

## 5. Accessibility

- Touch targets at least 44 dp; icon-only buttons have content descriptions.
- Every colour pair meets WCAG AA in both themes.
- Selection is never colour-only: a tick badge plus a thicker border.
- Live regions announce progress and results; drag reordering always has a tap alternative (organizer toolbar, or the "Type pages" disclosure for grids).
- Respect system font scaling; cards grow rather than truncate titles.

---

## 6. Checklist for a new screen

- [ ] Uses `ToolkitWorkspace` with exactly one `ToolActionBar`
- [ ] No colour other than ink, paper and ember (plus status colours)
- [ ] Every number, unit and status uses mono
- [ ] Helper text is at most one line, or a `Hint`
- [ ] Page choice uses `PageGrid`; ordering uses `ReorderableColumn`
- [ ] Works in light, dark and reduced motion; 360 dp wide and 1280 dp wide
- [ ] Result scrolls into view; the bar ends at Done

## 3b. Tool screens and controls (Dec 2026)

- **Top bar** — every tool uses `ToolTopBar(back, title, subtitle, icon, iconKey)`. The title is the tool name; the subtitle is live context fed by `ToolHeading` through `LocalToolBar` (falls back to the tool description). The icon tile morphs from the Home tile (`sharedTool("tool-icon-<Tool>")`).
- **Back** — navigation is a stack (`home|tools|Merge`). Back returns to where the user came from (All tools, Search, Home). `LocalToolBack` exposes it to custom headers such as Organize.
- **Never use Material defaults** for selection. Use the controls in `DesignPickers.kt`:
  - `OptionPicker` instead of dropdowns and "label ▾" buttons: a field card that opens a bottom sheet of large options.
  - `PillGroup` / `OptionPill` instead of `FilterChip`; selected pills invert to ink and grow a check.
  - `SegmentedControl` for 2–4 short, mutually exclusive choices.
  - `ToggleTile` instead of `Checkbox`; `ToggleTile(switch = true)` instead of `Switch`.
  - `ColorPills` for the Gold/Red/Blue/Green mark colours.
- **Speed** — no artificial waits. The only delays are entrance staggers (≤120 ms) and focus/scroll handoffs after a transition.

## 3c. Web and SEO

- `index.html` carries description, keywords, canonical, Open Graph, Twitter, theme-color (light/dark), manifest and JSON-LD (`WebApplication`, `WebSite`, `FAQPage`), plus a visually-hidden crawlable tool list.
- `tools/<slug>.html` — one static landing page per tool (title, description, HowTo + Breadcrumb JSON-LD) linking to `../?tool=<Tool>`; the app reads `?tool=` and opens that tool directly, skipping the intro.
- `sitemap.xml`, `robots.txt`, `manifest.webmanifest`, icons. Base URL is `https://dipinpj.github.io/RetroPDF/` — change it in all of these if a custom domain is added.
- The web build is WasmGC: Chrome/Edge 119+, Firefox 120+, Safari 18.2+ (iOS 18.2+), Samsung Internet 25+, DuckDuckGo on those engines. Older engines get a clear "update your browser" message instead of a blank screen.
