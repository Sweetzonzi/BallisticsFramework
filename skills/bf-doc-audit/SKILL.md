---
name: bf-doc-audit
description: BallisticsFramework documentation and Javadoc editing checklist. Use when creating or updating docs/**, docs/mkdocs.yml, AGENTS.md, or Java comments/Javadoc to enforce locatable symbol coordinates, single-home ownership, absolute present-tense phrasing, and cross-document sweeps.
---

# BallisticsFramework Documentation & Javadoc Audit

Apply this checklist whenever editing `docs/**`, `docs/mkdocs.yml`, `AGENTS.md`, or code comments / Javadoc.

## 1. Every Reference Must Be Locatable

- **This repository**: use `path#symbol` with a symbol literally present in the target file (method name, field name, nested type, or distinctive marker comment), e.g., `api/BFDamageApi.java#hurt`, `internal/BFContextStack.java#hasContextFor`, `internal/BFArmorAdapter.java#resolveBestSlot`.
- **No bare line numbers**: line numbers drift silently. Pin a line number only when a specific historical revision is the subject, formatted as `path:line @ <commit>` (reproducible via `git show <commit>:<path>`).
- **Planned (unimplemented) work**: cite the owning plan document's `§N`, and replace it with `path#symbol` once the symbol lands.
- **Sibling repository**: prefix the repository name, e.g., `Machine-Max` + `common/mech/vehicle/SubPart.java#settleAccumulatedDamage`.
- **External library (Minecraft, NeoForge, Forge)**: use the fully qualified class or method name; never cite line numbers.

## 2. Cross-Reference Instead of Forking (Single Home)

- Cross-references are encouraged; every definition, threshold, and decision rationale must have **exactly one home**.
- Design plans (`docs/*.md`) and source code own the exact contract; wiki pages (`docs/wiki/**`) summarize and cite the owner.
- When a second document restates a rule, cite the owning document instead of forking a local copy. If the same rule already appears in multiple places, designate one owner and point the rest to it.

## 3. Absolute Present-Tense Phrasing (No Differential Residue)

- Never describe current behavior relative to a previous version ("no longer uses X", "still works", "changed to Y", "(was Z)").
- **Self-containment test**: would every sentence be unambiguous and verifiable to a reader who has only ever seen the current file (no git history, earlier revision, or conversation)?
- Fix violations by stating the current fact absolutely, including the baseline in the same sentence, or moving version comparisons into a dedicated revision-history section at the end.

## 4. Sweep on Behavior Changes

Before reporting completion after any behavioral or API change:

1. Search the affected symbol names and `§` references across `docs/**` and `AGENTS.md`.
2. Keep `docs/mkdocs.yml` `nav` synchronized with any added, renamed, or removed wiki pages.
3. Verify the GameTest scenario count in `AGENTS.md` and `docs/GameTest自动化指南.md` matches `example/gametest/BallisticsGameTest.java` if scenarios changed.
