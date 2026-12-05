# Storage plan menu (Chest Sorter)

The pages that show and change the Chest Sorter's [storage plan](storage-plan.md). Server-side, vanilla items only: a client
without the resource pack sees exactly the same cells (the pack adds nothing here; no cell carries `CUSTOM_MODEL_DATA`,
`StorageMenuTest:menuNeedsNoResourcePack`). Code: `menu/StorageMenu` (state, pages, actions), hooked into
`menu/GolemMenu` (`openStorage`, `closeStorage`, `inStorage`) and `menu/GolemViews:build`.

## Entering

Settings tab, Chest Sorter only, cell (3,4) "Storage plan" (`filled_map`). While the pages are open they replace the
whole 54 cells in place (like the confirm screen): row 0 is this menu's own bar, the golem's tab bar is gone. A tab
switch (`GolemMenu:showTab`) or **Back** returns. Why not a tab: the pages need row 0 for their own bar
(overview, paging, toggles), which the tab bar would occupy.

Without **Auto sort** the page shows "Auto sort is off" (click turns it on); without an input chest or area with chests it
shows "No chests to plan".

## Bar (row 0)

| col | cell |
|---|---|
| 0 | Overview (on the Overview page itself: **Back** to Settings) |
| 1 / 3 | previous / next block (Overview: previous / next page of 45 blocks); a black pane when there is none |
| 2 | info sign (click: Plan settings, so they stay reachable on block pages with parts); a **red banner** "N new chests are Overflow. Re-plan to use them." while `View.newChestCount > 0` |
| 4 | **Next part** when the block has more than 9x3 chests (cycles), otherwise **Plan settings** (also on the info sign) |
| 5 | Even sorting on/off (`StoragePlan:setEven`, re-plans) |
| 6 | **Re-plan** (glint and gold text while new chests wait) |
| 7 | Layout slots |
| 8 | Help (lore lists the controls, click prints them in chat) |

## Pages

- **Overview** (rows 1..5): one cell per block, wool in the dominant category's dye colour, count badge = chests (max 99,
  `MAX_STACK_SIZE` set to 99 so the badge shows above 64), name "Block N" (N from 1, nearest the input first), lore = chests per
  category. Left opens the block. Shift+left paints the whole block with the selected brush. Right flashes the block's chests
  (`Highlights:flash`, 200 ticks, through walls, each chest in its category's colour).
- **Block**: rows 1..3 the chests, rows 4..5 the legend. Chest cell = concrete / wool / terracotta by sub-category index
  (neighbouring subs differ) in the category's dye colour, name "Category › Sub-category", lore: chest number, category
  painted by you / chosen by the golem, sub-category chosen by the golem, status (Sorted / Wrong items / Empty), the top three
  items it holds (`TransporterLogic:containerAt`). Layout: a row is one layer at one depth, columns run along the block's
  longer axis starting at the end nearest the input (an approximation of `StorageBlocks:detect`'s axis rule, computed from the listed chest positions only, so a double chest's other half is not considered and the grid can differ from the real fill order; to be redone on the block axis API); chests are packed
  column-wise (gaps from aisles or double chests are skipped). A **part** is 3 rows x 9 columns; a taller, wider or deeper block
  pages through parts with Next part (`StorageMenuTest:tallBlockPagesThroughParts`).
- **Legend** (rows 4..5): the 13 categories as dye items (count = chests of the whole hall, at least 1 shown) and the eraser
  "Golem decides" (sponge, row 5 col 8). Click selects the brush (glint); it stays selected across pages. Default brush: eraser.
- **Plan settings**: fill order rows/columns (click toggles), spare 0/10/20% (click cycles), and the 13 category sizes (wool
  cells, left = bigger, right = smaller: Small 0.5, Normal 1, Large 2, Huge 4). Every change calls the matching
  `StoragePlan:set*`, which re-plans at once (no confirmation: these are deliberate setting changes).
- **Re-plan** (bar cell 6): a confirm page. `StoragePlan` has no preview, so `StorageMenu:startReplan` copies the stored
  `StoragePlanData` (codec round-trip), runs `replan`, reads the new chest counts per category, and puts the copy back, all in
  one tick; nothing is changed until **Apply**, which runs a fresh `replan` (so it can differ from the shown preview if the hall changed meanwhile; to be replaced by installing the shown plan). The page lists each category's chests old → new
  (changed ones glow gold). **Keep the old layout** closes it. Painted chests keep their category either way.
- **Layout slots**: 3 slots (columns 2, 4, 6): the slot cell shows the saved chest count and painted count, below it Save
  (row 3), Load (row 4, only when used) and Clear (row 5). Load copies the slot over the plan and paint and reports in chat how
  many of its chests are in the area now (the plan's anchor/most-gone rule re-plans a changed hall on the next sync).

## Clicks on a chest cell

Users only paint the main category; the golem picks sub-categories.

| click | action |
|---|---|
| left | paint with the brush (eraser: hand back) |
| shift+left | the same for the whole row |
| right | hand back to the golem (`StoragePlan:unpaint`) |
| shift+right | hand the whole row back |

"Row" = the fill unit: with fill order rows, the chests of the same layer and depth; with columns, the same column
position. Shift is `ContainerInput.QUICK_MOVE`: `Cell.InputControl` gives a control the input type
(`GolemMenu:clicked` passes it to `Cell.Control#click(player, button, input)`, plain controls ignore it).

Why: the user wanted paint to stay simple ("Users should only be able to paint the main category. The rest is done by the
golem") and the row operations because the plan itself fills by rows.

## Behaviour notes

- **Refresh:** while the pages are open the menu rebuilds every 20 ticks (`GolemMenu:broadcastChanges`), so status, banner, legend counts and edits made elsewhere show up.
- **Block identity:** an overview click captures the block's first chest position, not its index, and finds the block again at click time, so a re-detected hall cannot open a different block.
- **Debounce:** a second identical click (same cell, button, input) within 4 ticks is ignored (`StorageMenu:debounced`), so a double-click does not toggle twice.
- **Flash:** both halves of a double chest are outlined.
- **No permission check:** any player within range can change the plan, like every other golem setting.
- Other click types (SWAP, THROW, PICKUP_ALL, CLONE) are dropped by the icon-cell rule in [gui.md](gui.md).

## Known limits

- `StoragePlan:get` caches a view for 10 ticks and offers no invalidation. After a **Load** the menu drops the cache by
  `unpaint` of a chest that has no paint (a no-op that clears it); if every chest is painted the view can lag up to 10 ticks.
  A public `StoragePlan:invalidate(golem)` would replace this.
- Re-plan preview is copy-replan-restore (above) for lack of a preview API.
