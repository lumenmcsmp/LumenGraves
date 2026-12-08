# Changelog

## 0.2.1
- `recommends` now asks for LumenBackpacks >=0.4.0 (108-slot backpacks, new layout). No code change: tested a worn 108-slot backpack with items above slot 54, a shulker inside and tool/power slots; the grave keeps exact per-item totals and slot positions, survives save/load and comes back intact on recovery.

## 0.2.0
- Optional LumenBackpacks support: the equipped backpack (with its contents) is kept in the grave, re-equipped on recovery when the slot is free (`reequipBackpack`, default true) or put in the inventory / dropped at the feet, dropped as an item on break or expiry. No duplicate drop. A backpack-only death still makes a grave. Saved graves from 0.1.0 load unchanged.

## 0.1.0
- First release: death graves as a player head, kept for a configurable number of hours, then dropped. No protection. Server-side only.
- Right click to recover, break to drop, `/graves`, coordinates message on respawn, void/lava handling, English and Spanish (es_ar).
