LumenGraves
===========

![LumenGraves](docs/thumbnail.png)

**Report issues to:** https://github.com/lumenmcsmp/LumenGraves/issues

When you die, your items and experience wait in a grave (a player head with your skin) for a few hours, then drop on the ground there. A simple, light replacement for bigger grave mods.

- **Server-side only.** Vanilla clients work, nothing to install. No custom blocks or items.
- **No protection.** Anyone can open a grave (right click) or break it. There are no claims and no compass.
- Right click: each stack goes back to its own slot (hotbar, armor, offhand) if free, else anywhere in your inventory, what does not fit drops at your feet (backpacks: see below). Sneak + right click builds next to it as usual.
- Breaking a grave drops its items in place. After `hours` (default 12) the grave expires and drops them too. Dropped items never despawn (`dropsNeverDespawn`).
- When you respawn you get a message with the dimension and coordinates (click the coordinates to copy them). `/lumen graves` opens a menu with yours (click one to see where it is).
- Void and lava deaths: the grave goes to the nearest free block above (never in lava), inside the world.
- All your experience is kept (not the vanilla 100-point cap): opening gives it back, breaking or expiry drops it as orbs.
- `keepInventory` on, or nothing to carry and no experience: no grave.
- A grave in a chunk that is not loaded waits in the saved data and its block appears when the chunk loads. If the block is destroyed (explosion, piston), the items drop where it was.
- **LumenBackpacks (optional).** If it is installed, the equipped backpack goes in the grave too, with all its contents (it is not in the inventory list, so it needs this). Recovering the grave wears it again (`reequipBackpack`); with that off it goes to the inventory, or to your feet if there is no room. Needs LumenBackpacks 0.5.0 or newer, which allows one backpack per player: if you already have one, the grave's backpack **stays in the grave** (you get a message and the rest of the items). Put yours away and open the grave again; if the grave expires or is broken it drops as usual. Breaking or expiry drop it as an item. LumenGraves takes it first, so LumenBackpacks never drops a second copy. Without LumenBackpacks nothing changes.
- Messages in English or Spanish depending on the player's game language (any `es_*` is Spanish).

## Config
`config/lumengraves.json`, read when the server starts:

| Option | Default | Meaning |
|---|---|---|
| `enabled` | `true` | Master switch (off = vanilla drops) |
| `hours` | `12.0` | Hours a grave keeps the items |
| `maxGraves` | `5` | Graves per player, 0 = unlimited. Past it the oldest grave drops its items |
| `notify` | `true` | Tell the owner where the grave is / that it expired |
| `searchRadius` | `3` | Blocks around the death spot to look for a free block |
| `searchUp` | `32` | Blocks above to look (void, lava, water) |
| `dropsNeverDespawn` | `true` | Items dropped by a grave never despawn |
| `reequipBackpack` | `true` | Recovering a grave wears the backpack again if the slot is free (LumenBackpacks only) |

Upgrading from 0.2.3 or older: those versions wrote their default into the file, so a `hours` of exactly `6.0` is raised to `12.0` once (the file gets a `configVersion` field). Any other value is kept. To keep 6 hours, set it again after the upgrade. Graves that already exist keep the expiry they were created with.

## Migrating from UniversalGraves
Existing UniversalGraves graves are **not** migrated. Before switching, have players open their graves, then remove the UniversalGraves jar and install LumenGraves. Do not run both: each would try to take the death drops.

No hay migración desde UniversalGraves: abrí las tumbas viejas antes de quitar ese mod.

## Build
`./gradlew build`. Headless test with a real tick loop: `./gradlew runServerTest`.

License: MIT.
