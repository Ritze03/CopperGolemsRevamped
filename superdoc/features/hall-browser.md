# Storage hall browser (`/cg`)

`/coppergolem` and `/cg` (no arguments) open a read-only 9x6 chest GUI titled "Storage hall - N item types": what the nearest
Auto-sort Chest Sorter hall holds, one cell per distinct item with its count, searchable, with a click that highlights the
chests holding the item. Vanilla clients, no resource pack needed (the Settings icon falls back to a plain comparator).

Why: user request, "Lets edit /cg in the following way: It should show the closest storage hall (max 128 blocks). There it
should list the items with icons and the count of the items. Users should be able to search it and then highlight the chest
where its at. The settings (what /cg shows right now) should be in the top right (button to open the menu). If no storage
hall is detected, it should just say that in the middle."
Why a chest GUI and not a dialog: a vanilla dialog cannot put a button top-right, cannot show item icons with counts in a grid and
cannot update a list live; a chest menu does all of that and refreshes in place. The old settings dialog stays and is opened from the menu.

## Commands

| Command | Does |
|---|---|
| `/cg`, `/coppergolem` | opens the browser (`HighlightCommand:openBrowser` -> `HallMenu:open`) |
| `/cg settings` | the old settings dialog (`HighlightCommand:openSettings`) |
| `/cg search <text>` | stores the search (blank = clear), page 1, reopens the browser; the search dialog's Submit runs it (`dynamic/run_command`, template `coppergolem search $(query)`) |
| `/cg set ...` | unchanged, see [highlights.md](highlights.md) (the settings dialog's Save template still works) |

## Layout

Row 0 is the bar, rows 1..5 hold 45 item cells per page.

| Cell | Content |
|---|---|
| col 0 | Search (name tag, glints while a search is active). Click opens the search dialog; right-click clears the search |
| col 1 | Sort: Category (default, `StorageCategories:classify` order, then name) / Count (most first) / A-Z. Click next, right-click previous |
| col 2 | Hall info (chest): golem name if named, input chest position, item types and items, container count, distance |
| cols 3-5 | Previous page / "Page x/y" / Next page |
| col 8 | Settings (top right): opens the settings dialog |
| rows 1-5 | one cell per item entry |

No hall: one centred cell (row 2, column 4) "No storage hall nearby" (barrier) with lore "Within 128 blocks of a Chest Sorter with Auto sort."; the settings cell stays.
A hall with no items (or no match for the search) shows a paper note in the same place.

## Item cells

An entry is one item with its components (stacks merge exactly like vanilla: same item and same components); items with different
components (a renamed stick) are separate entries. The cell is a display copy of the item (components kept, so the tooltip shows its
own name and enchantments, marked by `core/DisplayItems:mark`) with count `min(total, 99)` (`MAX_STACK_SIZE` 99 when above 64, like
the storage menu's badges; damageable items cap at their own stack size because a damageable item cannot be stackable). Lore appended
after the item's own: "Total: N (x stacks)", "In K chests", "Click: highlight the chests", "Shift-click: highlight and list positions in chat".

Click: `Highlights.flash` of every chest holding the item (both halves of a double chest, through walls, 200 ticks, gold `0xFFFFD700`,
inflate 0.012 so it never z-fights the Show flash 0.01) and the chat line "Highlighted K chests with <item>". Shift-click also lists up
to 10 chests ("x y z: count") and "... and N more.".

Search: case-insensitive substring of the item's display name or its registry id; blank = all.

## Finding the hall (`menu/HallBrowser`)

- Candidates are the `AutoSorters` registry entries of the player's dimension ([storage-plan.md](storage-plan.md), [highlights.md](highlights.md)) whose area
  box is within 128 blocks of the player (distance to the nearest point of the box) and whose area is loaded (`StoragePlan:areaLoaded`).
  The nearest wins (ties: smaller golem UUID). Chunks are never loaded and no plan is synced: the scan only reads containers.
- Containers: every chest and barrel of the box plus the input chest (decision: the input chest is part of the hall, so it is included
  and counted, not a separate note); a double chest is one container with both halves listed.
- Listing cache: one scan per hall per 20 ticks shared between viewers (`HallBrowser:listing`); the open menu re-resolves and
  repaints every 20 ticks (`HallMenu:broadcastChanges`), keeping page, search and sort.
- An open menu keeps its hall until the player is more than 160 blocks away (hysteresis against flicker at 128), then it shows the
  "No storage hall nearby" state, as it does after a dimension change (the registry lookup is per dimension). Nothing crashes.
- The menu title is fixed when the menu opens (a vanilla menu cannot retitle in place), so "N item types" can go stale while open; the
  Page cell and hall cell are live.

## Code

- `menu/CellMenu`: the shared base of `GolemMenu` and `HallMenu` (fixed `ViewSlot`s routed to `Cell`s, the click filtering of icon cells:
  only PICKUP / QUICK_MOVE reach a control, everything else is dropped; hooks `debounced`, `storeClick`, `afterVanillaClick`).
  Why a shared base: the item safety rules must exist once ([gui.md](gui.md)).
- `menu/HallMenu`: the player-bound menu (no golem), per-player state (search, sort, page; kept until disconnect), cells, search dialog.
  `quickMoveStack` always returns EMPTY, `stillValid` is always true, double-click collect never takes from the hall cells.
- `menu/HallBrowser`: hall choice, scan and aggregation, sort and search, positions.
- Tests: `HallBrowserTest` (every click type on every kind of cell, with and without a cursor stack, plus the hall's chests unchanged).
