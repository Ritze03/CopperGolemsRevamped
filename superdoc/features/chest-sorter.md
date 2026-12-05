# Chest Sorter profession

Takes items from an **input chest** and puts them into the chests inside an assigned **area** (up to 64x64), but only items
that some chest in the area can take (with the optional Auto sort setting also into empty chests, in a readable order). It moves at the Transporter's speed and has the Transporter's inventory. Id
`coppergolemsrevamped:chest_sorter`.

Why: user request, "takes an area of up to 16x16 (since raised to 64x64, see Auto sort) and places items into the chests inside it; takes from an input chest and
only takes items it can actually place; same speed and inventory as the Transporter". The earlier version was vanilla
sorting with a higher visited-chest limit and no targets.

## Entry points

- `profession/chest_sorter/ChestSorterProfession:init` declares it: slot group `carry` (the Transporter's:
  `TransporterProfession:CARRY_SLOTS` = 9 slots, max 64, same GUI cells, shown in the hand; no filter group); assigns `input`
  (`Kind.CHEST`, "Assign Input Chest") and `area` (`Kind.AREA`, "Assign Area", max 64 = `ChestSorterProfession:MAX_AREA`; the other area professions keep 16; the prompt and the Targets lore read the number from the spec, so they say 64x64); tick `ChestSorterLogic::tick`.
- `profession/chest_sorter/ChestSorterLogic:tick` is the work loop; `ChestSorterLogic:status` feeds the Status tab.

## Setup

- **Assign Input Chest**: any container the Transporter accepts as a source (`TransporterLogic:containerAt`), not only
  copper chests. A golem built next to a chest gets it prefilled (the first CHEST assign, `GolemService:prefillSpawnChest`).
- **Assign Area**: two opposite corners, footprint at most 64x64 (see [assign-mode.md](assign-mode.md): a larger request is
  capped to 64x64 at assign time, not refused; `AssignMode:areaFits` / `clampCorner`). The box is the Cleaner's
  (`CleanerLogic:box`, key `area_a` / `area_b`): x/z inclusive, y from the lower click to the higher click +2.
  Why shared: same mechanism the user named, and chests sit on the clicked floor blocks, so the Y rule has to include the
  blocks above the click.
- Unassigned (also an old save that was a vanilla Chest Sorter): the golem idles, Status shows "Waiting for targets" and
  "Next: set Assign Input Chest" like every other profession.

## Which chest an item goes to

(Defaults chosen by the lead for this task; the user can change them.)

- **Destinations** = only **chests and barrels** in the area box in loaded chunks (`ChestSorterLogic:destinations`):
  `ChestBlockEntity` (regular, trapped and every copper chest, any oxidation, waxed or not) and `BarrelBlockEntity`, except
  the input chest. A double chest counts once. Hoppers, furnaces, shulker boxes, droppers and any other container are ignored.
  Why: user decision: hoppers would drain items and a furnace's input slot would count as "holding" the item.
- An area larger than 64x64 is clamped to 64x64 (`AssignMode:clampCorner`), not refused. Why: the user confirmed clamping is
  fine, in line with the other area professions.
- An item goes only to a chest that **already holds the same item type** (`ItemStack.isSameItem`, components ignored, as
  vanilla's sorter does) or **was seen holding it** (see Remembered items) and has room (`ChestSorterLogic:targets`). There is
  no empty-chest fallback (Auto sort off): a chest that is full, empty and never seen with the item, or holds only other types is skipped.
  With several candidates the nearest to the golem wins.
  Why: user request, "only take and place items into chests that already contain that item".
- Overflow (every holding chest full) and items no chest holds stay in the input chest; they are never picked up.
- **Placeable check on pick-up** (`ChestSorterLogic:takePlaceable`): per input slot the golem takes
  `min(items in the slot, total room in the item's targets - what it already carries of it, budget)`. An item with no
  target stays in the input chest and is never picked up, so the golem never holds something it cannot place.
  Why: vanilla's sorter picked up first and then carried the item around forever when no chest wanted it; the user wants
  it never to pick it up.
- Delivery goes by trips: one target container per trip for the carried stacks that belong there; other carried types get
  their own trips. If nothing in the area takes the carry any more (chests changed meanwhile), the golem returns it to the
  input chest (Transporter's "return trip") instead of idling with it.
- The area chests are rescanned for every decision (take, choosing a target, arrival), not cached: chests filling up or
  changing mid-trip are handled by re-choosing.

## Auto sort

A setting, **off by default**: Settings tab (4,6) "Auto sort" (`chest`, glint when on, Chest Sorter only,
`GolemMenu:toggleAutoSort`, `GolemData:autoSort`, codec key `auto_sort` in `SorterFields`, lenient, absent = off). Off:
everything above, unchanged. On, an item X goes to:

1. **A chest that holds X** (the rules above: exact, remembered, Stack-vertically if enabled) with room; nearest to the
   golem wins, as before. If none, **a chest holding an item of X's group** (as if Group-similar were on, whatever the
   toggle) with room, nearest first. Exact holders are a tier of their own so a group chest never beats the item's own.
2. Else an **empty chest** (`ChestSorterLogic:home`): nothing in it (or, with Stack vertically, in its stack) and nothing
   remembered for it. It then holds one **group** (an `ItemGroups` entry, e.g. Dyes, Saplings, Music discs) or, for an
   item in no group, one exact type; later items of the group go there by rule 1. A non-empty chest never receives an item
   of another group (an item in several groups counts as its first group in `ItemGroups.ALL` for "one group per trip",
   `ItemGroups:primary`; matching itself accepts any shared group).
3. No empty chest left and no holding chest with room: X stays in the input chest (never picked up).

Which empty chest (`ChestSorterLogic:home`, `ItemOrder`): the chests are laid out so a player can read them like a
bookshelf.
- **Item order** = Minecraft's creative-menu order: (creative tab, position in the tab). `ItemOrder` builds it once per
  server run from `CreativeModeTabs` (`tryRebuildTabContents` then each tab's `getDisplayItems`; search, hotbar,
  inventory and operator tabs skipped, first occurrence wins); an item in no tab sorts last, by registry id. It is built
  lazily by `destinations` when Auto sort is on. This keeps saplings, logs, ingots, armor and tools next to each other;
  `ItemGroups` decides what shares a chest.
- **Reading order** of the chests (`ChestSorterLogic:destinations` sorts its result by it; `readingKey`): the position
  along the area's longer horizontal axis counted from the first assigned corner (`area_a`), then the other horizontal axis
  from `area_a`, then **y top to bottom** (a 3-high stack reads top, middle, bottom before the next column). A double chest
  sits at its smaller half's position. A mixed chest (several types) is compared by its lowest-ordered type.
- **Overflow** (a chest holds X or an item of X's group but all are full): the first empty chest after the last such chest
  in reading order, else the first empty chest.
- **New type**: `pred` = last occupied chest whose type sorts before X, `succ` = first occupied chest whose type sorts after
  X. The first empty chest strictly between them; none: the first empty chest after `pred` (i.e. after `succ`'s gap);
  none: the last empty chest before `pred`. Empty area: the first chest in reading order.
Why one group per chest: with one exact item per chest every rare item (one music disc, one sherd, 16 dye colours) took a
whole chest, so a typical base needed 250-450 chests; user answer, "It should be grouped by types".
Why: user request, "It would be really nice, if we can somehow make it take a big area and it just does all of the sorting
by itself. No manual setup, it just does it." Why ordered: user request, "It would only be useful, if the sorting makes
sense, so players can still get their items without a big hastle". An earlier draft (empty chest nearest similar items,
else farthest from occupied chests) scattered categories unpredictably and was dropped for this order.

Pick-up and delivery (lead's defaults): the carry is delivered one type per trip as before and the choice is re-evaluated on
arrival. `takePlaceable` (via `targets`) picks up at most **one group (or ungrouped type) that needs an empty chest** per trip (plus
anything with a holder; several items of the same new group come along together), so one empty chest is never promised to
two groups; a type already in the carry without a holder counts. `deliver` also puts only one group (or one ungrouped type)
into a chest that is empty on arrival (`ChestSorterLogic:sameKind`). **Keep layout (storing)** may fill
an empty chest in Auto mode (`ChestSorterLogic:store`); it still protects non-empty chests. Lead's default: Store's purpose is
not to wreck an existing layout.

Not here: reorganising what is already in the chests ("tidy up", a later task; it will also restore the order when gaps
run out, e.g. a new type with no empty chest left between its neighbours).

### Large areas

`destinations` does not scan blocks: it walks the block entities of the loaded chunks overlapping the box
(`LevelChunk:getBlockEntities`, chunks via `getChunkNow`, which never loads) and keeps chests and barrels inside the box,
so a 64x64 box costs a few block-entity maps per decision. The golem's ticket keeps a 7x7 chunk square (112x112 blocks)
around the golem loaded ([chunk-loading.md](chunk-loading.md)). A 64-wide area spans up to 5 chunk columns, so it is fully
loaded when the golem is within 3 chunks of every part of it (near the middle, or any golem for an area up to 4 chunks wide);
a golem at one end of a 64-wide area can have the far chunk column unloaded. Chests in a chunk that is not loaded are simply
skipped (not remembered, not an error) and count again once the chunk loads; no extra chunk loading was added.

## Remembered items

A setting, **off by default**: Settings tab (4,2) "Remember items" (name tag, glint when on, Chest Sorter only,
`GolemMenu:toggleRememberItems`, `GolemData:rememberItems`, codec key `remember_items`, absent = off). Off,
`ChestSorterLogic:destinations` records nothing and hands every `Dest` an empty `seen`, so `matches`, the group rule and the
vertical-stack union only look at current contents; stored data is kept (not wiped on toggle off) but unused, and Clear still
clears it. Saves from before this setting load with it off.

Per golem (`GolemData:seenItems`, codec key `seen_items`, absent = empty): destination chest position (`BlockPos.asLong`, a
double chest keyed by its smaller half) to the item ids ever seen in it. `ChestSorterLogic:destinations` adds every item
currently in each scanned chest, so a chest that ran empty still counts as holding the type. Under Keep layout (storing) a
remembered-but-empty chest still takes nothing stackable (no empty slots). Entries are not pruned when a chest is removed
(harmless: only positions that are destinations matter; skipped to keep the code small).
Settings tab (4,5) "Clear remembered items" (sponge, Chest Sorter only, `GolemMenu:clearSeenItems`) clears the map; chests
then count only by their current contents. See [gui.md](gui.md).
Why (setting): user request, "The item saving/cache should be off by default. Add a setting for it."
Why: user request, "they can keep track of which items they ever found in chests, so empty stacks don't stop them; this
list should be clearable through their settings".

## Item groups

Settings tab (4,4) "Group similar items" (`barrel`, Chest Sorter only, `GolemMenu:toggleGroupSimilar`), per golem
`GolemData:groupSimilar` (codec key `group_similar`, lenient optional, default **off**). Off: the exact-item rule above, unchanged.
On: a chest is also a target for item X when it holds or remembers (`seenItems`) any item that shares a group with X
(`ChestSorterLogic:matches`, `ItemGroups:similar`), and has room under the usual rules (Keep layout included). Items in no
group keep the exact rule; an item may be in several groups and any shared group counts. `takePlaceable` goes through
`targets`, so pick-up follows. Why: user request, "if there is one sapling, it is fine to place other saplings in the same
chest as well (should be a setting, off by default); this is for ingots (including ancient debris), armor, tools, upgrade
templates and so on".

The groups are one fixed list (`ItemGroups:ALL`: name + predicate; no config file, no datapack tags). Tag names are vanilla
`minecraft:` item tags.

| Group | Source |
|---|---|
| Saplings, Logs, Planks, Leaves | tags `saplings`, `logs`, `planks`, `leaves` |
| Ingots & raw metals | iron/gold/copper/netherite ingot, netherite scrap, ancient debris, raw iron/gold/copper (list) |
| Nuggets | tag `metal_nuggets` |
| Gems & minerals | diamond, emerald, lapis lazuli, quartz, amethyst shard, redstone (list) |
| Fuel | tag `coals` (coal, charcoal; separate from Ores by user choice) |
| Ores | tag `ores` |
| Armor | tags `head_armor`, `chest_armor`, `leg_armor`, `foot_armor` + turtle helmet, wolf armor, horse armors |
| Tools | tags `pickaxes`, `axes`, `shovels`, `hoes` + shears, fishing rod, flint and steel, brush |
| Weapons | tags `swords`, `spears` + bow, crossbow, trident, mace (separate from Tools by user choice) |
| Upgrade templates | registry path ends with `_smithing_template` |
| Pottery sherds | tag `decorated_pot_sherds` |
| Wool, Carpets, Dyes | tags `wool`, `wool_carpets`, `dyes` |
| Concrete, Concrete powder, Terracotta, Glazed terracotta | tags `concrete`, `concrete_powders`, `terracotta`, `glazed_terracotta` |
| Flowers | tag `flowers` |
| Seeds | wheat, beetroot, melon, pumpkin, torchflower seeds, pitcher pod (list) |
| Music discs | registry path starts with `music_disc_` |
| Stairs, Slabs, Walls | tags `stairs`, `slabs`, `walls` |
| Glass | registry path `glass` or ends with `_glass` (stained, tinted; not spyglass) |
| Glass panes | registry path `glass_pane` or ends with `_glass_pane` |
| Stone | tag `stone_crafting_materials` + stone, cobblestone, mossy cobblestone, smooth stone, granite, diorite, andesite, deepslate, tuff, calcite, blackstone, basalt and their polished/cobbled variants (list) |
| Stone bricks | tag `stone_bricks` |

## Vertical stacks

Settings tab (4,3) "Stack vertically" (`ladder`, Chest Sorter only, `GolemMenu:toggleStackVertically`), per golem
`GolemData:stackVertically` (codec key `stack_vertical`, lenient optional, default **off**, in `SorterFields`). Off: unchanged.
On: destinations (`ChestSorterLogic:destinations`: chests and barrels inside the area, the input chest excluded) in one x/z
column with contiguous y form a stack. For matching, a chest counts as holding or remembering item X when any chest of
its stack does, and the Item groups rule applies stack-wide too (`Dest:held`, `Dest:seen` are the stack's containers and
the union of its remembered ids; `ChestSorterLogic:matches`). Room stays per chest, so when the holding chest is full its
empty neighbour above or below becomes a target for the item. Nearest-target choice is unchanged. A gap of one block (or a
chest outside the area, or a non-chest block) ends the stack. A double chest is one destination at its smaller half's
position, so only that position links it to the chests above/below (the other half's column does not).
Why: user request, "Also add an option, to group boxes together vertically. So if a box is full, it can use the one
above/below aswell."

## Inventory, speed and reach (bigger than the Transporter)

Why: user request: "Since sorting is a big job, The sorting golem should have three inventory rows and B. Its item transfers
should be twice as fast as the transporter currently has. Also, to make some layouts just a little bit easier to build, the
golem should have a higher block reach. It should still try to get as close as possible, but it should be able to access
chests that are like five or six blocks high."

- Inventory: 27 carry slots (three rows of 9, 64 each), Inventory tab rows 3..5 (`ChestSorterProfession:CARRY_SLOTS`), hand
  display unchanged (`shownInHand`). The sorter has its own `ChestSorterLogic:carry` (the Transporter's helper is 9 slots). An
  old save with 9 slots is padded to 27 by `GolemData:fitItems`, nothing is lost. Tests `carryHas27Slots`, `oldNineSlotSavePadsTo27`,
  `MenuTest:lumberAndFarmerLayouts`.
- Speed: twice the Transporter's, 32 items per 5 ticks. Every move goes through the `TransferBudget`, which picks the per-golem
  window size (`TransferBudget:perWindow`: 32 for a Chest Sorter, 16 for all else; see
  [../architecture/transfer-limit.md](../architecture/transfer-limit.md)). A take cut short by the budget stays at the chest
  (`State.loading`) and continues next window, like the Transporter's. Walking is `Interact:approach` at speed 1.0 (unchanged).
  Tests `movesAtTheTransferLimit`, `movesAtDoubleTheTransporterLimit`.
- Reach: vertical reach of 6 blocks (`ChestSorterProfession:REACH`), so stacks of chests 5 to 6 high work with the golem on the
  floor. `Interact:approach(..., vReach)` still looks for the closest normal 1-block stand spot first. Only when none exists
  (a chest high in a tower or on a wall) it picks the best reachable spot in `Interact:tallReach` (feet within 1 block
  horizontally, Chebyshev, and at most 6 above or below the target; the spot nearest in height first, `Interact:tallPos`) and counts as
  arrived from any spot in that reach. Other professions pass 0 (rule unchanged, see
  [../architecture/interaction.md](../architecture/interaction.md)). The lid stays open at up to 8 blocks
  (`Interact:TALL_CLOSE_DIST`) instead of 3. Tests `tallReachPredicate`, `deliversIntoChestFiveBlocksUp`.
- Reused from `TransporterLogic`: `containerAt`, `takeable`, `takeAll`, `insertAll` (via `TransferBudget`),
  `isEmpty`, plus `roomFor` (new, how many items a container can take under Keep layout; next to `canInsert`). Not copied.
- Not carried over: the Transporter's far-walk give-up for chests in unloaded chunks. The sorter treats an unloaded input
  chest as "missing" and retries in 40 ticks; the area is at most 64x64 and assigned near the golem (see Auto sort, Large areas, for chunks).

## Keep layout

Same semantics as the Transporter ([keep-layout.md](keep-layout.md)): **Take** on leaves 1 in each input slot
(`TransporterLogic:takeable`); **Store** on only merges into non-empty same-item slots (`roomFor` counts no empty slots), so
an empty chest is never filled with a stackable item and such an item stays in the input chest. Unstackable items keep the
"chest holds the same item, or is empty" rule (the rule above already is that), Keep layout does not loosen it.

## Removed with the rework

- `mixin/TransportItemsBetweenContainersMixin` (visited limit 64 and the Keep layout injections): only the sorter ran the
  vanilla `TransportItemsBetweenContainers` brain, so the whole mixin became dead.
- `ChestSorterProfession:visitedLimit`, `migrateLegacyItems`, `walkHome` (home), `GolemData:home` and its codec field. The
  home existed only because the vanilla brain strolled away. Old saves with a `home` field load fine (lenient codec ignores
  the unknown field).
- `migrateLegacyItems` (waxed blocks of the oldest version were dropped at the golem): judged unnecessary now, because the
  old slot index 0 is a carry slot: a leftover waxed block just sits in the carry, is returned to the input chest or handed
  out on a profession change, nothing is lost.
- The `runsVanillaBrain` flag of `Profession`, the vanilla-brain path in `GolemTicker` and its `Runnable` parameter: the
  sorter was the last user, so the flag was deleted (the brain tick is replaced for every golem, see overview.md).

## Old saves

A sorter saved with the vanilla setup has no assigns and no items: it idles harmlessly (Status "Waiting for targets"). The
list is padded to 9 slots by `GolemData:fitItems`. A real item still held in the hand from the vanilla pick-up stays there
(the hand display never overwrites a real held item) until the profession changes or the golem dies, then it is handed out.

## Tests (`ChestSorterTest`, `KeepLayout` cases included)

`carryHas27Slots`, `oldNineSlotSavePadsTo27`, `tallReachPredicate`, `deliversIntoChestFiveBlocksUp`, `movesAtDoubleTheTransporterLimit`, `areaLimit64` (sorter 64, the others 16), `scanFindsChestsAcrossChunkBorders`, `readingOrderIsLongAxisThenOtherAxisThenTopDown`, `autoSortEmptyAreaUsesTheFirstChest`, `autoSortOffNewTypeStays`, `autoSortNewTypeLandsBetweenItsNeighbours`, `autoSortOverflowGoesToTheNextEmptyChest`, `autoSortOneNewTypePerEmptyChest`, `unassignedSorterIdles`, `sortsOnlyIntoHoldingChests` (input with
cobblestone and dirt; chest A holds 1 cobblestone, B is empty: cobblestone goes to A, dirt stays in the input, B stays empty;
the golem comes from a Transporter stint), `unplaceableItemsStayInTheInput` (checked every tick that the golem never carries it), `takesOnlyWhatFits`,
`overflowStaysInTheInput`, `rememberedItemsKeepAnEmptiedChestATarget`, `clearedMemoryForgetsTheEmptiedChest`, `rememberOffRecordsAndUsesNothing`, `chestsOutsideTheAreaAreIgnored`, `keepsLayout`, `keepLayoutNeverFillsEmptyChest`,
`unstackableGoesToChestHoldingIt`, `movesAtTheTransferLimit`,
`onlyChestsAndBarrelsAreDestinations` (hopper and furnace holding the item are never filled; barrel, trapped and copper chest are). Elsewhere: `FreezeTest:frozenChestSorterDoesNotSort`,
`MenuTest` (carry group like the Transporter's; `settingsRememberItemsToggleIsChestSorterOnly`, `settingsAutoSortToggleIsChestSorterOnly`, `settingsClearRememberedItemsIsChestSorterOnly`), `GolemDataTest` (`seen_items`, `remember_items`, `auto_sort` round trip and default).
