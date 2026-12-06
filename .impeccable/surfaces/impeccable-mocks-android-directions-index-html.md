---
version: 1
slug: "impeccable-mocks-android-directions-index-html"
primary_target: ".impeccable/mocks/android-directions/index.html"
related_targets: [".impeccable/mocks/android-directions/styles.css",".impeccable/mocks/android-directions/app.js"]
---

# Android design comparison

Mode: Operate. Browser-delivered design proposals for the native Android dashboard and lesson workspace, not an Android implementation or a replacement visual authority. User confirmed dashboard and lesson scope, then explicitly requested course-page drafts for all three directions. Preserve PRODUCT.md and DESIGN.md. All learning samples are synthetic and labelled.

## Structural exploration

Ordered grounded structures: 1. Focus Studio (one current lesson and a focused player); 2. Daily Session (today's short study sequence); 3. Course Notebook (section-first curriculum and reading); 4. Search Library (search-first course browsing); 5. Listening Queue (audio-first resumption); 6. Pocket Library (offline coverage and compact saved courses); 7. Practice Sequence (listen, repeat, record).

Surface deal: 6, 1, 3, seed:a98c453704b37ba2. Built-in question page returned exit 2 in this remote/headless environment; use an externally reachable standalone comparison and structured selection fallback. The user selected B, Focus Studio, and authorized native implementation and release.

## Direction contract

THESIS: Let the learner compare offline-first, focus-first and curriculum-first arrangements using the same lesson and brand. No production Android design changes until a direction is chosen.

OWN-WORLD: Inherit Academy forest, bright study green, pale green semantic surfaces, Montserrat headings and Source Sans reading. Standard Material-shaped actions, readable Android-scale text and 48px prototype touch targets; paired dark surfaces.

STORY: Compare three dashboards and full course overviews, enter each lesson, browse sample curriculum, inspect offline coverage and select a preferred concept. Synthetic learning data; local completion remains distinct from Academy progress.

FIRST VIEWPORT: Neutral comparison controls above three equally weighted phone previews. Pocket Library leads with explicit saved coverage, Focus Studio with a forest current-lesson region, Course Notebook with ordered course sections. Each shows a visible resume action.

FORM: Candidates 6, 1, 3; seed:a98c453704b37ba2. Signature interactions: saved-course filtering, direct resume-to-player and selected curriculum expansion. Short state transitions respect reduced motion. Daytime reading on a personal phone sets the light default; dark mode is explicitly available.

FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, DESIGN.md, and every shipping raster carrying its provenance

## Documentation boundary

DESIGN.md and .impeccable/design.json remain the existing visual authority. These are unapproved explorations using incumbent tokens, not a world replacement. Capture and review the browser prototypes as web artifacts, with their Android-target design constraints. No new raster assets are required.

## Preview verification

All three proposals have interactive dashboard and lesson previews, light/dark appearances, synthetic sample audio, curriculum, offline coverage, search/empty results and local completion feedback. Browser checks passed at 320, 390, 900, 1024 and 1440px. The independent finish review scored both fixes resolved (ship): removed the redundant Focus Studio eyebrow and made keyboard focus visible on forest surfaces. Screenshot and verification evidence: `.impeccable/review/android-directions/`. Focus Studio is now approved; existing DESIGN.md remains authoritative. Preview restart command and network URLs live in that directory’s verification.json.

## Course-page extension

The user requested course drafts before choosing a direction. Each proposal now includes a full-screen course overview, separate from the lesson player and collection list. Pocket Library puts saved coverage with a compact course summary; Focus Studio uses one forest current-lesson area below the course introduction; Course Notebook prioritizes expanded ordered sections with a persistent resume action. Each shows 3 original synthetic sample lessons in 2 sections, description, local progress, Contents/About views, lesson-title search and expandable sections. Course Notebook also has an Offline tab. Course rows, Course contents and Back controls connect full course and lesson pages. `?screen=course` opens this comparison directly. Focus Studio was subsequently selected for native implementation.

Course-extension verification: all three course pages passed responsive and interaction checks; original audio/practice/offline/selection regression flows also passed. Four light/dark desktop/mobile course captures were reviewed independently: disposition ship, no material fixes. Existing DESIGN.md and product context remain unchanged.

## Selected direction

The user chose Focus Studio and requested the released Android app match the proposed dashboard, course overview and lesson workspace. Native contract: continuous forest welcome/current lesson; bright Resume lesson; compact original-cover course rows; course introduction followed by forest continuation and Contents/About; one phrase at a time in a forest player, Listen/Repeat/Record tabs, provided normal and slow recordings, real device recording and visible local completion. Preserve content, video, quiz, offline and account behavior. Native implementation uses the existing Compose tokens in DESIGN.md; no replacement visual world.
