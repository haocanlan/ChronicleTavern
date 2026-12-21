---
name: ChronicleTavern (编年史酒馆)
description: Celestial Star Atlas Observatory visual system for interactive short-script RPG storytelling and parallel-universe story branching.
colors:
  ember-reticle: "#bf4126"
  ember-reticle-hover: "#cc4a2e"
  ember-ink: "#faf6ee"
  champagne-gold: "#e4be74"
  champagne-gold-bright: "#f2d291"
  champagne-ink: "#0b111f"
  observatory-canvas: "#0d1526"
  midnight-rail: "#09101e"
  inspector-deep: "#0b1323"
  plate-navy: "#131e34"
  plate-hover: "#1b2a47"
  coordinate-well: "#0f192d"
  stardust-ivory: "#f2f0e6"
  celestial-slate: "#a6b5ce"
  azimuth-muted: "#7c8fac"
  aurora-positive: "#48c78e"
  crimson-negative: "#e85d5a"
  cinnabar-reticle: "#be4126"
  cinnabar-reticle-hover: "#a8361e"
  antique-gold: "#9a6816"
  chart-paper: "#f6f1e5"
  chart-rail: "#ece5d5"
  chart-inspector: "#efe8d8"
  chart-plate: "#fcf9f2"
  chart-hover: "#e6dec9"
  chart-input: "#f2ece0"
  astronomical-navy: "#141e33"
  engraved-slate: "#41506b"
  engraved-muted: "#5d6c87"
  verdigris-positive: "#1f7a4d"
  vermilion-negative: "#c42b2b"
typography:
  display:
    fontFamily: '"Noto Serif SC", "Spectral", Georgia, serif'
    fontSize: "2.75rem"
    fontWeight: 700
    lineHeight: 1.18
    letterSpacing: "-0.01em"
  headline:
    fontFamily: '"Noto Serif SC", "Spectral", Georgia, serif'
    fontSize: "2.125rem"
    fontWeight: 700
    lineHeight: 1.15
    letterSpacing: "0.01em"
  title:
    fontFamily: '"Noto Serif SC", "Spectral", Georgia, serif'
    fontSize: "1.1875rem"
    fontWeight: 700
    lineHeight: 1.3
    letterSpacing: "0.01em"
  body:
    fontFamily: '"Noto Sans SC", -apple-system, BlinkMacSystemFont, "PingFang SC", "Hiragino Sans GB", sans-serif'
    fontSize: "0.9375rem"
    fontWeight: 400
    lineHeight: 1.68
    letterSpacing: "0em"
  ui:
    fontFamily: '"Noto Sans SC", -apple-system, BlinkMacSystemFont, "PingFang SC", "Hiragino Sans GB", sans-serif'
    fontSize: "0.84375rem"
    fontWeight: 500
    lineHeight: 1.5
    letterSpacing: "0em"
  label-italic:
    fontFamily: '"Spectral", "Noto Serif SC", Georgia, serif'
    fontSize: "0.6875rem"
    fontWeight: 500
    lineHeight: 1.2
    letterSpacing: "0.02em"
  mono:
    fontFamily: '"JetBrains Mono", ui-monospace, SFMono-Regular, Menlo, monospace'
    fontSize: "0.6875rem"
    fontWeight: 500
    lineHeight: 1.35
    letterSpacing: "0.08em"
    fontFeature: '"tnum"'
rounded:
  xs: "4px"
  sm: "6px"
  md: "8px"
  full: "9999px"
spacing:
  xs: "6px"
  sm: "12px"
  md: "16px"
  lg: "20px"
  xl: "24px"
  2xl: "32px"
  3xl: "40px"
components:
  button-primary:
    backgroundColor: "{colors.ember-reticle}"
    textColor: "{colors.ember-ink}"
    typography: "{typography.ui}"
    rounded: "{rounded.sm}"
    padding: "9px 18px"
    height: "36px"
  button-primary-hover:
    backgroundColor: "{colors.ember-reticle-hover}"
    textColor: "{colors.ember-ink}"
  button-secondary:
    backgroundColor: "{colors.plate-navy}"
    textColor: "{colors.champagne-gold}"
    typography: "{typography.ui}"
    rounded: "{rounded.sm}"
    padding: "8px 16px"
    height: "36px"
  button-secondary-hover:
    backgroundColor: "{colors.champagne-gold}"
    textColor: "{colors.champagne-ink}"
  plate-card:
    backgroundColor: "{colors.plate-navy}"
    textColor: "{colors.stardust-ivory}"
    rounded: "{rounded.sm}"
    padding: "20px"
  plate-card-header:
    backgroundColor: "{colors.midnight-rail}"
    textColor: "{colors.champagne-gold}"
    typography: "{typography.mono}"
    padding: "0 16px"
    height: "40px"
  nav-item:
    backgroundColor: "{colors.midnight-rail}"
    textColor: "{colors.celestial-slate}"
    typography: "{typography.ui}"
    rounded: "{rounded.sm}"
    padding: "0 12px"
    height: "40px"
  nav-item-active:
    backgroundColor: "{colors.plate-navy}"
    textColor: "{colors.stardust-ivory}"
  coordinate-input:
    backgroundColor: "{colors.coordinate-well}"
    textColor: "{colors.stardust-ivory}"
    typography: "{typography.ui}"
    rounded: "{rounded.sm}"
    padding: "0 12px"
    height: "36px"
  segmented-switch:
    backgroundColor: "{colors.coordinate-well}"
    textColor: "{colors.celestial-slate}"
    typography: "{typography.ui}"
    rounded: "{rounded.sm}"
    padding: "3px"
  segmented-switch-active:
    backgroundColor: "{colors.plate-navy}"
    textColor: "{colors.champagne-gold}"
    rounded: "{rounded.xs}"
    padding: "6px 15px"
  star-map-node:
    backgroundColor: "{colors.plate-navy}"
    textColor: "{colors.stardust-ivory}"
    rounded: "{rounded.sm}"
    padding: "12px"
    width: "238px"
  star-map-node-current:
    backgroundColor: "{colors.plate-navy}"
    textColor: "{colors.stardust-ivory}"
---

# Design System: ChronicleTavern (编年史酒馆)

## Overview

**Creative North Star: "The Celestial Star Atlas Observatory"**

ChronicleTavern (夜空星图编年史观测台) treats interactive short-script storytelling as nocturnal astronomical cartography. Every playable script is cataloged like an engraved celestial plate, every narrative turn plots a coordinate along a constellation track, and every parallel-universe branch diverges as a dashed orbital path ready to be inspected or rewound. The interface balances warm, unhurried literary legibility with precision instrument clarity so evening readers can enter a story in seconds and stay immersed without visual fatigue.

The visual system deliberately refuses two clichés: generic charcoal-gray AI chat wrappers filled with neon badges and technical telemetry, and kitschy medieval wood-grain or faux-parchment tavern skeuomorphism. Instead, it pairs deep midnight-navy astronomical grounds with burnished champagne gold hairlines and a single focused ember reticle for active selection and primary creation. A first-class daytime polarity—Antique Engraved Chart Paper—translates the exact same cartographic hierarchy onto warm cream stock inked in astronomical navy, aged brass gold, and cinnabar red.

**Key Characteristics:**
- **Dual-Polarity Star Atlas:** Default Night Observatory (`#0d1526` midnight canvas) paired with one-click Antique Engraved Chart Paper (`#f6f1e5` cream archival stock) sharing identical spatial and typographic grammar.
- **Architectural Plate Framing:** Crisp `6px` corners, `1px` gold-tinted coordinate hairlines, and tonal surface stepping replace soft pillowy cards and heavy drop shadows.
- **Three-Voice Editorial Typography:** `Noto Serif SC` + `Spectral` for titles and literary framing, `Noto Sans SC` for dialogue and UI controls, and `JetBrains Mono` with tabular numerals for plate indices, node IDs, and turn telemetry.
- **Magnitude Star-Dot Notation:** Calibrated circular star-dots (`4px` to `8px`) encode navigation focus, script complexity, active timeline path, and current story node without loud pill clutter.
- **Restrained Reticle Focus:** Ember/cinnabar red (`#bf4126` / `#be4126`) marks only the single primary action or active reticle point on screen, letting champagne gold guide structural landmarks.

## Colors

The palette pairs nocturnal astronomical navies and daytime engraved chart paper with burnished gold cartographic rules and a tightly rationed ember-cinnabar reticle accent.

### Primary (Action Reticle & Brand Landmark)
- **Ember Reticle** (`#bf4126`, hover `#cc4a2e`, ink `#faf6ee`): Dark-mode primary creation CTAs, active navigation star-dot, and current timeline node indicator (≥4.8:1 contrast against `#faf6ee`).
- **Champagne Gold** (`#e4be74`, bright `#f2d291`, ink `#0b111f`): Dark-mode brand wordmark, serif page headers, active constellation edges, coordinate rules, keyboard focus rings, and milestone seals.
- **Cinnabar Reticle** (`#be4126`, hover `#a8361e`, ink `#fcf9f2`): Light-mode counterpart to Ember Reticle for primary creation actions and current timeline markers on chart paper.
- **Engraved Antique Gold** (`#9a6816`, hover `#865910`, ink `#fcf9f2`): Light-mode counterpart to Champagne Gold tuned to ≥4.6:1 contrast on archival paper for headings, active paths, and brass hairlines.

### Neutral — Night Observatory (Default Dark Theme)
- **Midnight Rail** (`#09101e`): Global collapsible sidebar, plate header bands, and left/mobile panel headers.
- **Inspector Deep** (`#0b1323`): Right-hand RPG status inspector background.
- **Observatory Canvas** (`#0d1526`): Main viewport canvas and Vue Flow star-map backdrop.
- **Coordinate Well** (`#0f192d`): Recessed text inputs, search fields, segmented tracks, and inset story-goal boxes.
- **Plate Navy** (`#131e34`): Primary elevated content plates, script cards, grouped settings lists, and star-map nodes.
- **Plate Hover** (`#1b2a47`): Interactive hover state for plates, sidebar links, dropdown items, and skeleton placeholders.
- **Stardust Ivory** (`#f2f0e6`): Primary prose, dialogue text, and active titles (warm ivory rather than harsh pure white).
- **Celestial Slate** (`#a6b5ce`): Secondary descriptions, inactive navigation labels, and supporting UI copy.
- **Azimuth Muted** (`#7c8fac`): Placeholders, inactive timestamps, dimmed branch metadata, and muted coordinate markers.

### Neutral — Antique Engraved Chart Paper (Light Theme)
- **Chart Rail** (`#ece5d5`): Global sidebar and plate header strips in light mode.
- **Chart Inspector** (`#efe8d8`): Right-hand RPG inspector column in light mode.
- **Chart Input** (`#f2ece0`): Recessed input wells, segmented switch tracks, and inset story-goal panels.
- **Chart Paper** (`#f6f1e5`): Primary daylight canvas and star-map ground.
- **Chart Plate** (`#fcf9f2`): Elevated card plates, dialogs, and star-map nodes.
- **Chart Hover** (`#e6dec9`): Interactive hover fill across lists, cards, and icon controls.
- **Astronomical Navy** (`#141e33`): High-contrast primary literary ink on chart paper.
- **Engraved Slate** (`#41506b`): Secondary descriptions and inactive controls on chart paper.
- **Engraved Muted** (`#5d6c87`): Placeholders, coordinates, and secondary captions on chart paper.

### Semantic Feedback
- **Aurora Positive** (`#48c78e` dark) / **Verdigris Positive** (`#1f7a4d` light): Positive RPG stat deltas, verified model connections, and unlocked progress feedback.
- **Crimson Negative** (`#e85d5a` dark) / **Vermilion Negative** (`#c42b2b` light): Negative RPG stat deltas, destructive delete actions, and error states.

### Named Rules
**The Ember Reticle Restraint Rule.** Reserve Ember Reticle (`#bf4126`) and Cinnabar Reticle (`#be4126`) for at most one primary creation CTA per viewport plus active reticle telemetry (the current navigation dot and active star-map node). Secondary buttons, borders, and page headings belong to Champagne Gold (`#e4be74`) or Engraved Antique Gold (`#9a6816`).

**The Dual-Atlas Polarity Rule.** Every surface, border, and ink value must map through `--tavern-*` custom properties so switching `data-theme` between `dark` and `light` preserves exact tonal hierarchy and ≥4.5:1 text contrast without hard-coded component hexes.

**The Warm Ivory Prose Rule.** Never render long-form story dialogue or UI headings in pure `#ffffff` on dark navy or `#000000` on chart paper; use Stardust Ivory (`#f2f0e6`) and Astronomical Navy (`#141e33`) to prevent halation during extended reading sessions.

## Typography

**Display Font:** `"Noto Serif SC", "Spectral", Georgia, serif` — Carries literary gravity and engraved-atlas authority for page titles, script plate names, and modal headers.

**Body Font:** `"Noto Sans SC", -apple-system, BlinkMacSystemFont, "PingFang SC", "Hiragino Sans GB", sans-serif` — Clean humanist CJK sans-serif optimized for long-form interactive fiction, dialogue bubbles, and compact UI controls.

**Label & Coordinate Fonts:** `"Spectral", "Noto Serif SC", Georgia, serif` (italic) for subtle bilingual brand subtitles (`ChronicleTavern`), paired with `"JetBrains Mono", ui-monospace, SFMono-Regular, Menlo, monospace` with `tabular-nums` for plate numbers (`PLATE 01`), branch indices (`1/3`), node IDs (`#12`), and turn telemetry.

### Hierarchy
- **Display** (`700`, `44px` / `2.75rem`, line-height `1.18`, tracking `-0.01em`, `text-wrap: balance`): Hero statements on the authentication stage (`44px`) and cold-start creation observatory (`42px`, `32px` mobile).
- **Headline** (`700`, `34px` / `2.125rem`, line-height `1.15`, tracking `0.01em`): Top-level view titles (`我的剧本`, `设置`) rendered in brand gold directly above the hairline header rule.
- **Title** (`700`, `19px` / `1.1875rem`, line-height `1.3`, tracking `0.01em`): Script plate card titles (`19px`), dialog headings (`18px`), and sidebar brand wordmark (`15.5px`–`17px`).
- **Body** (`400`, `15px` / `0.9375rem`, line-height `1.68`, tracking `0em`, measure `48ch`–`52ch` for intros): Narrative prose, dialogue streams, creation inputs, and explanatory copy.
- **UI Control** (`500`–`600`, `13.5px` / `0.84375rem`, line-height `1.5`, tracking `0em`): Sidebar navigation items (`13.5px`), segmented tabs (`13px`), compact card summaries (`12.5px`–`13px`), and buttons.
- **Label Italic** (`500 italic`, `11px` / `0.6875rem`, line-height `1.2`, tracking `0.02em`): Secondary Latin brand subtitle (`ChronicleTavern`).
- **Coordinate Mono** (`500`, `11px` / `0.6875rem`, line-height `1.35`, tracking `0.08em`–`0.1em`, `font-variant-numeric: tabular-nums`): Plate counters (`03 PLATES`), plate index strips (`PLATE 01`), star-map node IDs (`#42`), sibling ratios, and theme mode tags (`DAY` / `NIGHT`).

### Named Rules
**The Tabular Coordinate Rule.** Any numeric counter, turn indicator, stat delta, or node identifier must apply `.atlas-mono` or `.tabular-nums` so numbers align vertically and never jitter during streaming updates or graph navigation.

## Layout

ChronicleTavern uses a quiet, desktop-first observatory shell paired with strict hairline partitions and generous reading margins.

- **Global Navigation Shell:** Fixed collapsible left rail (`236px` expanded, `68px` collapsed on `lg` ≥1024px) bordered by a `1px` gold-tinted vertical hairline. Below `1024px`, the rail collapses into a slide-over drawer triggered from a `56px` sticky frosted top bar.
- **Standard Canvas Rhythm:** Scrollable views use `20px` horizontal / `24px` vertical padding on mobile expanding to `40px` horizontal / `32px` vertical padding on `lg+`, with an ambient top-right radial gold horizon glow (`.atlas-canvas`).
- **Container Max-Widths:** Script Gallery caps at `1320px` (`1` column `<768px`, `2` columns at `md: 768px`, `3` columns at `xl: 1280px`, `24px` grid gap); Authentication split stage caps at `1120px` (`12`-column grid at `lg+`); Settings caps at `780px` for focused single-column scanning.
- **Worldbooks Split Layout:** Fixed-viewport master-detail workspace with a `284px` left lore index rail (`--tavern-bg-sidebar`) and a fluid right detail editor.
- **Chat Workbench Three-Column Grid:** Full-bleed desktop theater at `xl` (`1280px+`) divided into `248px` (sessions & mounted worldbooks) / `minmax(0, 1fr)` (dialogue stream or Vue Flow star-map) / `288px` (RPG inspector), separated solely by `1px` subtle hairlines with `0px` grid gap. Below `1280px`, a `44px` top segmented bar switches cleanly among the three columns.
- **Spacing Scale:** Built on a compact `6px` / `12px` / `16px` / `20px` / `24px` / `32px` / `40px` progression—`12px`–`16px` inside compact controls and star nodes, `20px` inside plate bodies, `24px` between gallery plates, and `32px`–`40px` around desktop canvas edges.

## Elevation & Depth

Depth is communicated primarily through **tonal surface stepping and `1px` hairline coordinate borders**, not heavy shadows. Moving upward in the interface steps cleanly across the surface ladder: Midnight Rail (`#09101e`) → Observatory Canvas (`#0d1526`) → Coordinate Well (`#0f192d`) → Plate Navy (`#131e34`) → Plate Hover (`#1b2a47`), with an analogous five-step archival paper ladder in light mode.

- **Coordinate Hairlines:** Three calibrated border opacities carry structural separation—subtle (`rgba(228, 190, 116, 0.16)` dark / `rgba(20, 30, 51, 0.13)` light), standard (`rgba(228, 190, 116, 0.28)` dark / `rgba(154, 107, 26, 0.30)` light), and strong hover/focus (`rgba(228, 190, 116, 0.48)` dark / `rgba(154, 107, 26, 0.52)` light).
- **Frosted Overlays (`.tavern-floating-glass`):** `backdrop-filter: blur(20px) saturate(140%)` over `92%`–`94%` opaque overlay fills is strictly limited to floating dialogs, popovers, mobile sticky top bars, and floating HUD bars over the Vue Flow star-map—never on resting cards or sidebars.
- **Shadow Vocabulary:**
  - **Observatory Overlay (`--tavern-shadow`):** `0 22px 54px rgba(3, 7, 16, 0.62)` (dark) / `0 18px 44px rgba(20, 30, 51, 0.11)` (light) — Modals, message boxes, and the floating bottom star-map action dock.
  - **Observatory Float (`--tavern-shadow-sm`):** `0 6px 20px rgba(4, 9, 20, 0.42)` (dark) / `0 4px 14px rgba(20, 30, 51, 0.07)` (light) — Popovers, Vue Flow controls/minimap, and the centered cold-start hero plate.
  - **Current Star-Node Lift:** `0 10px 28px rgba(4, 9, 20, 0.45)` — Active reticle node in the story universe graph.
  - **Ember Reticle Halo:** `0 0 0 3px rgba(216, 85, 56, 0.16)` — Soft target ring around active magnitude star-dots.

### Named Rules
**The Tonal Plate Over Shadow Rule.** Resting plates, sidebars, and list rows must never cast drop shadows; rely on surface contrast and `1px` coordinate borders, reserving shadows exclusively for transient floating layers and the active graph node.

## Shapes

ChronicleTavern speaks in crisp cartographic geometry—architectural rectangles paired with astronomical circles.

- **Precision Micro-Corners (`4px`):** Tag filter buttons, inner active segmented tabs, coordinate plate counters, sibling ratios, ending seals, and skeleton bars.
- **Standard Instrument Frame (`6px`):** The unifying radius across coordinate plates (`.atlas-plate`), all primary and default buttons (overriding Element Plus pill rounds back to `6px`), inputs, textareas, sidebar nav items, and star-map nodes.
- **Overlay & Grouped Containers (`8px`):** Modals, popovers, grouped settings lists (`.apple-inset-group`), and the floating star-map action dock.
- **Astronomical Circles (`9999px`):** Reserved strictly for circular iconography and data indicators—astrolabe compass marks, magnitude star-dots, user avatars, micro stat bars, and optional branch label tags.

## Components

### Primary Ember Button
The unmistakable focal action for script creation, story submission, and active timeline resumption.
- **Anatomy & Shape:** Crisp `6px` corners (`36px` default height, `9px 18px` padding), `1px` ember border, `600` weight `Noto Sans SC`.
- **Color Roles:** Ember Reticle fill (`#bf4126` dark / `#be4126` light) with warm ivory ink (`#faf6ee` / `#fcf9f2`).
- **States:** Hover shifts to `#cc4a2e` (dark) or `#a8361e` (light) over `180ms` (`cubic-bezier(0.22, 1, 0.36, 1)`); focus displays a `2px` solid gold outline with `2px` offset; disabled drops to `55%` opacity (`cursor: not-allowed`).

### Secondary Gold & Default Plate Buttons
Quiet archival actions for secondary edits, filters, and graph operations that never compete with the ember CTA.
- **Anatomy & Shape:** `6px` corners (`36px` height, `8px 16px` padding), `1px` border, `500` weight.
- **Color Roles:** Plain Gold secondary uses `--tavern-accent-soft` fill, `--tavern-accent-border`, and gold ink (`#e4be74` / `#9a6816`). Default plate buttons use elevated plate fill (`#131e34` / `#fcf9f2`) with primary ink and standard hairline border.
- **States:** Plain Gold hover inverts cleanly to solid gold fill with dark/paper contrast ink (`#0b111f` / `#fcf9f2`); default hover shifts to hover plate fill with strong gold border and gold label.

### Coordinate Plate Card
The archival vessel for playable short scripts in the `/characters` gallery and featured observatory previews.
- **Anatomy & Shape:** `6px` outer plate (`1px` subtle hairline border) composed of four bands: a `40px` darker coordinate header bar (`PLATE 01` mono index + RPG mode + overflow menu), a `16:10` full-bleed portrait plate (or authored SVG orbital rings placeholder), a `20px`-padded body with serif title, inset bordered story-goal well (`12px 10px` padding, four-point star glyph), and two-line description, plus a hairlined footer with four magnitude dots and an amber `"开始入戏 →"` link.
- **States:** Hover lifts outer border to `--tavern-border-strong`, scales portrait subtly (`1.03` over `500ms`), and illuminates the serif title in brand gold.

### Magnitude Star-Dot Navigation Item
Minimalist sidebar index rows anchored by a calibrated right-hand magnitude dot.
- **Anatomy & Shape:** `40px` height, `0 12px` horizontal padding, `6px` corners, `16px` leading icon, `13.5px` label, and trailing magnitude dot (`6px` dormant, `8px` active ember reticle). Collapses to centered icon-only square in `68px` rail mode.
- **States:** Resting transparent with secondary ink; hover fills with `--tavern-bg-hover` and subtle hairline border; active route fills with `--tavern-accent-soft`, `--tavern-accent-border`, primary `600` ink, gold icon, and ember reticle dot with `3px` halo.

### Coordinate Search Input
Recessed precision text field for searching scripts, worldbooks, and story ideas.
- **Anatomy & Shape:** `6px` corners, `36px` standard height (`48px` in cold-start creation box), `0 12px` padding, recessed well fill (`#0f192d` dark / `#f2ece0` light), and `1px` inset hairline border.
- **States:** Hover strengthens border to `--tavern-border`; focus switches to a crisp `1.5px` inset brand gold ring (`--tavern-accent`); disabled mutes background to `--tavern-bg-pill`.

### Segmented Switch
Compact mode toggle used for RPG templates (`恋爱` / `冒险` / `纯剧情`), settings tabs, and star-map orientation (`纵向` / `横向`).
- **Anatomy & Shape:** `6px` outer recessed track (`3px` padding, `1px` subtle border) containing `4px` inner buttons (`6px 15px` padding, `13px` text).
- **States:** Inactive items sit transparent in secondary ink and brighten to primary ink on hover; active segment illuminates with `--tavern-accent-soft` fill, `--tavern-accent-border`, and `600` gold text.

### Star-Map Node (Signature Component)
Interactive parallel-universe timeline card rendered inside the Vue Flow story universe graph (`StoryUniverseGraph.vue`).
- **Anatomy & Shape:** `238px` fixed width, `6px` corners, `12px` padding, `1px` state-coded border on elevated plate fill. Header row shows magnitude dot, speaker name, `#id` mono coordinate, optional sibling ratio (`1/3`), and status pill (`当前` in ember fill or `已中断`); optional gold ending seal or branch label; 2-line prose excerpt (`12px`, `line-height: 1.52`); and a hairlined footer showing color-coded RPG stat deltas (`+12` / `-8`) or two compact `3px` micro-progress bars.
- **States:**
  - **Current Node (`.star-node--current`):** Ember border (`#bf4126` / `#be4126`), ember reticle dot, solid `当前` tag, and subtle lift shadow (`0 10px 28px rgba(4, 9, 20, 0.45)`).
  - **Active Path (`.star-node--active`):** Gold hairline border (`--tavern-accent-border`), lit gold dot, connected by solid `2.2px` gold edges.
  - **Alternate Branch (`.star-node--branch`):** Subtle border at `80%` opacity, connected by dashed `1.4px` (`5 4`) slate edges; hover restores `100%` opacity, strong border, and hover fill.
  - **Ending Reached (`.star-node--ending`):** Full gold border and four-point star ending seal badge.

## Do's and Don'ts

### Do:
- **Do** route every background, border, and ink value through `--tavern-*` CSS custom properties so both Night Observatory (`#0d1526`) and Antique Engraved Chart Paper (`#f6f1e5`) remain visually faithful.
- **Do** keep `6px` corners on all plates, inputs, buttons, and star-map nodes, reserving `9999px` circles strictly for astrolabe emblems, magnitude dots, avatars, and progress tracks.
- **Do** use `Noto Serif SC` + `Spectral` for titles and literary framing, `Noto Sans SC` for dialogue and controls, and `JetBrains Mono` (`tabular-nums`) for plate numbers, turn counts, and node IDs.
- **Do** limit Ember/Cinnabar Reticle (`#bf4126` / `#be4126`) to one primary CTA per viewport plus active reticle indicators, letting Champagne/Antique Gold (`#e4be74` / `#9a6816`) carry structural highlights.
- **Do** separate adjacent panes and grouped settings rows with `1px` subtle coordinate hairlines (`--tavern-border-subtle`) and tonal stepping rather than drop shadows.
- **Do** apply `backdrop-filter: blur(20px) saturate(140%)` (`.tavern-floating-glass`) only on transient floating surfaces such as dialogs, popovers, mobile headers, and graph HUD overlays.

### Don't:
- **Don't** introduce generic neutral grays (`#121212`, `#1e1e1e`, `#27272a`) or pure `#ffffff` / `#000000` prose text that break the midnight-navy and archival-paper ink harmony.
- **Don't** apply pill-shaped radii (`16px`–`9999px`) to primary buttons, script plates, or input boxes, and never revert Element Plus `.is-round` buttons to full capsules.
- **Don't** add faux parchment textures, wood-grain patterns, glowing neon cyberpunk gradients, or heavy drop shadows to resting cards and sidebars.
- **Don't** flood card footers or headers with stacked colorful badges; communicate script depth and active status through compact magnitude star-dots (`4px`–`8px`) and restrained coordinate labels.
- **Don't** place multiple Ember Reticle buttons side by side in the same toolbar or dialog footer; pair one Ember primary action with Gold plain or Default plate secondary actions.
- **Don't** omit `font-variant-numeric: tabular-nums` on RPG stat values, turn counters, or graph node coordinates.
