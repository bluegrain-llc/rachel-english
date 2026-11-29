---
name: "Rachel English"
description: "A native practice studio for enrolled Academy learners."
colors:
  academy-green: "#0E3327"
  academy-accent: "#71D343"
  academy-slate: "#36394D"
  light-on-primary: "#FFFFFF"
  light-primary-container: "#E7F5E3"
  light-secondary-container: "#DCF1D3"
  light-background: "#F4F7F4"
  light-surface: "#FFFFFF"
  light-surface-variant: "#EAF0EB"
  light-on-surface-variant: "#5D6469"
  light-container-lowest: "#FFFFFF"
  light-container-low: "#F1F5F1"
  light-container: "#EBF1EC"
  light-container-high: "#E4ECE5"
  light-container-highest: "#DDE6DF"
  light-outline: "#718477"
  light-outline-variant: "#DDE3DF"
  dark-primary: "#A6D7BA"
  dark-on-primary: "#103A29"
  dark-primary-container: "#234E3A"
  dark-on-primary-container: "#D1EEDB"
  dark-secondary: "#B7CCBE"
  dark-on-secondary: "#23382D"
  dark-secondary-container: "#2F4439"
  dark-on-secondary-container: "#D3E8D9"
  dark-background: "#101713"
  dark-surface: "#151E18"
  dark-on-surface: "#E1E8E1"
  dark-surface-variant: "#26342B"
  dark-on-surface-variant: "#BDCABD"
  dark-container-lowest: "#0B120E"
  dark-container-low: "#19231C"
  dark-container: "#1D2821"
  dark-container-high: "#28332C"
  dark-container-highest: "#333E37"
  dark-outline: "#8C9D8F"
  dark-outline-variant: "#415247"
typography:
  headline-large:
    fontFamily: "Montserrat"
    fontSize: "30sp"
    fontWeight: 600
    lineHeight: "38sp"
  headline-medium:
    fontFamily: "Montserrat"
    fontSize: "25sp"
    fontWeight: 600
    lineHeight: "33sp"
  headline-small:
    fontFamily: "Montserrat"
    fontSize: "22sp"
    fontWeight: 600
    lineHeight: "29sp"
  title-large:
    fontFamily: "Montserrat"
    fontSize: "20sp"
    fontWeight: 600
    lineHeight: "28sp"
  title-medium:
    fontFamily: "Montserrat"
    fontSize: "17sp"
    fontWeight: 600
    lineHeight: "24sp"
  title-small:
    fontFamily: "Montserrat"
    fontSize: "15sp"
    fontWeight: 600
    lineHeight: "22sp"
  body-large:
    fontFamily: "Source Sans 3"
    fontSize: "16sp"
    fontWeight: 400
    lineHeight: "25sp"
  body-medium:
    fontFamily: "Source Sans 3"
    fontSize: "14sp"
    fontWeight: 400
    lineHeight: "22sp"
  body-small:
    fontFamily: "Source Sans 3"
    fontSize: "12sp"
    fontWeight: 400
    lineHeight: "18sp"
  label-large:
    fontFamily: "Montserrat"
    fontSize: "14sp"
    fontWeight: 600
    lineHeight: "20sp"
  label-medium:
    fontFamily: "Montserrat"
    fontSize: "12sp"
    fontWeight: 600
    lineHeight: "18sp"
  label-small:
    fontFamily: "Montserrat"
    fontSize: "11sp"
    fontWeight: 400
    lineHeight: "16sp"
rounded:
  extra-small: "6dp"
  small: "10dp"
  medium: "14dp"
  large: "20dp"
  extra-large: "24dp"
spacing:
  space-4: "4dp"
  space-8: "8dp"
  space-12: "12dp"
  space-14: "14dp"
  space-16: "16dp"
  space-20: "20dp"
  space-24: "24dp"
  space-28: "28dp"
components:
  button-primary:
    backgroundColor: "{colors.academy-green}"
    textColor: "{colors.light-on-primary}"
    typography: "{typography.label-large}"
    height: "48dp"
  button-primary-dark:
    backgroundColor: "{colors.dark-primary}"
    textColor: "{colors.dark-on-primary}"
    typography: "{typography.label-large}"
    height: "48dp"
  button-featured:
    backgroundColor: "{colors.academy-accent}"
    textColor: "{colors.academy-green}"
    height: "52dp"
  button-tonal:
    backgroundColor: "{colors.light-secondary-container}"
    textColor: "{colors.academy-green}"
    height: "48dp"
  button-text:
    textColor: "{colors.academy-green}"
    typography: "{typography.label-large}"
  search-field:
    rounded: "{rounded.medium}"
  course-card:
    backgroundColor: "{colors.light-surface}"
    rounded: "{rounded.medium}"
    padding: "20dp"
  featured-lesson:
    backgroundColor: "{colors.academy-green}"
    textColor: "{colors.light-on-primary}"
    rounded: "{rounded.large}"
    padding: "24dp"
  information-panel:
    backgroundColor: "{colors.light-surface-variant}"
    rounded: "{rounded.medium}"
    padding: "16dp"
  lesson-row-selected:
    backgroundColor: "{colors.light-primary-container}"
    rounded: "{rounded.small}"
    padding: "14dp"
    height: "56dp"
  navigation-pane:
    backgroundColor: "{colors.light-container-low}"
    width: "300dp"
---
# Design System: Rachel English

## Overview

**Creative North Star: "The Practice Studio"**

Put the next study action first, then provide a quiet place to listen, read and repeat. Forest-green focus surfaces, pale green neutrals and restrained outlined collections distinguish the current lesson from the surrounding library. The Academy’s names, original covers and bundled licensed fonts maintain recognition.

This is a native Android Compose system with system-driven light and dark appearances. Familiar Material controls carry interaction, while bounded reading widths and a persistent curriculum on wide windows keep the learner’s place. The lesson workspace switches its entire type family to Source Sans 3 for continuous reading.

**Key Characteristics:**

- One focused current-lesson surface above quieter browsing.
- Montserrat hierarchy with Source Sans 3 body and lesson text.
- Semantic light/dark surfaces and native Material interaction.
- Bounded content widths and a persistent wide-window curriculum.

This system records the implemented 0.4.0 Android app. Native dimensions in the frontmatter use dp and typography uses sp; these are Android units, not browser CSS. Heights on interactive components are minimums. Component token entries describe the light variant unless named dark; the app selects paired semantic roles at runtime. Durable learning, offline and source constraints live in [APP_BEHAVIOR.md](APP_BEHAVIOR.md), with product context in [PRODUCT.md](PRODUCT.md).

Implementation authority: [AcademyTheme.kt](app/src/main/java/com/rachelenglish/companion/ui/theme/AcademyTheme.kt), [AcademyComponents.kt](app/src/main/java/com/rachelenglish/companion/ui/components/AcademyComponents.kt), the library and lesson components, and [MainActivity.kt](app/src/main/java/com/rachelenglish/companion/MainActivity.kt). Direction provenance: grounded practice studio, candidate 7, seed `1ddb21c7d2df90ac`; see the [surface contract](.impeccable/surfaces/m-rachelenglish-companion-mainactivity-kt-f7eb2c8c.md). No catalog world or approved composition supplied this system.

## Colors

Deep forest establishes focus; quiet green neutrals support long reading in both appearances. Frontmatter values are normative.

### Primary

- **Academy Forest** (`academy-green`): light primary and secondary roles, the contextual top bar, and the current-lesson focus surface in both appearances. White content is used on the fixed forest surfaces.
- **Pale Forest** (`dark-primary` / `dark-on-primary`): dark-appearance primary controls and headings.
- **Study Green** (light/dark primary-container pairs): selected curriculum rows and selected quiz choices. Light on-primary-container resolves to Academy Forest.

### Secondary

- **Quiet Sage** (light/dark secondary-container pairs): supporting tonal actions and selected navigation. The light scheme shares Academy Forest as its secondary; the dark scheme has explicit secondary and on-secondary roles.

### Tertiary

- **Academy Bright Green** (`academy-accent`): featured study action with Academy Forest content. The same pair supplies tertiary/on-tertiary in both appearances.

### Neutral

- **Cool Reading Ground** (light background/surface/container family): white reading surfaces, progressively stronger pale green containers and subtle dividers. Academy Slate supplies light on-background and on-surface.
- **Dark Reading Ground** (dark background/surface/container family): near-black green reading surfaces with pale text and quieter secondary text.
- **Boundary Greens** (outline/outline-variant pairs): distinguish fields and outlined collections without making every container equally prominent.
- Standard error and other unoverridden roles come from the installed Material 3 color scheme; they are not new Academy palette primitives.

**The Focus Rule.** Reserve the solid forest focus surface and bright-green study action for the featured current lesson; use quieter surfaces for supporting course browsing.

## Typography

**Display/Heading Font:** bundled Montserrat, regular and semibold.
**Body Font:** bundled Source Sans 3, regular and semibold.
**Lesson Font:** Source Sans 3 for every inherited role through `AcademyLessonTheme`.

The pairing keeps navigation and course hierarchy deliberate while supporting sustained reading. The app bundles font resources for offline use; there is no network font dependency.

### Hierarchy

The frontmatter mirrors the explicit Material role overrides. Headlines step from large through small; titles handle screen chrome, cards and sections; body sizes handle reading, summaries and supporting information; labels carry compact status and controls. `ScreenHeading` uses headline-medium, `SectionTitle` headline-small, the contextual bar title-medium, and course-card titles title-large. No custom display role is established; do not elevate inherited Material display defaults into a separate Academy system.

**The Reading Rule.** Use the bundled Source Sans family throughout the lesson workspace, including its headings and controls.

## Layout

The shell centers a content region capped at 920 dp. Lesson content narrows to 760 dp; sign-in narrows to 600 dp. At a signed-in window width of 840 dp or more, a 300 dp navigation/curriculum pane sits beside content. Smaller windows use a modal drawer capped at 360 dp. There is no bottom navigation bar.

Library, course, offline and settings screens share horizontal 24 dp and vertical 28 dp list padding, with 20 dp between principal blocks. Course-card interiors use 20 dp; the featured lesson uses 24 dp; lesson reading uses 16 dp. Compact gaps use the frontmatter spacing scale. Flow rows wrap supporting controls rather than forcing a fixed action row.

Interactive actions generally use at least 48 dp; curriculum rows use at least 56 dp and the featured action at least 52 dp. Lesson content scrolls between its contextual header and completion footer. The download-selection dialog is capped at 640 dp and 92% window height, with a scrollable selection region and reachable action footer. The shell handles system drawing insets and keyboard insets. Font scaling, landscape and wide windows remain verification cases.

## Elevation & Depth

Depth comes mainly from semantic surface tones and thin outlines. Ordinary course and recent-activity cards use a 1 dp outline-variant stroke. The transfer-details card uses Material card elevation (1 dp). The lesson header uses tonal elevation (1 dp), the mini-player uses tonal elevation (3 dp), and the download-selection dialog uses tonal elevation (4 dp). The lesson completion footer uses shadow elevation (4 dp) to separate a persistent action from scrolling content. Native Material supplies dialog, menu and control state treatments.

**The Native Depth Rule.** Use semantic surfaces and Material elevation at functional boundaries; keep course browsing quiet rather than adding ornamental shadows.

## Shapes

The theme defines five rounded-corner roles: extra-small through extra-large, with exact values in the frontmatter. Outlined cards and search fields use medium corners; information panels also use medium; the featured focus surface and download-selection dialog use large; selected lesson rows use small. Material controls retain their native capsule and state shapes. Icons are native Material vectors, not decorative text glyphs.

The implemented theme is authoritative over the direction brief’s provisional corner range. Original covers retain their own geometry and are fitted into the available area.

## Components

### Buttons

Native Material filled buttons carry the principal action; outlined, tonal and text variants support secondary choices. Semantic primary/on-primary pairings adapt to appearance. The featured action uses bright green with forest content. Minimum heights are specified in Layout. Native ripple, focus, pressed and disabled states remain Material behavior; there is no app-defined hover animation or custom transition duration.

### Cards / Containers

Course cards are quiet outlined reading surfaces with medium corners, title, real progress, optional offline coverage and wrapping actions. Recent activity uses the same surface/outline treatment with a smaller interior. The featured current lesson uses a solid forest surface, white foreground, a bright full-width study action and a quieter Course contents action. Information panels use surface-variant, an information icon, readable text and an optional recovery action.

### Inputs / Fields

`StudySearchField` is a full-width, single-line outlined field with medium corners, a search icon and a conditional clear action. Visible labels identify its purpose. Material supplies focused, disabled and error treatment. Account and download settings reuse native fields, switches and dialogs; do not substitute custom visual controls for these stateful primitives.

### Navigation

The shared contextual top bar remains forest with white title and icons in both appearances. Its title truncates to one line. The main menu uses native selected drawer items; lesson mode replaces it with searchable curriculum and expandable sections. Selected lesson rows use primary-container, an explicit selected semantic and completion icons with text labels. A course-return action remains in the lesson header, and Go to Dashboard remains in curriculum navigation.

### Lesson Practice

Audio controls, phrase soundboards and recordings use bounded native cards, wrapping actions and meaningful playback states. Source Sans 3 carries the entire workspace. Quiz choices use an outlined card, checkbox or radio semantics, and a primary-container selection with a stronger primary outline. Local completion and practice status remain explicit; the persistent non-quiz completion action includes the Academy sync limitation.

## Do's and Don'ts

### Do:

- **Do** use semantic Material color roles so light and dark appearances remain coherent.
- **Do** preserve original cover proportions and educational content; ordinary course covers use fit rather than decorative cropping.
- **Do** retain headings, selected-state semantics, descriptive control labels and readable status text alongside color.
- **Do** let controls wrap and content scroll under font scaling and narrow or landscape windows.
- **Do** use native Material ripple, focus and disabled states rather than inventing a parallel control system.

### Don't:

- **Don't** present partial downloads or local practice as complete offline coverage or official Academy progress.
- **Don't** replace the bundled fonts, recognizable collection names or original course covers with decorative substitutes.
- **Don't** introduce dashboard display typography into the lesson reading workspace.
- **Don't** publish paid lesson material or live account details in public screenshots; use labelled synthetic samples.

Evidence: final synthetic captures are under `.impeccable/review/{phone,phone-dark,phone-large,tablet,landscape}/showcase` with corresponding contact sheets. Public showcase rasters are unmodified Android screenshots of original synthetic sample material. [The provenance manifest](artifacts/verification/ui-redesign-showcases.json) records their capture method, source hashes and asset hashes. No generated illustration assets are part of this visual system. The sidecar’s self-contained browser snippets illustrate native components using numeric dp/sp-to-px translations; Compose remains authoritative for state rendering and sizing. No synthesized tonal ramps or custom motion tokens are introduced. Historical website evidence and the original behavior contract remain in APP_BEHAVIOR.md and Git history.
