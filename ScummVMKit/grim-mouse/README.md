# Grim Mouse data (Grim Fandango point-and-click)

Grim Mouse is Tobias Pfaff's point-and-click mod for Grim Fandango in ResidualVM
(2014–2016, GPL-2.0-or-later, https://github.com/tobiaspfaff/grim_mouse; see
COPYING). PointyClicky ports its engine code into ScummVM
(`../patches/grim_mouse.patch`) and ships its data as one file,
`../data/grim-mouse.lab`, built from this folder:

```sh
python3 -I ScummVMKit/grim-mouse/build-lab.py    # -> ScummVMKit/data/grim-mouse.lab
```

| Here | What it is |
|---|---|
| `hs/*.set.hot` | the hand-drawn hotspots, 125 sets (every gameplay set but `ck`, `fc`, `ul`; plus 8 `op_*` menu screens). One line each: `setup id "name" type numpos (x y z)*numpos npts (x y)*npts`, polygons in 640x480 game pixels per camera setup. `id` `/motx118` links the polygon to the game's own object of that name (the patched `_objects.lua` registers them with `RegisterHotspot`); `to` is a walk-to path (exits). Types: 1 object, 2 door, 3 walk path, 4 follows an actor, 10–19 special/linear puzzle modes, 20+ dialogue, 30+ menus. `build-lab.py` turns them into `set.bin`. |
| `data/*.patchr` | 71 binary patches to LucasArts' own scripts, costumes and keyframes, applied by the engine as it loads them. ScummVM's own `grim-patch.lab` fixes are merged in (Grim Mouse's `rebuild_vanilla_patches.py`), plus `dlg_velasco.lua.patchr` from today's grim-patch.lab (it postdates Grim Mouse). |
| `data/*.tga` | 91 images: cursors (`cursor0..7`, `_hl` the Space flash), dialogue arrows, inventory icons (renders of the game's own models). |
| `data/mouse.lua` | the mod's main script, compiled Lua 3.1 (as the mod shipped it). |
| `mouse.lua` | its source, recovered with scummvm-tools' `delua` (11 Nov 2026; the original source was never published). Recompiling it with scummvm-tools' `luac` gives the shipped bytes exactly once the chunk name is Pfaff's original path (`/Users/tpfaff/grim/ex_lua/mouse.lua`; without it only that string differs). Locals and parameters are `argN`/`localN` (bytecode has no names). |

How the engine uses it: with `grim_mouse=true` in ScummVM's config (the bridge's
`extraSettings`), `ResourceLoader` loads `grim-mouse.lab` *instead of*
`grim-patch.lab`, the patched `_system.lua` runs `mouse.lua`, and the engine's
`HotspotMan` (engines/grim/hotspotman.cpp) hit-tests the pointer against
`set.bin` and the registered objects and calls `mouse.lua`'s callbacks
(`system.mouseCommand`, `mouseWalk`, `mouseInventory`, `dialogSelect`, ...).

## Known gaps (first draft, 11 Nov 2026)

- **`vd.lua`**: ScummVM changed its fix to `vd.lua` after 2014; ours is still
  Grim Mouse's (its 2014 fix plus the mouse changes). Merging means applying
  both patches to the game's `vd.lua`, decompiling the two results with
  `delua`, merging the source, recompiling with `luac` and re-diffing with
  `diffr` (all scummvm-tools).
- **Grim Mouse issue #48**: a crash in the dialogue at Domino's computer (Year
  3) that also corrupts the save. Not looked at yet.
- `system.mouseInventory` compares a *global* `arg1` with "outside" (Pfaff's
  own slip, kept: the bytecode is unchanged), so clicking outside the
  inventory grid probably doesn't close it (not tried yet).
- Saves: a save made with Grim Mouse carries its scripts (Grim saves its whole
  Lua state) and a `HOTM` section; save and load with it on were tried once
  (fine). Untried: a plain (tank) save loaded with Grim Mouse on (no `HOTM`:
  the engine falls back to the hotspot files, but that save's Lua state has
  none of the mouse scripts, so expect little to work until a new game), and
  a Grim Mouse save loaded in tank mode (its patched scripts keep running).
  So the tank/mouse choice probably has to be per new game, not per session.
