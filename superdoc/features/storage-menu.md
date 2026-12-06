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

In a [sorter team](sorter-teams.md) the pages edit the leader's plan whichever member's menu is open (the members share one
plan object; a supporter whose leader is not loaded is refused with "Leader not loaded") and the info cell of the bar adds
"Team: N golems (leader: ...)".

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
  `MAX_STACK_SIZE` set to 99 so the badge shows above 64), name "Block N" (N from 1, in the plan's block order: the walk from the input, see [storage-plan.md](storage-plan.md), Blocks), lore = chests per
  category. Left opens the block. Shift+left paints the whole block with the selected brush. Right flashes the block's chests
  (`Highlights:flash`, 200 ticks, through walls, each chest in its category's colour).
  Why the plan's order and not a spatial map: the overview is a list of what the golem fills in which order; since the block
  order is a walk, consecutive cells are neighbouring blocks in the world (a jump only where the hall is not one line), so the cell sequence reads like the hall, from the start side's edge (`StorageMenuTest:overviewFollowsTheAreaCornersNotTheInput`).
  It used to be the distance order, which alternated sides around a mid-hall input and made the overview look unrelated to
  the world.
- **Block**: rows 1..3 the chests, rows 4..5 the legend. Chest cell = concrete / wool / terracotta by sub-category index
  (neighbouring subs differ) in the category's dye colour, name "Category › Sub-category", lore: chest number, category
  painted by you / chosen by the golem, sub-category chosen by the golem, status (Sorted / Wrong items / Empty), the top three
  items it holds (`TransporterLogic:containerAt`). Layout comes from the planner's geometry in `BlockView` (`xLong`, `longSign`, `otherSign`; double chests count with both halves there): a row is one layer at one depth, columns run along the long axis from the start side's end; positions are packed rank-wise (gaps from aisles or double chests are skipped). Shift-click acts on `ChestView.unit`, the planner's own row (column) key, never on a recomputed one. A **part** is 3 rows x 9 columns; a taller, wider or deeper block
  pages through parts with Next part (`StorageMenuTest:tallBlockPagesThroughParts`).
- **Legend** (rows 4..5): the 13 categories in importance order ([storage-plan.md](storage-plan.md), Categories; cell = `StorageCategories:rank`) as dye items (count = chests of the whole hall, at least 1 shown) and the eraser
  "Golem decides" (sponge, row 5 col 8). Click selects the brush (glint); it stays selected across pages. Default brush: eraser.
- **Plan settings**: fill order rows/columns (click toggles), start side north/east/south/west (button "Starts at: North", click cycles, `StoragePlan:setDirection`, cell row 2 col 4, `StorageMenuTest:startSideCyclesOnTheSettingsPage`; see storage-plan.md Blocks), **Across the wall** (button "Across the wall: West", `lead`, cell row 2 col 6, click toggles West/East for a North/South start side, North/South for an East/West start side, `StoragePlan:setAcross`, `StorageMenuTest:acrossTheWallToggleOnTheSettingsPage`; see storage-plan.md, "Across the wall"), spare 0/10/20% (click cycles), and the 13 category sizes in the same order (wool
  cells, left = bigger, right = smaller: Small 0.5, Normal 1, Large 2, Huge 4). Every change calls the matching
  `StoragePlan:set*`, which re-plans at once (no confirmation: these are deliberate setting changes).
- **Re-plan** (bar cell 6): a confirm page. `StoragePlan:preview` computes the new plan on a copy (the live data is untouched) and gives the per-category chest counts; nothing is changed until **Apply**, which installs exactly the previewed plan (`StoragePlan:apply`). If the hall changed since (chest set, anchor or any edit), Apply refuses and the page shows a fresh comparison with "The hall changed — here is the new comparison."; a second Apply then installs that one. The page lists each category's chests old → new
  (changed ones glow gold). **Keep the old layout** closes it. Painted chests keep their category either way.
- **Layout slots**: 3 slots (columns 2, 4, 6): the slot cell shows the saved chest count and painted count, below it Save
  (row 3), Load (row 4, only when used) and Clear (row 5). Load copies the slot over the plan and paint, goes through `StoragePlan:loadSlot` (bumps the revision, so other players' open previews go stale) and reports in chat how
  many of its chests are in the area now (`StoragePlan:countPresent`, one scan) (the plan's anchor/most-gone rule re-plans a changed hall on the next sync).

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

## Edits

Paint, unpaint and the row/block operations are single batches (`StoragePlan:paint/unpaint(Collection)`): all or nothing, each `EditResult` has its own chat message.
