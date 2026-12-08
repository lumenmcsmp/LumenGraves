# Changelog

## 0.2.0
- Optional LumenBackpacks support: the equipped backpack (with its contents) is kept in the grave, re-equipped on recovery when the slot is free (`reequipBackpack`, default true) or put in the inventory / dropped at the feet, dropped as an item on break or expiry. No duplicate drop. A backpack-only death still makes a grave. Saved graves from 0.1.0 load unchanged.

## 0.1.0
- First release: death graves as a player head, kept for a configurable number of hours, then dropped. No protection. Server-side only.
- Right click to recover, break to drop, `/graves`, coordinates message on respawn, void/lava handling, English and Spanish (es_ar).
