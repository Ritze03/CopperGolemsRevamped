# Storage plan (Chest Sorter, Auto sort)

With **Auto sort** on, the Chest Sorter plans a whole storage hall itself and sorts by that plan: every chest of the area
gets a **category** and **sub-category**, and an item goes to the chest of its sub-category. The player does not set
anything up; the only manual input is painting a chest's category (menu task, not built here).

Why: user request, "It would be really nice, if we can somehow make it take a big area and it just does all of the sorting
by itself. No manual setup, it just does it." The target hall: 14 blocks of 6 wide x 3 high chests, separated by aisles and
pillars, about 60 blocks long, area up to 64x64. The earlier Auto sort (empty chest per item group in creative order) is
replaced; see [chest-sorter.md](chest-sorter.md), Auto sort.

Code: `profession/chest_sorter/` `StorageCategories` (table), `StorageBlocks` (block detection and fill order, pure),
`StoragePlanner` (plan algorithm, pure), `ItemAssign` (one item per chest, pure), `StoragePlan` (level-facing: sync, item re-balance, placement, API); data in
`core/StoragePlanData` (nested codec on `GolemData:storage`, key `storage_plan`).

## Categories (`StorageCategories`)

13 categories, each with a dye colour and sub-categories (default weight in brackets, 1 if none). An item gets
the first sub-category in table order whose rule matches (rules: registry-path regexes, vanilla `minecraft:` item tags, id
lists), else Overflow. Ores are tested first, so `deepslate_iron_ore` is an Ore, not "Deepslate".
Shapes belong to their material (stairs, slabs, walls, buttons, plates; for wood also fences, gates, doors, trapdoors, signs,
boats, shelves): `oak_stairs` is Wood/Oak, `stone_brick_wall` Stone/Stone bricks. Items no rule matches but that are a
`net.minecraft.data.BlockFamilies` variant take their family base's slot. `BlockFamilies` works at runtime in the dev runtime
(the class is in the merged jar); the lookup is wrapped so that, if the package is missing in some environment, only the
path rules remain. Results are cached per item (`classify`), cleared on tag reload.

**Two orders.** The table below is in *id order* (the original order): a category id is its index in `StorageCategories:ALL`
and is what gets saved (plan codes `cat << 8 | sub`, painted chests, the 13 multipliers, the highlight filter, the table
signature), so that order never changes. The **importance order** is a separate list, `StorageCategories:ORDER` (`rank(id)`),
most important first: Ores & metals, Food, Tools & weapons, Stone, Wood, Earth, Redstone, Mob drops, Armor & smithing, Plants,
Colour, Brewing & magic, Overflow (always last). Packing (`StoragePlanner:pack`, step 4 below), the menu legend, the category
size page, the re-plan comparison, the overview lore and the highlight dialog use the importance order. Classification
(first matching sub in table order) stays in id order, so items classify exactly as before.
Why: user, "lets adjust the default order of groups, most important to least"; agreed order, most important first, packed
nearest the walk start (= first in fill order). Why a separate list: ids are persisted, reordering the table would have remapped
or (table signature mismatch) dropped every saved plan and painted chest. An existing plan keeps its chests: only a **Re-plan**
applies the new order (also the colours stay with their category). Highlight command numbers (`category 0..12`) are ids, not ranks.

| Category (colour), id order | Sub-categories |
|---|---|
| Stone (light gray) | Stone 4, Cobblestone 5, Mossy cobblestone, Smooth stone, Stone bricks 2, Granite 3, Diorite 3, Andesite 3, Deepslate 3, Cobbled deepslate 5, Deepslate bricks & tiles, Tuff 2, Calcite, Blackstone 2, Basalt, Bricks, Mud bricks, Sandstone 2, Red sandstone, Prismarine, Nether bricks, Quartz, Purpur, End stone bricks, Resin bricks (also resin block), Sulfur & cinnabar (added: new 26.3 stone families), Dripstone (added) |
| Wood (brown) | Oak 4 (also sticks), Spruce 4, Birch 3, Jungle, Acacia, Dark oak 2, Mangrove, Cherry, Pale oak, Poplar, Bamboo, Crimson, Warped, Ladders & scaffolding (added) |
| Colour (magenta) | Wool 2, Carpets, Concrete 2, Concrete powder, Terracotta 2, Glazed terracotta, Glass 2, Glass panes, Dyes, Candles, Beds, Banners, Cushions (added) |
| Earth (gray) | Dirt & grass 5, Sand 3, Gravel 3, Clay & mud, Snow & ice, Nether ground 3, End stone, Obsidian, Sculk (added; the sculk sensor is Redstone) |
| Plants (green) | Saplings (incl. azalea, mangrove propagule), Leaves, Flowers, Seeds 2, Crops 2, Mushrooms, Vines & moss, Water plants (also sponges), Cactus cane & bamboo |
| Ores & metals (yellow) | Ores, Raw metals 2, Ingots 3 (incl. ancient debris, netherite scrap), Nuggets, Gems & minerals 2, Fuel 2, Storage blocks, Metal building (added: iron/copper bars and chains), Copper blocks (the copper block families only: block, cut, stairs, slabs, chiseled, grate, door, trapdoor, any oxidation or wax; copper torch/lantern/bulb are Lamps & lights, copper chests Hoppers & droppers, tools their own subs) |
| Redstone (red) | Dust & components 2, Pistons & mechanisms, Hoppers & droppers (also chests, barrels, shulker boxes), Rails & minecarts, Lamps & lights |
| Tools & weapons (light blue) | Tools 2, Weapons (incl. shield), Arrows & ammo, Utility, Workstations (added: crafting table, furnaces, loom, stonecutter, composter, smithing/fletching/cartography tables, lodestone) |
| Armor & smithing (blue) | Armor 2, Animal armor, Templates, Trim materials (mostly empty: earlier subs claim the materials) |
| Food (orange) | Meat & fish 2, Crop food 2, Baked & sweets, Golden & special, Soups & stews, Honey (added: honeycomb, honey bottle, honeycomb block, honey block) |
| Mob drops (lime) | Rotten flesh 2, String & webs 2, Bones 2, Gunpowder 2, Slime & magma, Pearls & eyes, Leather & feathers, Rare drops (also resin clump, turtle and sniffer eggs, disc fragments) |
| Brewing & magic (purple) | Potions, Brewing ingredients, Enchanting & books 2, Experience |
| Overflow (white) | Overflow: everything no rule matches (spawn eggs, music discs, pottery sherds, utility blocks...), plus the spare chests |

The default weight says how much is typically stored. Lead's decision: items nobody listed (music discs, sherds, spawn eggs, decoration such as flower pots, frames, paintings, beehives)
stay Overflow. The "added" subs came from the QC round, to keep common survival items out of Overflow (test `commonSurvivalItemsAreNotOverflow`). `cut_standstone_slab` is Mojang's own spelling. Extra sub "Sulfur & cinnabar" is an addition to the user's table (otherwise those stone blocks fall to Overflow).

## Blocks (`StorageBlocks:detect`)

`ChestSorterLogic:destinations` gives the chests and barrels of the area (loaded chunks, a double chest once, the input
chest excluded). Chests that touch by a face (6 neighbours, up and down included; both halves of a double chest count) form
one **block**. Aisles, pillars and walls split blocks. Blocks are ordered as a **walk** that depends on the area and the
**Start side** setting alone, never on the input chest: block 0 is the block at the start side's edge of the area (North =
the block with the lowest min z, South = highest max z, West = lowest min x, East = highest max x of its bounding box, both
halves of double chests included; a tie goes to the lower coordinate of the other horizontal axis, then reading order); each
next block is the unvisited block nearest the *current* one (gap between the bounding boxes; ties: reading order). So a line
hall is read in one straight sequence from that end, and a grid hall as a nearest-neighbour sweep from its edge (a snake only
as far as nearest-neighbour makes one). A block that lies nearer to an earlier block than to the one before it is a jump back
(`Block:restart`), which only a hall that is not one line has; the planner keeps categories from running across it (Plan,
step 4). The input chest is never in a block and takes no part in any order.
**Start side** (setting `direction` in `StoragePlanData`, enum `Direction` = NORTH, EAST, SOUTH, WEST; default North;
`StorageBlocks:detect(chests, fillOrder, side)`): the hall is filled from that end toward the opposite one. The Plan settings
button (cell row 2 col 4, "Starts at: North", tooltip "The hall is filled from its north end toward the south") cycles
N, E, S, W. The side also fixes the start end of the fill order inside a block: the low end of each axis, except the high end
for South (z) and East (x). Saved as the string field `direction` (`north|east|south|west`), read leniently: a missing
field, an unknown value and the earlier values "normal" / "reversed" all read as North. Like fill order, a change goes
through `StoragePlan:setDirection`, which stores it, bumps `revision` and re-plans at once. Supporters share the leader's
`StoragePlanData` (the same object), so they follow it. Layout slots hold only plan + painted, not settings.
Why: user, "Add reversed and dont make the order dependant on where the input chest is. The area is the area. The input chest is
just where to get it from. Two seperate things", then, replacing the reverse button: "In the UI instead of just having a
reverse button, we can basically tell it from which direction. So now north, east, south, and west, the trading hall should
start. And then it can easily use that to order the chests accordingly." (trading hall = storage hall). History: blocks were
first ordered by distance to the input alone, which alternated between both sides of a mid-hall input
("Earth/Wood/Stone/Wood/Colour/Plants"); then a walk from the block nearest the input fixed the scatter but still began at
the input and jumped back there, so a 14-block wall hall read "Tools, Food/Tools, Tools, Ores | Stone ..." along the wall.
Now the player says where the hall starts and categories in importance order lie in one straight sequence
(`StoragePlanTest:everyStartSideRunsTheLineHallStraight`, `gridHallStartsAtTheChosenEdge`, `aJumpingWalkIsMarkedRestart`,
`startSideIsSavedAndOldValuesReadNorth`; `StorageMenuTest:overviewFollowsTheAreaCornersNotTheInput`, which also moves the
input chest and expects the same plan). Default North, not derived from the area corners: a fixed default is predictable and the
setting is one click. An existing plan keeps its chests; only the block order (overview, packing on the next re-plan)
changes, so a hall planned with an older order needs a **Re-plan**.
A block has a bounding size `w` (along its longer horizontal axis), `h`, `d` and its chests in **fill order**:

- `rows` (default): top layer first (y descending), then along the longer horizontal axis starting at the end nearer the
  start side's end (see Start side), then along the other axis the same way.
- `columns`: along the longer axis first, then y descending, then the other axis.

Each chest also gets a row (column) number (`unit`) inside its block, used by even sorting.
Why: user, "shapes should be a sub-category of the individual block types"; the golem fills the hall in the order a person
walks it. Setting `fill_order` in `StoragePlanData` (menu later).

## The plan (`StoragePlanner:plan`)

Pure: blocks + painted chests + weights + settings in, chest position to (category, sub-category) out.

1. **Weights** per sub-category: `max(default weight x category multiplier, measured)`. Multiplier per category is 0.5, 1, 2 or
   4 (default 1, a menu sets it). `measured` = chests the stored items already fill: the items in the area chests and the
   input chest, counted per sub in stack-equivalents (`count / maxStackSize`), `ceil(stacks / 27)`
   (`StoragePlanner:measuredChests`). So a hall that already holds a lot of one thing plans enough room for it.
2. **Capacity**: C chests in total; `floor(C x spare)` are kept free (spare setting 0, 0.1 or 0.2, default 0.1). Each
   non-Overflow sub gets at least one chest; the remaining target chests (`C - spare - number of subs`) are shared by weight
   with the largest remainder method. A category has the sum of its subs' chests.
3. **Small halls** (fewer chests than sub-categories, about 118 with the default spare): the plan is made per *category* first (each at least one chest, Overflow keeps at least `max(1, spare)`, the rest by category weight), the subs are split inside; with fewer chests than subs the heaviest subs get a chest and the others spill into their category's other chests at placement. Before that, a hall that does not fit retries without even sorting.
4. **Packing** in block order and fill order, categories in importance order (`StorageCategories:ORDER`). A category that does not fit in the rest of the
   current block *and* (fits in one block *or* the remainder is tiny, `< min(4, count / 3)`) starts at the next block; the
   skipped chests go to the previous category. Likewise a category that does not fit in the rest of the current walk
   segment (up to the next `restart` block) starts after the jump back, the skipped chests going to the previous category.
   Why: a category running across the jump would lie at the far end of one arm and next to the start on the other.
   If the total does not fit (or the spare would not be left), the extra share
   shrinks in 5% steps until it does. If even the minimum does not fit, what fits is placed and the other subs have no chest
   (`View.unplaced`). Leftover chests are Overflow.
5. **Even sorting** (setting `even`, default on): after a category's last chest it also takes the rest of that row (columns
   order: column) of its block, so categories end on full rows. Why: user, "an option to prioritize even sorting, so these
   single chests in the next row for stuff are gone".
6. **Sub split** inside a category: its chests (painted ones included), in order, are split among its subs: each at least
   one, the rest by weight (largest remainder), contiguous runs in table order. With fewer chests than subs the first subs
   get one each.
7. **Painted chests**: the player may paint a chest's *category* only, never a sub-category. A painted chest stays in its
   category and counts toward that category's chests; the golem assigns subs over all chests of the category.
   Why: user, "Users should only be able to paint the main category. The rest is done by the golem".

When the plan is made: Auto sort on with no plan (the first `destinations` call, so the menu toggle needs no hook), or
`StoragePlan:replan`. Not on every tick. A plan is made or changed **only when every chunk of the area box is loaded**
(`StoragePlan:areaLoaded`): the golem's chunk ticket (radius 3) can leave a 64-wide area partly unloaded, and chests there
are merely unseen, not gone. Why: otherwise a half-loaded area would look like a mass removal and re-plan the hall.

Rows order: top layer first, then by *face* (the depth position, nearest the start side first), then along the long axis; a row for even sorting is one (y, face), so deep blocks (2+ chests) read like walls, not zig-zag. Columns order is long axis, y, depth.

**Loaded area**: the plan is made or changed only when every chunk of the area box plus a one block margin is loaded (`StoragePlan:areaLoaded`, `guardBox`; the margin because a double chest on the edge has its other half just outside). While Auto sort has an area, the sorter keeps those chunks loaded itself (`GolemChunkLoader:keepArea`, radius-0 tickets, at most 6x6 chunks, see [chunk-loading.md](chunk-loading.md)), because the golem's own ticket (radius 3) can leave a 64-long area partly unloaded and no plan would ever be made. `paint`, `unpaint`, `replan` return false while the area is not loaded.

**Re-assigning**: the plan stores the input and area corners it was made for (`StoragePlanData:anchor`); when they differ the plan is dropped and made anew (painted chests stay where chests match). Also, if more than half of the planned chests are gone (a layout slot of another hall), the plan is made anew instead of shrunk.

### Growth and shrink (`StoragePlan:syncCore`, run by `destinations`)

- **Growth**: all planned chests exist and new chests appear: the new ones are not in the plan and act as Overflow; nothing is
  re-planned; `View.newChestCount` tells the UI. The user can re-plan or leave them. Why: user, "if the area is enlarged
  and there are more chests now and none of the old ones are gone, the new ones should at first count as overflow; the
  user can auto layout again or leave them as overflow".
- **Shrink**: planned chests are gone: missing for `GONE_TICKS` (200) ticks with their chunk loaded (a broken and replaced chest keeps
  its place and paint). Then only the affected categories change: a sub that lost its last chest takes one chest from the largest
  sub of its category (everything else stays), a category with no chest left takes Overflow chests (first in order, as many as it
  lost). Chests not yet in the plan join as Overflow ("fresh", `ChestView.fresh`, kept until a re-plan).
- **Double chests**: a chest that becomes (or stops being) half of a double chest is listed under another position; its plan and paint
  entries move to the new key (`moveDoubleChestKeys`) instead of counting as gone plus new.

### Layout slots and settings

`StoragePlanData`: `plan`, `painted`, `fillOrder`, `direction`, `across`, `owners` (item assignment, below), `spare`, `even`, `multipliers[13]`, three layout `slots` (each a copy of plan +
painted, `saveSlot(i)`, `loadSlot(i)`, `slotUsed(i)`, `clearSlot(i)`). Data only; the menu is described in [storage-menu.md](storage-menu.md). Saved compactly (positions as a long array, values as an int array, only used slots) with a fingerprint of the category table (`StorageCategories:signature`) and the input/area anchor; a plan with out-of-range codes or from another table is dropped on load (settings stay), so table edits never remap silently. Loading a slot
into an area that changed is reconciled by growth/shrink on the next decision. Leaving the Chest Sorter profession clears
the plan, painted chests and remembered items (`GolemService:changeProfession`); slots are kept.

## Placement (Auto sort with a plan)

`ChestSorterLogic:targets` -> `StoragePlan:targets` (`takePlaceable`, `pick`, `deliver` all go through it): item -> classify ->
1. planned chests of its (category, sub-category) with room, best tier first (own chest of that exact item, a shared chest it is
   assigned to, a free chest, another item's own chest; see "One item per chest" below);
2. else **spill** into other chests of the same category with room (user: "if carpets is too full, it should still be able
   to overflow into other color chests as well, and basically dynamically adjust it");
3. else Overflow chests with room (chests not in the plan count as Overflow);
4. else the item stays in the input chest (never picked up).

Inside the tier, chests that already hold (or remember) the item win, the one holding the most of it first (gathering, see Consolidation); with none holding it the golem goes to the nearest. In planned mode
there is no "one group per chest" and no "one new type per trip": the plan decides. The toggles Group similar items, Stack
vertically and Remember items matter only without Auto sort (remembered items are still recorded when that setting is on).
`takePlaceable` promises room per chest (what the carry holds and what it takes this call), so two item types never count
the same free slots twice. Keep layout (storing) still protects non-empty chests; Auto sort may fill an empty one.
Busiest items are not pulled forward (the creative/table order starts at the block at the start side). One plan per
hall: a Supporter Chest Sorter (bound by the same input chest) shares its leader's plan and room booking, see
[sorter-teams.md](sorter-teams.md); any other overlapping hall has its own plan.

A chest the golem cannot reach (walking to it 900 ticks without arriving, `WalkWatch`) is skipped for 1200 ticks and another target chosen; the counter restarts for the next target.
Room is promised in slots (units of 1/64 stack), so a free slot promised to one item type is not promised again to another with a different stack size. Tier choice in `targets` is by classification first, room is asked only for the chests of the tier.

## One item per chest (`ItemAssign`, `StoragePlan:rebalance`)

Inside each sub-category's chests, every **exact item** (registry id) with a big stock gets its own chest(s); small stocks
share the remaining chests with their closest relatives. Applies to every category and sub-category alike (Ores & metals,
Stone, Wood, Colour, Food, Overflow ...), not only to ores: the rule is generic over the sub-category's chest list.
Why: user, "we make it prioritize putting the same item, like the same exact item, for example, iron ingots mainly in a chest, so it
isn't mixed with copper and gold, for example, if there is enough space left. So it automatically just readjusts it based on how
much resources I have of the different stuff, and then also tries to prioritize putting it in the front ... it just shouldn't mix the
chests as much. For example, right now I have lapis lazuli, emeralds, quartz and diamonds in a chest, and in a different chest iron,
gold and copper. But the logical thing to do would be to put diamonds, gold and copper, plus netherite together, and then the
different stuff like Lapis Lazuli just into different chests because I have a lot of it right now. So it should try to keep the
items separate if possible. Should get their individual chests by default." Then: "Make sure to do this for all items, not just
ores and metals." Clarified answers: small items = "Share by amount" (big stocks get their own chests sized by how much the player
has; items too small to fill a chest share one with the closest related small items; re-balances automatically as amounts change);
second direction = "Across the wall" (below).

**Measure.** The planner already measures the contents (area chests plus the input chest). `rebalance` measures again per exact
item: stock in chests = stacks (`count / maxStackSize`) divided by the average chest size (27 slots, 54 for a double chest), then
classifies each item and works per (category, sub-category) over that sub's chests in plan order (front first). What the hall's
golems carry counts as stock (`AutoSorters:carriedAt`: every loaded Auto-sort golem with this input chest, the leader and its
supporters): an item in flight must not make its owner lose a chest. Why: before, iron owning 3 chests dropped to 2 while a golem
carried 27 stacks of it.

**Assign** (`ItemAssign:assign`, pure):
1. An item is **big** when its stock is at least `OWN` = 0.5 chests, or at least `KEEP` = 0.35 if it already owned a chest
   (hysteresis, see below). The rest is **small**. If the sub has too few chests (every big item and the shared group need one),
   the smallest big items become small.
2. Big items get a number of chests in proportion to their stock (`stock x chests / total stock`, rounded, at least 1; any
   spare chests of the sub go to the largest shares, but never more than `ceil(stock)` chests per item: spare chests stay free). Biggest first, they take the first
   free chests in plan order, so the largest stock sits at the front of the sub. A chest an item already owns stays its own.
3. The chests left over are the **shared** chests. Small items, sorted by relatedness (first `ItemGroups` group of the item: ingots
   and raw metals together, gems together, saplings together, ... items in no group sort by id), are packed first-fit into them,
   a chest "full" at 1.0 chest of stock. A new small item prefers the chest of an already placed item of its group. So small
   related items end up in one chest, and unrelated ones only share when they fit together: diamonds, emeralds and quartz share a
   chest; gold, copper and netherite share another when they are all small.
Group similar items (the setting) has no part in this: planned mode ignores that toggle (it was always for sorting without a
plan) and the packing uses the same fixed `ItemGroups` list regardless. Why: separating items per chest is the default the user
asked for ("by default"), so it cannot hang on a toggle that is off by default.

**Persistence.** `StoragePlanData:owners`, chest position to entry strings (`key` = own chest of that item, `~key` = shared
chest the item is packed into), saved as the lenient list field `owners` (13th of 16 fields of the sub-codec, `across` the 12th;
unreadable entries are dropped, a save without it simply has no assignment). Saved, not recomputed on load, because the hysteresis
needs the earlier assignment. Runtime-only `rebalanceAt` says when the next re-balance is due.

**When.** Every plan change makes it due at once (`rebalanceAt = -1`: new plan, paint, settings, growth/shrink, slot load); else
every `REBALANCE_TICKS` = 1200 (one minute) in `StoragePlan:syncCore`, which the golem runs through `destinations`, only while
the whole area is loaded. A full re-plan (`planInto`, a setting change, Re-plan/apply) clears the assignment first, so it is made
from scratch; every other re-balance starts from the previous assignment. A supporter never re-balances: it shares the leader's
`StoragePlanData`.

**Stability (no thrashing).** (a) the 0.5 / 0.35 band: an item at the threshold keeps whatever it is; (b) the chest count of a
big item stays while its proportional share is within 0.75 of it (`COUNT_MARGIN`); (c) chests an item owns stay its own, extras
are taken from the free ones; (d) a small item stays in its shared chest; (e) when the sub has too few chests, the big items that do not own a chest yet
give way first (then the smaller), so a tie never flips an owner out; (f) a shared chest that existed stays reserved as a marker
entry `~#k` for `RESERVE_ROUNDS` = 5 re-balances after its last small item left (not when the small items were promoted to big),
so a stray small item coming and going does not take a chest from the biggest item and give it back every round;
(g) without a plan change, a re-balance runs at most once a minute (a change of the plan, which includes growth/shrink, makes it
due immediately; settings, paint and re-plans too).
Test `thresholdHasHysteresis` walks an item through 0.49, 0.51, 0.45, 0.50, 0.40, 0.36, 0.49, 0.34 ... and checks the flips.
Why a band and not a plain threshold: items are added and removed all day, so stock hovers around any single threshold and the
assignment (and with it every reorder trip) would flip each minute.

**Placement** (`StoragePlan:targets`, `tierOf`). An item's chests, best tier first, the first tier with room wins (chests that
already hold the item first within the tier, the golem takes the nearest):
0. its own chest(s); 1. a shared chest it is assigned to; 2. a free chest of the sub-category (no assignment, or a shared chest of
other small items); 3. another item's own chest of the sub-category (last resort, so nothing is ever refused while the sub has
room); then, as before, 4. any chest of the category with room (spill); 5. Overflow chests; else the item stays in the input.
A sub with no assignment (no `owners`, e.g. an old save before the first re-balance, or hand-made plans in tests) has only tier 2:
exactly the earlier behaviour.

**Reorder.** Rank 1 also covers an item lying at a worse tier than a chest with room offers (`Reorder:sameSub`): iron in a
shared or another item's own chest moves into iron's own chest when it has room. Moves only go to a strictly better tier, so
nothing ping-pongs while the assignment stays the same (a re-balance that changes it can start new moves, as intended); the
idle-only rule, the input's priority, the team claims and `reorderFrom` rules are unchanged.
**Locked items.** Items sitting in each other's full own chests (two, or a cycle of three or more; the sub has no other room)
would never move: a stack in another item's own chest whose own chest is full and holds some other item steps out to a spill or Overflow chest (the source chest itself does not
count as room: taking the stack frees a slot there), which frees a slot so the other item reaches its own chest, and the stack
then drains back to its own chest. To keep that from ping-ponging, a stack in Overflow or a spill chest drains back only into tiers 0 to 2 of its sub-category
(own chest, shared chest, free chest), never into another item's own chest (tier 3). Trade-off, intended: in a full hall Overflow
drains back less (an Overflow stack whose only room is a foreign own chest stays in Overflow instead of re-locking that chest);
nothing is lost, the stack just waits for room in its own chest. The lock test and the step-out targets are memoised per scan
(`Reorder.Memo`), because `findSource` and `Reorder.count` ask for every stack. Tests `itemsLockedInEachOthersChestsSwapThroughOverflow`,
`threeItemsLockedInACycleResolve`.

**Consolidation** (`Reorder:consolidate`, rank 2, the lowest). An item should occupy as few chests as its stock needs. Why: user
report on 0.3.6, "Some items are still split between different chests, even though they dont have to be." Root causes found:
(1) Reorder only moved to a *strictly better tier*, so two chests of the same tier (two own chests, two shared, two free) never
merged; (2) `ItemAssign` gave a big item `max(1, round(share))` own chests and handed spare chests to the largest shares, so an item
with 0.6 chests of stock could own several chests; (3) placement picked the *nearest* holder, not the fullest.
Fixes: (a) `StoragePlan:targets` lists the chest holding the most of the item first (ties keep plan order) and
`ChestSorterLogic:choose` takes the first when it really holds the item (else nearest); (b) a stack moves from a chest of its
sub-category (tier 0 to 3) into another chest of the same or a better tier that already holds the item, only when that chest holds
more of it and is at tier 0 to 2 (never another item's own chest, which would be a pointless move; equal amounts: the later chest in plan order moves into the earlier one) and has room for the source's whole share, so the
item then occupies strictly fewer chests and every move goes one way (no ping-pong). Delivery of such a trip accepts any such holder
once the source no longer holds the item (the carry is in flight). Same idle-only rules, team claims (source chest) and `reorderFrom`
handling as the other ranks; (c) own chests per big item = `min(cap, proportional share with hysteresis)` with `cap` = `ceil(stock)`, kept at the current count while the stock stays above `count - 1 - CAP_MARGIN` (0.25), so a stock oscillating around an integer does not flip between k and k+1 chests each re-balance; when an item gives chests back it keeps the ones holding the most of it (`ItemAssign:assign` `held`), fewer migration moves; spare chests stay
free (tier 2) instead of splitting an item, so a sub that is only iron owns exactly as many chests as iron needs.
Live hall: the first re-balance after this version shrinks own chests that were over-allocated, a one-time reshuffle of the surplus into the kept chests (then one content-sort trip per changed chest, see chest-sorter.md).
Tests `ConsolidateTest`.

**Upgrade.** A hall planned before this feature has no assignment: the first sync with the whole area loaded builds it from the
measured stock, and from then on Reorder moves every item that sits in the wrong item's chest, a hall-wide reorder that takes a
while (idle golem time only; the input keeps priority).

Not done: small items never share across sub-categories (diamonds are Gems & minerals, gold Ingots), because a chest belongs to
exactly one sub-category in the plan; the shared chest of a sub-category holds that sub's small items. If the user wants gold
and diamonds in one chest, the sub-categories would have to merge (open question).

## Across the wall (setting `across`)

A second compass setting next to Start side, perpendicular to it: with Start side North or South it is West or East, with East
or West it is North or South. Inside every block the chests are filled starting at that end of the wall, so the most important
items (first in the sub's order, the biggest stocks) sit at that end of each wall. `StoragePlanData:across` (enum `Direction`,
saved as `across`), only the low/high meaning is stored (`high`: East or South), so it stays valid when Start side turns
(`acrossFor` gives the compass side shown on the button). Default and missing/unknown value: the low-coordinate side (West / North), which
is what the fill did before, so existing layouts are unchanged. `StorageBlocks:detect(chests, order, side, across)` sets the sign of the axis
perpendicular to the Start side (`longSign`/`otherSign` of the `Block`); Start side keeps the sign of its own axis. Like Start
side it re-plans (`StoragePlan:setAcross`) and the Plan settings button is in [storage-menu.md](storage-menu.md). Supporters share the
leader's `StoragePlanData`, so they follow it. Test `acrossTheWallPicksTheWithinBlockStartSide`, `acrossAndOwnersAreSavedLeniently`.
Why: user, "I should be able to give a second direction where it prioritizes putting stuff, and then it just shouldn't mix the chests as
much", clarified as "Across the wall (E/W)": a second compass setting perpendicular to Start side, chests inside each block filled
from that side.

## Reorder (Auto sort with a plan)

Items lying in the wrong planned chest are moved to where the plan puts them, so a changed layout or a re-plan sorts itself
out over time. Code: `Reorder` (pure decisions), trip in `ChestSorterLogic` (`Mode.REORDER`, `reorderTake`).
Why: user, "wrongfully sorted items should also be just reordered in auto mode. This is especially useful, when the layout is
changed."

- **Only when idle**: a trip is looked for only when the carry is empty and the input chest holds nothing placeable (`placeable`;
  input always has priority, checked again before every trip). Scans run at most every `RETRY_TICKS` (40, `State.reorderAt`).
- **What is misplaced** (a stack that also has a target with room, `StoragePlan.targets` without the source chest):
  rank 0 = the item's category differs from the chest's category, or an Overflow chest holds something whose category chests
  have room now (Overflow drains back; an item whose category has no room never leaves Overflow, so no ping-pong);
  rank 1 = right category, wrong sub-category chest, only moved into its own sub with room; or right sub-category but a worse
  tier than a chest with room offers (see "One item per chest": e.g. iron lying in another item's own chest moves to iron's). An item already in its own
  sub chest, own item chest or at the best tier it has room for stays. Painted chests: their category is fixed, other categories in them are misplaced like anywhere.
- **Source choice**: `Reorder.findSource`, the chest nearest the golem that has a rank 0 stack, else the nearest with rank 1.
  The cost is one `StoragePlan.targets` call per item type (memo), not per stack. Stacks the golem cannot take (Keep layout
  (taking) leaves 1 per slot) are skipped in the scan and the counter, so the same chest is not chosen forever.
- **Trip**: walk to the source, take the movable stacks (same room booking and `TransferBudget` as taking from the input,
  at most the carry), then the normal deliver path. The source chest is not a delivery target of that trip. What cannot be
  delivered goes back to the source chest (`State.reorderFrom`, BACK mode); nothing is dropped.
  While `reorderFrom` is set, pick and deliver use the same rule, `Reorder.targets` only (strictly better chests than the
  source, never "wrong" again), so a carry whose target filled mid-trip cannot loop; with no such chest it goes BACK. If BACK
  makes no progress (the source is full again) or the source/BACK chest is unreachable (`WalkWatch` blocks REORDER and BACK
  targets like delivery targets), `reorderFrom` is cleared and the input takes the carry.
- **Stays crossed**: a spill (right category, other sub chest) or an Overflow stack whose best chests include the source stays
  where it is; crossed spills are not "fixed" back and forth. A constant feed into the input (a hopper) starves reordering by
  design: the input always has priority.
- **One team per hall**: chests that are another team's (another Auto-sort Chest Sorter's, with a different input or area) input, or inside its area, are never reordered
  (neither source nor target, `Reorder.Foreign`, found through the `AutoSorters` registry at each scan (a golem can be anywhere, assignments have no range limit)), because two plans would move
  items back and forth. Normal sorting is not affected. Teammates (a leader and its supporters, [sorter-teams.md](sorter-teams.md)) are not foreign; a source chest one member works on is claimed for 200 ticks so the others skip it.
- **Counter**: `StoragePlan.misplacedStacks(level, golem)` = stacks that could move now (stacks with nowhere to go are not
  counted, they would never finish), cached `VIEW_TICKS` (also dropped when the golem's own sync changes the plan, `StoragePlanData.revision`), skips unreachable-blocked chests. The Status tab shows "Reordering: N stacks left" during a trip (not while returning items).

## API for the UI and highlight tasks (stable)

```java
StoragePlan.get(ServerLevel, CopperGolem) -> View
record View(boolean planned, List<BlockView> blocks, int newChestCount, List<StorageCategories.Slot> unplaced)
record BlockView(int index, List<ChestView> chests, int w, int h, int d, boolean xLong, int longSign, int otherSign)  // chests in fill order, index 0 = the walk start; xLong = long axis is x; signs: +1 fill starts at the low end of the axis, -1 at the high end (StorageBlocks)
record ChestView(BlockPos pos, int cat, int sub, boolean painted, Status status, boolean fresh, int unit)  // unit = row (columns order: column) number inside the block, equal = same row; + color(), catName(), subName(); fresh = never planned (joined as Overflow on growth)
enum Status { SORTED, WRONG, EMPTY }   // all contents belong to its category / holds another category / empty
StoragePlan.replan(ServerLevel, CopperGolem) -> boolean                          // false: part of the area unloaded, or no chest
StoragePlan.paint(ServerLevel, CopperGolem, BlockPos, int cat) -> boolean         // cat 0..12, either half of a double chest, redistributes the subs
StoragePlan.unpaint(ServerLevel, CopperGolem, BlockPos) -> boolean
StoragePlan.paint(ServerLevel, CopperGolem, Collection<BlockPos>, int cat) -> EditResult   // batch: one scan, one redistribution; all or nothing
StoragePlan.unpaint(ServerLevel, CopperGolem, Collection<BlockPos>) -> EditResult
enum EditResult { OK, NOT_LOADED, NOT_IN_AREA, NO_AREA, BAD_CATEGORY }
StoragePlan.preview(ServerLevel, CopperGolem) -> Preview | null                  // what replan() would make, on a deep copy (StoragePlanData.copy()); null: area not loaded / no chest
record Preview(StoragePlanData data, int[] categoryChests, Set<Long> chests)       // data.plan = pos->code in fill order; categoryChests[cat]; chests = the set it was made for
StoragePlan.apply(ServerLevel, CopperGolem, Preview) -> boolean                  // installs plan/painted/fresh/missing/anchor only if the chest set and anchor are unchanged, else false (preview again)
StoragePlan.countPresent(ServerLevel, CopperGolem, Collection<BlockPos>) -> int   // how many positions are chests of the area, one scan
StoragePlan.invalidate(CopperGolem)                                              // drops the cached View and misplaced count
StoragePlan.misplacedStacks(ServerLevel, CopperGolem) -> int
StoragePlan.canonical(ServerLevel, CopperGolem, BlockPos) -> BlockPos            // the listed half of a chest, null if not in the area
StoragePlan.setFillOrder / setDirection / setAcross / setSpare / setEven / setMultiplier(ServerLevel, CopperGolem, ...) -> boolean   // store the setting and replan (false: replan refused, setting stored)
View.find(BlockPos) -> ChestView                                                  // by listed position
StorageCategories.ALL / OVERFLOW / classify(ItemStack) -> Slot(cat, sub) / catName(cat) / subName(cat, sub) / color(cat) -> DyeColor
GolemData.storage : StoragePlanData                                              // settings, slots (see above)
```

`get` is cached per golem for 10 ticks (`StoragePlan:VIEW_TICKS`; any change through this class resets it), so highlight callers may ask every tick. `get`, `paint` and `replan` scan the area and may create or re-sync the plan. `get` lists all chests of the area (also with no plan: then `planned` is false and all show as Overflow). A chest's colour is
the category's `DyeColor`. WRONG is by category, so spill items in a chest of the same category are SORTED; an Overflow chest is SORTED when it holds anything (that is its job) and EMPTY otherwise. `paint` and `unpaint` take the level in addition because they need the area's chests.

## Tests

`ReorderTest` and `ConsolidateTest` cover Reorder and consolidation. `StoragePlanTest` (see [../architecture/testing.md](../architecture/testing.md)): classify table, blocks (aisle split,
nearest first, vertical/horizontal joins, double chest once, fill orders), plan (every sub a chest, spare, even sorting, painted,
too few chests), growth, shrink, emptied category, no re-plan while partly unloaded, placement (sub chest, spill, overflow,
stays in input, layout marker), shared-slot promise, timing, pruning, codec. Not covered by a test: the unreachable-chest
skip (needs a 900 tick walk), the double chest across an unloaded chunk edge (guard only, see destinations).
