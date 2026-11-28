# CI/CD speed plan

## Baseline

Measured on 2026-11-28 before these changes. Durations include queue and job
startup time; runner and network variation make single-run comparisons approximate.

| Run | Scope | Total | Build job | Device job |
| --- | --- | --- | --- | --- |
| [46176417806](https://github.com/bluegrain-llc/rachel-english/actions/runs/46176417806) | PR | 4m57s | 3m25s | 4m53s |
| [46177034100](https://github.com/bluegrain-llc/rachel-english/actions/runs/46177034100) | PR | 4m59s | 3m21s | 4m55s |
| [46177992944](https://github.com/bluegrain-llc/rachel-english/actions/runs/46177992944) | PR | 6m33s | 5m29s | 6m29s |
| [46178603072](https://github.com/bluegrain-llc/rachel-english/actions/runs/46178603072) | main | 6m40s | 4m53s | 6m36s |

The latest signed release, [46177605873](https://github.com/bluegrain-llc/rachel-english/actions/runs/46177605873),
took 10m42s, including 4m51s for signing, verification and publication.
Website publication alone took 54s in [46178645552](https://github.com/bluegrain-llc/rachel-english/actions/runs/46178645552).

The build job spends 25–52s installing and running Chromium before starting
Gradle. Both Android jobs compile debug and instrumentation code independently.
Gradle task output caching is disabled. The basic Gradle Actions provider restores
no state on the most recent main run, so merely adding a cache flag is insufficient.

## Stages

1. **Separate website checks.** Run Python tooling tests, signed-APK website
   verification, four Chromium viewport checks and site artifacts in their own
   parallel job. Preserve Android job names, commands and reports. Cancel superseded
   PR runs, with separate concurrency groups for reusable release checks.
   Acceptance: all three jobs pass on the PR commit; inspect the merge run too.
2. **Reuse Android build work.** Enable Gradle task output caching and repair
   cross-run cache reuse if needed. Only trusted main runs populate the shared
   cache; PRs restore it read-only. Use per-commit, per-job cache keys with
   dependency-hash and job fallback prefixes so entries refresh after source
   changes instead of retaining the first build forever. Keep cache misses functional, emulator tests executing, and signing
   builds isolated with their existing clean/no-cache verification.
   Acceptance: complete Android tests and lint pass on cold and warm hosted runs;
   logs show restored state and cached tasks; compare build and device times.
3. **Scope Android checks to relevant changes.** Skip Android work only when every
   changed path is explicitly known to affect the website or documentation alone.
   Unknown paths, app/build changes, release metadata and workflow changes must
   run the full suite. Manual and reusable release checks always run the full suite.
   Keep website/tooling tests running and provide one always-evaluated CI gate.
   Acceptance: classifier regression tests, a real full-suite PR run and a real
   website/documentation-only PR run all pass before merge.

Each stage has its own PR and merges only after the current commit passes all
applicable checks. Revert a stage PR to roll it back. Do not weaken signing,
artifact provenance, unit/lint coverage or Android 36 device coverage to save time.
Do not publish a new app release just to benchmark these workflow changes.

## Follow-up measurements

Record PR and main run links, total time, Gradle build time, emulator time and
cache hits for each stage. Separate cold-cache costs from warm-cache results.
Avoid emulator snapshot caching, extra shards or larger runners until these
measurements show that their transfer, scheduling or billing cost is justified.

The cache implementation follows [Gradle task caching](https://docs.gradle.org/8.13/userguide/build_cache.html)
and [GitHub cache key matching](https://docs.github.com/en/actions/reference/workflows-and-actions/dependency-caching).
The pinned Gradle action's basic provider uses a dependency-only immutable key
with no fallback keys. Its first cache entry cannot gain new task outputs, and
a build-script change produces a cold cache. Stage 2 uses the pinned open-source
Actions restore/save actions and leaves setup-gradle responsible for wrapper
validation and build reporting with its external-cache mode.

## Check selection

`Website and release tooling` always runs, including all Python tests, signed-APK
verification, the four browser viewports and preview/report uploads. Android
build/unit/lint and Android 36 device jobs run when any changed path falls outside
this explicit allowlist:

- `site/` and `site-tests/`;
- `scripts/site.py` and `scripts/tests/test_site.py`;
- the existing top-level documentation files listed in `scripts/ci.py`.

Version metadata, release notes, Gradle inputs, app code/tests, CI workflows,
selection logic and unknown paths run all checks. PRs compare their full branch
diff from the merge base; pushes compare the before/after commits. Deletions and
both sides of renames count. Empty diffs or unavailable/invalid commits run all
checks. Manual runs and reusable workflow calls default to full validation.

The `CI checks` job always evaluates the selected jobs and fails on an unsuccessful
scope/website job, a failed or cancelled Android job, or an invalid selection.
Only an explicit website/documentation-only selection permits skipped Android
jobs. Use this aggregate check if required-check protection is configured later.
Release signing still depends on successful completion of the reusable workflow.

For manual full-suite verification:

```sh
gh workflow run checks.yml --repo bluegrain-llc/rachel-english --ref main
```

## Local validation

All 29 Python tests pass, including 12 selection regression tests. Actionlint
passes all three workflows. The aggregate gate also passed 16 local checks of
success, skipped jobs, failures, cancellations and invalid selection outputs.
Local debug/instrumentation builds, unit tests and lint passed with task caching;
a clean repeat restored 52 tasks and completed in about 1s after a 37s first run.
These local times are distinct from hosted-run measurements.

A documentation-only validation PR targets the stage 3 branch before it merges
to main, exercising the website-only route independently of the full-suite PR.

## Hosted rollout results

| Stage | PR / run | Result | Total | Build job | Device job | Website job |
| --- | --- | --- | --- | --- | --- | --- |
| Parallel website | [#4](https://github.com/bluegrain-llc/rachel-english/pull/4) / [46191343887](https://github.com/bluegrain-llc/rachel-english/actions/runs/46191343887) | All checks passed; merged | 5m49s | 2m49s | 5m46s | 1m22s |
| Gradle cache, cold | [#5](https://github.com/bluegrain-llc/rachel-english/pull/5) / [46191644964](https://github.com/bluegrain-llc/rachel-english/actions/runs/46191644964) | All checks passed without a saved cache; merged | 6m34s | 4m46s | 6m31s | 1m16s |
| Gradle cache, initial main population | [46192289597](https://github.com/bluegrain-llc/rachel-english/actions/runs/46192289597) | All checks passed; both job caches saved | 7m03s | 4m55s | 6m48s | 1m17s |
| Documentation-only route | [#6](https://github.com/bluegrain-llc/rachel-english/pull/6) / [46191747573](https://github.com/bluegrain-llc/rachel-english/actions/runs/46191747573) | Website/tooling and aggregate gate passed; merged into stage 3 | 1m31s | Skipped | Skipped | 1m20s |

The documentation-only run exercised the full Python suite and signed-APK site
verification plus all four Chromium widths. Its 1m31s total is about 69–77% below
the historical full-suite totals; the work selected is different by design.
Stage 1 alone leaves emulator work unchanged, so its total still varies with the
hosted runner. No app release was published during these benchmarks.

The stage 3 PR records the final full-suite warm-cache measurements and merge-run
verification in its description. Cache transfers and queue times count toward
those totals, and device instrumentation still executes on every selected run.
