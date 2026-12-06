# Storage hall browser (`/cg`)

`/coppergolem` and `/cg` (no arguments) open a read-only 9x6 chest GUI titled "Storage hall - N item types": what the nearest
Auto-sort Chest Sorter hall holds, one cell per distinct item with its count, searchable, with a click that highlights the
chests holding the item. Vanilla clients, no resource pack needed: every control cell has a custom icon (see "Icons") that falls back to a plain vanilla item without the pack.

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
| `/cg search <text>` | stores the search (blank = clear), page 1, reopens the browser. The search dialog's Submit runs it through `dynamic/run_command` with the template `coppergolem search :$(query)`: the leading `:` is a sentinel (an empty input would leave no argument and fail to parse) and marks the dialog path, where the server strips it and undoes the client's escaping of `" ' \\` (`HallMenu:decodeSearch`). Chat text is used as typed. A stored search is capped at 50 characters (the dialog's input limit) |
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

## Icons

Control cells are `GolemIcon` entries ([gui.md](gui.md) "Icons"): Search `hall_search` (name tag), Sort `hall_sort` (hopper), hall info reuses
`icon_inventory` (chest), page buttons `hall_prev` / `hall_next` (arrow), Page label `hall_page` (paper), Settings `icon_settings` (comparator),
"No storage hall nearby" `hall_none` (barrier), "hall is empty" / "No item matches" note `hall_empty` (paper). Item cells are real item copies and
get no custom icon. Without the resource pack the base items are what a client sees (the previous look). Why custom: user request, "Add custom icons
for the search menu". Test: `HallBrowserTest:controlCellsCarryCustomIcons`.

## Item cells

An entry is one item with its components (stacks merge exactly like vanilla: same item and same components); items with different
components (a renamed stick) are separate entries. The cell is a display copy of the item (components kept, so the tooltip shows its
own name and enchantments, marked by `core/DisplayItems:mark`) with count `min(total, 99)` (the `MAX_STACK_SIZE` component is set to 99 when the count exceeds the item's own max stack size, like
the storage menu's badges; items with a `MAX_DAMAGE` component cap at their own stack size because a damageable item cannot be stackable). The item's own lore is trimmed so the total stays within `ItemLore.MAX_LINES`. Lore appended
after the item's own: "Total: N (x stacks)", "In K chests", "Click: highlight the chests", "Shift-click: highlight and list positions in chat".

Click: the previous browser flash is dropped (`Highlights:unflash`; other flashes such as Show stay), then `Highlights.flash` of every chest holding the item (both halves of a double chest, through walls, 200 ticks, gold `0xFFFFD700`,
inflate 0.012 so it never z-fights the Show flash 0.01) a text label with the item name above each flashed chest (centred over both halves of a double; part of the same flash, so the next click drops it), and the chat line "Highlighted K chests with <item>". While the flash runs the player's plan outlines and labels are hidden (focus mode, [highlights.md](highlights.md)). Shift-click also lists up
to 10 chests ("x y z: count") and "... and N more.".

Search: case-insensitive substring of the item's English display name (the server's language, not the client's) or its registry id path; a query containing `:` is matched against the full id (so "mine" does not match every vanilla item). Blank = all.

## Finding the hall (`menu/HallBrowser`)

Privacy: any player can list any Auto-sort hall within 128 blocks. There is no permission or claims check, same as the rest of the mod.

- Candidates are the `AutoSorters` registry entries (`AutoSorters:halls`: a [sorter team](sorter-teams.md) counts once, as its leader) of the player's dimension ([storage-plan.md](storage-plan.md), [highlights.md](highlights.md)) whose area
  box is within 128 blocks of the player (distance to the nearest point of the box) and whose area is loaded (`StoragePlan:areaLoaded`).
  The nearest wins (ties: smaller golem UUID). Chunks are never loaded and no plan is synced: the scan only reads containers.
- Containers: every chest and barrel of the box plus the input chest (decision: the input chest is part of the hall, so it is included
  and counted, not a separate note); a double chest is one container with both halves listed.
- A double chest half counts only when the neighbour is the same block with the opposite `TYPE` and the same `FACING`, and a chest whose other half's chunk is not loaded is skipped (the input chest can lie outside the box), so no chunk is ever loaded.
- Listing cache: one scan per hall per 20 ticks shared between viewers (`HallBrowser:listing`; entries older than 200 ticks are evicted); the open menu re-resolves and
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
