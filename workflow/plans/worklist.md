---
title: Worklist
date: 2026-07-17
status: active
---


## Purpose

Work items that have not yet been developed into a plan. Each entry is individually ISO-datestamped. An item is removed once it has a plan under `workflow/plans/` — it does not persist alongside its own plan.

## Open

### 20260717T2200Z — Verify on WSL2, drop Windows exclusivity from CLAUDE.md

`CLAUDE.md`'s Environment section currently states the tool is developed and used on native Windows, untested on any \*nix environment, "not a preference against \*nix." Run the tool inside WSL2, with the working tree in the Linux filesystem (not `/mnt/c/...`, which is NTFS-backed and has different path/permission/symlink semantics) — real Linux kernel and filesystem, a genuine test rather than an approximation. Once confirmed:

- Update the Environment section in `CLAUDE.md` to reflect that WSL2 has been verified, dropping the "untested on any \*nix environment" framing.
- Spot-check the two things the Environment section already flags as behavior-dependent rather than assumed: line-ending normalization and path-separator handling, specifically under the Linux filesystem.

Not currently scheduled — operator intends to pick this up later, no committed timeline.
