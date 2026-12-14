---
version: alpha
name: Taper Latch
description: "A bright, trustworthy iOS utility style: a sky-blue wash that dissolves into cool paper grey, heavy black SF headlines, and a tapered stack of lifted white cards — each one narrower and flatter than the one above — carrying bold six-digit codes with a small blue countdown beneath. One saturated system blue does all the acting: the capsule button, the countdown ring, the selected tab."
colors:
  primary: "#0A7AFF"
  accent: "#1C8FE6"
  light:
    sky-top: "#9EC6F8"
    sky-mid: "#D3E4F8"
    canvas: "#F1F2F5"
    surface: "#FFFFFF"
    ink: "#0A0B0F"
    text: "#24262C"
    secondary: "#70747E"
    tertiary: "#A9ADB6"
    hairline: "#DFE1E6"
    blue: "#0A7AFF"
    tick: "#1C8FE6"
    blue-wash: "#E4EFFD"
    blue-soft: "#BBD6F7"
    shadow: "#1F3A5F"
    mint: "#22B573"
    amber: "#E89A1C"
    night: "#0D0E11"
  dark:
    sky-top: "#14325C"
    sky-mid: "#0F1F38"
    canvas: "#0B0C10"
    surface: "#1A1C22"
    ink: "#F5F6F8"
    text: "#DCDEE3"
    secondary: "#9498A2"
    tertiary: "#5F636D"
    hairline: "#2A2D35"
    blue: "#2E8FFF"
    tick: "#4AA8F0"
    blue-wash: "#15263F"
    blue-soft: "#24456F"
    shadow: "#000000"
    mint: "#35C987"
    amber: "#F0AD3D"
    night: "#000000"
typography:
  display: { fontFamily: SF Pro, fontSize: 33px, fontWeight: 800, lineHeight: 1.12, letterSpacing: -0.4px }
  screen-title: { fontFamily: SF Pro, fontSize: 34px, fontWeight: 800, lineHeight: 1.1, letterSpacing: -0.5px }
  hero-code: { fontFamily: SF Pro, fontSize: 50px, fontWeight: 700, lineHeight: 1.0, letterSpacing: 0.2px }
  code: { fontFamily: SF Pro, fontSize: 22px, fontWeight: 700, lineHeight: 1.0, letterSpacing: 0.2px }
  countdown: { fontFamily: SF Pro, fontSize: 14.5px, fontWeight: 700, lineHeight: 1.0 }
  section: { fontFamily: SF Pro, fontSize: 20px, fontWeight: 700, lineHeight: 1.2 }
  row-title: { fontFamily: SF Pro, fontSize: 18px, fontWeight: 500, lineHeight: 1.2 }
  row-meta: { fontFamily: SF Pro, fontSize: 13.5px, fontWeight: 400, lineHeight: 1.25 }
  body: { fontFamily: SF Pro, fontSize: 17px, fontWeight: 400, lineHeight: 1.3 }
  pill: { fontFamily: SF Pro, fontSize: 17px, fontWeight: 600, lineHeight: 1.0 }
  tab: { fontFamily: SF Pro, fontSize: 10.5px, fontWeight: 600, lineHeight: 1.0 }
rounded:
  tile: 9px
  stack-card: 14px
  card: 18px
  bar: 7px
  pill: 9999px
  dock: 9999px
spacing:
  margin: 18px
  card-padding: 16px
  row-v: 11px
  taper-step: 10px
  taper-overlap: 5px
  section-gap: 30px
  pill-height: 50px
  dock-height: 62px
---

## Project overrides

- **Android Compose adaptation**: Implements Taper Latch's clear morning sky gradient (`#9EC6F8 → #D3E4F8 → #F1F2F5`, dark `#14325C → #0F1F38 → #0B0C10`), lifted pure-white `18dp` cards with navy-tinted shadow (`#1F3A5F`), and seamless grouped white list rows with `1dp` inset hairlines (`#DFE1E6`).
- **Preserved product controls**: Retains Shizuku authorization and UserService binding, multi-user / phone clone (`主用户` / `XSpace`) space selector pills with per-user cache, name/package search, All/User/System filters, real app icons (with gradient SF/Material fallback tiles), tap-to-uninstall confirmation, long-press copy package name, and execution log viewer.
- **Destructive action & accessibility**: Reserves semantic danger red (`#D92D20` light / `#F04438` dark) strictly for destructive uninstall confirmation and error states, enforces `≥ 48dp` touch targets, `17sp` white text on saturated primary/destructive pills, and full edge-to-edge `WindowInsets` + IME handling.

# Design System: Taper Latch (iOS)

All dimensions are iOS points (front matter writes `px`; 1px = 1pt). Reference device: iPhone 17 Pro, 402pt wide. The sample product is **Latchkey**, a fictional vault for two-step verification codes.

## 1. Visual Theme & Atmosphere

Taper Latch looks like a clear morning: the top of every screen is a soft sky blue (`#9EC6F8`) that fades through pale blue (`#D3E4F8`) into a cool paper grey (`#F1F2F5`) by roughly mid-screen. There is no nav bar and no texture — just air, and on it, white objects with blue-tinted shadows.

The signature move is **the tapered stack**. Three white cards sit on top of each other like a short staircase seen from above: the first is full width with the deepest shadow, the second is 10pt narrower on each side and overlaps 5pt underneath, the third narrower again. Type and tiles shrink by a hair on each step. On the cover the staircase continues into a flat white list whose rows lose opacity until they vanish. The same staircase reappears on the detail screen as time — the current code on the wide card, the next two codes tapering away below it.

**Key Characteristics:**
- Sky wash `#9EC6F8 → #D3E4F8 → #F1F2F5` over the top 360–470pt, then flat canvas
- Tapered stack: 3 lifted cards, each inset +10pt per side, overlapping 5pt, shadow weakening per step
- Bold tabular codes split `521 156`; seconds in bold blue `#1C8FE6` beneath
- Heavy (800) black headlines; one blue capsule CTA, 50pt tall, with a blue glow
- Gradient service tiles with a white SF Symbol — never a real logo
- Navy-tinted shadows (`#1F3A5F`); floating white capsule dock

## 2. Color Palette & Roles

### Ink & type
- **Ink** `#0A0B0F`: headlines, codes, account names, cover body copy.
- **Secondary** `#70747E`: account handles, labels, captions.

### Surfaces
- **Sky** `#9EC6F8 → #D3E4F8`: the atmospheric header gradient, always fading into canvas.
- **Canvas** `#F1F2F5`: the cool grey ground below the sky.
- **Surface** `#FFFFFF`: every card, the dock, circular icon buttons, secondary pill.
- **Hairline** `#DFE1E6`: 1pt row separators inside cards, inset to the text edge.

### Blue discipline
- **Action Blue** `#0A7AFF`: primary pill, back chevron, ring strokes, today's bar, selected tab, filled `+` button.
- **Tick Blue** `#1C8FE6`: the countdown numeral and small positive deltas — slightly softer so it reads as data, not a button.
- **Blue Wash** `#E4EFFD` / **Blue Soft** `#BBD6F7`: ring tracks, inactive bars, chips, page dots.
- **Mint** `#22B573`: the single "Encrypted / in sync" status. **Amber** `#E89A1C`: codes with ≤5s left and "needs setup" counts. No red anywhere.

## 3. Typography & Hierarchy

| Role | Font | Size | Weight | Tracking | Use |
|---|---|---|---|---|---|
| Display | SF Pro | 33pt | 800 | −0.4 | Cover headline, centred, 2 lines |
| Screen Title | SF Pro | 34pt | 800 | −0.5 | "Codes", "Vault Health" |
| Hero Code | SF Pro | 50pt | 700 | +0.2 | Current code on detail |
| Code | SF Pro | 19–23pt | 700 | +0.2 | Row codes; shrinks 1pt per taper step |
| Countdown | SF Pro | 14.5pt | 700 | 0 | Seconds under a code, Tick Blue |
| Section | SF Pro | 20pt | 700 | 0 | "Pinned", "All accounts" |
| Row Title | SF Pro | 16.5–18pt | 500 | 0 | Account name |
| Row Meta | SF Pro | 13.5pt | 400 | 0 | Handle / email in Secondary |
| Pill | SF Pro | 17pt | 600 | 0 | Button labels |

Principles: only two weights carry the system — heavy for headlines, bold for numbers; everything explanatory is regular or medium. All digits use `.monospacedDigit()` so codes never jitter.

## 4. Component & Surface Craft

- **Taper card**: white, 14pt continuous radius, padding 14h / 11v. Shadow `#1F3A5F` at 20% / r12 / y6 on step 0, then 16% / r10 / y5, then 12% / r8 / y4. Horizontal inset = step × 10pt; vertical overlap −5pt; z-order descends.
- **Account row**: tile · name over handle · right-aligned code over countdown. 12pt gap between tile and text.
- **Service tile**: rounded square, radius = 24% of size, diagonal two-stop gradient, white semibold SF Symbol at 46% of size.
- **Fading list** (cover only): flat white sheet inset 30pt, 1pt hairlines, row opacity 1 → 0.82 → 0.48 → 0.2, masked to clear at the bottom.
- **Grouped card**: white, 18pt radius, shadow 6–7% / r14 / y5, rows separated by inset hairlines.
- **Primary pill**: full capsule, 50pt, Action Blue, white 17pt semibold, glow `blue 28% / r12 / y6`. Inset 56pt per side on the cover so it reads as an object, not a bar.
- **Dock**: floating white capsule, 62pt tall, 22pt side margins, shadow 16% / r18 / y8; four items.
- **Nav chrome**: a bare blue chevron (optionally with a blue label) top-left. No bar, no blur, no divider.

## 5. Layout, Spacing & Rhythm

- Screen margin 18pt; the stack's widest card touches that margin.
- Section gap 30pt; card-to-card gap 14pt; bottom inset 110pt to clear the dock.
- One tapered stack per screen. It is always the first content object under the sky.

## 6. Data, Media & Interactive States

- **Countdown ring**: Blue Wash track, Action Blue arc, round caps, starts at 12 o'clock; 5pt stroke at 54pt (detail), 2.5pt at 14pt (badge). Seconds centred in bold Tick Blue.
- **Bars**: 22pt wide, 7pt radius, Blue Soft at 60%; the current day is solid Action Blue and its label turns blue and bold. No gridlines, no axis.
- **Expiring**: at ≤5s the countdown numeral turns Amber; the code itself never changes colour.
- **Future codes**: ink at 62% then 30% opacity on narrower cards — visible but clearly not yet valid.

## 7. Do's & Don'ts

**Do**
- Let the sky fade completely into canvas — the gradient must have no visible bottom edge.
- Keep the taper regular: equal inset steps, equal overlap, shadows that weaken with depth.
- Keep codes bold, black, tabular, with exactly one space in the middle.
- Draw service tiles as gradient squares with generic SF Symbols.

**Don't**
- Don't use real brand logos or brand names for sample accounts.
- Don't use neutral black shadows; tint them navy and keep them soft.
- Don't put more than three lifted cards in a stack — the fourth item belongs in a flat list.
- Don't use system `List`/`Form` grouped styles, large nav bars, or blurred toolbars.
