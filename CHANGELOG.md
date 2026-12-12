# Changelog

## 0.7.0
- Commands: everything the mod offers now hangs from the single `/lumen` root (see the table in LumenMC `docs/COMANDOS.md`). The old `/lumen*` roots are gone, with no aliases.

## 0.6.0
- `/lumengraves` opens a chest menu with your graves (works without any client mod): place, dimension, stacks and time left; click one to get its coordinates in chat.

## 0.5.0
- Every command now starts with `/lumen` (see the README); the old short names and aliases were removed.

## 0.4.0
- Every stack returns to the slot it was in (hotbar, inventory, armor, offhand) when free, else to the inventory, else to your feet. A piece with Curse of Binding is only put back on its owner.
- The grave keeps all your experience: given back on opening, dropped as orbs when it is broken or expires. Dying with only experience also makes a grave.
- Existing graves load as before (no slots, no experience).

## 0.3.1
- LumenBackpacks 0.5.0 (one backpack per player): opening a grave while you already have a backpack no longer gives you a second one. The grave's backpacks (equipped or carried) stay in the grave with a message, the other items are delivered, and you can open it again once you put yours away. A grave with several backpacks gives one per opening, the equipped one first. Break and expiry drop everything as before.
- Requires LumenBackpacks 0.5.0 or newer when it is installed.

## 0.3.0
- Graves now last 12 hours by default (was 6).
- A config written by 0.2.3 or older with `hours` exactly `6.0` is raised to `12.0` once; other values are kept. The file gets `configVersion`. Existing graves keep their expiry.

## 0.2.3
- Saved graves are read leniently: an item that cannot be decoded (its mod was removed, a component changed) no longer makes the whole saved data fail and wipe every grave. It is skipped with a WARN in the log (id and count when readable), the rest of the grave and all other graves load, and the raw data is written back untouched on every save (it decodes again if the mod returns). It is discarded, with a log line, only when its grave is opened, broken or expires.
- If creating a grave fails after it was registered, the grave is removed again, so the items are dropped once and are not also stored.

## 0.2.2
- Config: a `lumengraves.json` that cannot be parsed is no longer overwritten with the defaults (the server logs it and runs with defaults until you fix the file).
- Config: `hours` is capped at 87600 (10 years); a huge value used to overflow the expiry time and drop every grave at once.
- More tests: vanishing curse, two graves at one spot, double click, lava.

## 0.2.1
- `recommends` now asks for LumenBackpacks >=0.4.0 (108-slot backpacks, new layout). No code change: tested a worn 108-slot backpack with items above slot 54, a shulker inside and tool/power slots; the grave keeps exact per-item totals and slot positions, survives save/load and comes back intact on recovery.

## 0.2.0
- Optional LumenBackpacks support: the equipped backpack (with its contents) is kept in the grave, re-equipped on recovery when the slot is free (`reequipBackpack`, default true) or put in the inventory / dropped at the feet, dropped as an item on break or expiry. No duplicate drop. A backpack-only death still makes a grave. Saved graves from 0.1.0 load unchanged.

## 0.1.0
- First release: death graves as a player head, kept for a configurable number of hours, then dropped. No protection. Server-side only.
- Right click to recover, break to drop, `/graves`, coordinates message on respawn, void/lava handling, English and Spanish (es_ar).
