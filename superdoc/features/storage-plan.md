# Storage plan (Chest Sorter, Auto sort)

With **Auto sort** on, the Chest Sorter plans a whole storage hall itself and sorts by that plan: every chest of the area
gets a **category** and **sub-category**, and an item goes to the chest of its sub-category. The player does not set
anything up; the only manual input is painting a chest's category (menu task, not built here).

Why: user request, "It would be really nice, if we can somehow make it take a big area and it just does all of the sorting
by itself. No manual setup, it just does it." The target hall: 14 blocks of 6 wide x 3 high chests, separated by aisles and
pillars, about 60 blocks long, area up to 64x64. The earlier Auto sort (empty chest per item group in creative order) is
replaced; see [chest-sorter.md](chest-sorter.md), Auto sort.

Code: `profession/chest_sorter/` `StorageCategories` (table), `StorageBlocks` (block detection and fill order, pure),
`StoragePlanner` (plan algorithm, pure), `StoragePlan` (level-facing: sync, placement, API); data in
`core/StoragePlanData` (nested codec on `GolemData:storage`, key `storage_plan`).

## Categories (`StorageCategories`)

13 categories in this order, each with a dye colour and sub-categories (default weight in brackets, 1 if none). An item gets
the first sub-category in table order whose rule matches (rules: registry-path regexes, vanilla `minecraft:` item tags, id
lists), else Overflow. Ores are tested first, so `deepslate_iron_ore` is an Ore, not "Deepslate".
Shapes belong to their material (stairs, slabs, walls, buttons, plates; for wood also fences, gates, doors, trapdoors, signs,
boats, shelves): `oak_stairs` is Wood/Oak, `stone_brick_wall` Stone/Stone bricks. Items no rule matches but that are a
`net.minecraft.data.BlockFamilies` variant take their family base's slot. `BlockFamilies` works at runtime in the dev runtime
(the class is in the merged jar); the lookup is wrapped so that, if the package is missing in some environment, only the
path rules remain. Results are cached per item (`classify`), cleared on tag reload.

| Category (colour) | Sub-categories |
|---|---|
| Stone (light gray) | Stone 4, Cobblestone 5, Mossy cobblestone, Smooth stone, Stone bricks 2, Granite 3, Diorite 3, Andesite 3, Deepslate 3, Cobbled deepslate 5, Deepslate bricks & tiles, Tuff 2, Calcite, Blackstone 2, Basalt, Bricks, Mud bricks, Sandstone 2, Red sandstone, Prismarine, Nether bricks, Quartz, Purpur, End stone bricks, Resin bricks, Sulfur & cinnabar (added: new 26.3 stone families) |
| Wood (brown) | Oak 4 (also sticks), Spruce 4, Birch 3, Jungle, Acacia, Dark oak 2, Mangrove, Cherry, Pale oak, Poplar, Bamboo, Crimson, Warped |
| Colour (magenta) | Wool 2, Carpets, Concrete 2, Concrete powder, Terracotta 2, Glazed terracotta, Glass 2, Glass panes, Dyes, Candles, Beds, Banners |
| Earth (gray) | Dirt & grass 5, Sand 3, Gravel 3, Clay & mud, Snow & ice, Nether ground 3, End stone, Obsidian |
| Plants (green) | Saplings (incl. azalea, mangrove propagule), Leaves, Flowers, Seeds 2, Crops 2, Mushrooms, Vines & moss, Water plants, Cactus cane & bamboo |
| Ores & metals (yellow) | Ores, Raw metals 2, Ingots 3 (incl. ancient debris, netherite scrap), Nuggets, Gems & minerals 2, Fuel 2, Storage blocks, Copper blocks (any copper block item: cut, stairs, slabs, any oxidation or wax) |
| Redstone (red) | Dust & components 2, Pistons & mechanisms, Hoppers & droppers (also chests, barrels, shulker boxes), Rails & minecarts, Lamps & lights |
| Tools & weapons (light blue) | Tools 2, Weapons (incl. shield), Arrows & ammo, Utility |
| Armor & smithing (blue) | Armor 2, Animal armor, Templates, Trim materials (mostly empty: earlier subs claim the materials) |
| Food (orange) | Meat & fish 2, Crop food 2, Baked & sweets, Golden & special, Soups & stews |
| Mob drops (lime) | Rotten flesh 2, String & webs 2, Bones 2, Gunpowder 2, Slime & magma, Pearls & eyes, Leather & feathers, Rare drops |
| Brewing & magic (purple) | Potions, Brewing ingredients, Enchanting & books 2, Experience |
| Overflow (white) | Overflow: everything no rule matches (spawn eggs, music discs, pottery sherds, utility blocks...), plus the spare chests |

The default weight says how much is typically stored. Lead's decision: items nobody listed (music discs, sherds, spawn eggs)
stay Overflow. Extra sub "Sulfur & cinnabar" is an addition to the user's table (otherwise those stone blocks fall to Overflow).

## Blocks (`StorageBlocks:detect`)

`ChestSorterLogic:destinations` gives the chests and barrels of the area (loaded chunks, a double chest once, the input
chest excluded). Chests that touch by a face (6 neighbours, up and down included; both halves of a double chest count) form
one **block**. Aisles, pillars and walls split blocks. Blocks are ordered by the distance from the input chest to the
block's nearest chest (block 0 = nearest), ties by reading order. The input chest is never in a block.
A block has a bounding size `w` (along its longer horizontal axis), `h`, `d` and its chests in **fill order**:

- `rows` (default): top layer first (y descending), then along the longer horizontal axis starting at the end nearer the
  input chest, then along the other axis nearer-input first.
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
3. **Packing** in block order and fill order, categories in table order. A category that does not fit in the rest of the
   current block *and* (fits in one block *or* the remainder is tiny, `< min(4, count / 3)`) starts at the next block; the
   skipped chests go to the previous category. If the total does not fit (or the spare would not be left), the extra share
   shrinks in 5% steps until it does. If even the minimum does not fit, what fits is placed and the other subs have no chest
   (`View.unplaced`). Leftover chests are Overflow.
4. **Even sorting** (setting `even`, default on): after a category's last chest it also takes the rest of that row (columns
   order: column) of its block, so categories end on full rows. Why: user, "an option to prioritize even sorting, so these
   single chests in the next row for stuff are gone".
5. **Sub split** inside a category: its chests (painted ones included), in order, are split among its subs: each at least
   one, the rest by weight (largest remainder), contiguous runs in table order. With fewer chests than subs the first subs
   get one each.
6. **Painted chests**: the player may paint a chest's *category* only, never a sub-category. A painted chest stays in its
   category and counts toward that category's chests; the golem assigns subs over all chests of the category.
   Why: user, "Users should only be able to paint the main category. The rest is done by the golem".

When the plan is made: Auto sort on with no plan (the first `destinations` call, so the menu toggle needs no hook), or
`StoragePlan:replan`. Not on every tick. A plan is made or changed **only when every chunk of the area box is loaded**
(`StoragePlan:areaLoaded`): the golem's chunk ticket (radius 3) can leave a 64-wide area partly unloaded, and chests there
are merely unseen, not gone. Why: otherwise a half-loaded area would look like a mass removal and re-plan the hall.

### Growth and shrink (`StoragePlan:syncCore`, run by `destinations`)

- **Growth**: all planned chests exist and new chests appear: the new ones are not in the plan and act as Overflow; nothing is
  re-planned; `View.newChestCount` tells the UI. The user can re-plan or leave them. Why: user, "if the area is enlarged
  and there are more chests now and none of the old ones are gone, the new ones should at first count as overflow; the
  user can auto layout again or leave them as overflow".
- **Shrink**: planned chests are gone (chunk loaded, no destination there): only the affected categories are re-planned,
  their subs are redistributed over the category's remaining chests; a category with no chest left takes Overflow chests
  (first in order, as many as it lost). Everything else stays. Chests not yet in the plan join as Overflow at that point
  (so the banner count resets).

### Layout slots and settings

`StoragePlanData`: `plan`, `painted`, `fillOrder`, `spare`, `even`, `multipliers[13]`, three layout `slots` (each a copy of plan +
painted, `saveSlot(i)`, `loadSlot(i)`, `slotUsed(i)`, `clearSlot(i)`). Data only; the UI is another task. Loading a slot
into an area that changed is reconciled by growth/shrink on the next decision. Leaving the Chest Sorter profession clears
the plan, painted chests and remembered items (`GolemService:changeProfession`); slots are kept.

## Placement (Auto sort with a plan)

`ChestSorterLogic:targets` -> `StoragePlan:targets` (`takePlaceable`, `pick`, `deliver` all go through it): item -> classify ->
1. planned chests of its (category, sub-category) with room;
2. else **spill** into other chests of the same category with room (user: "if carpets is too full, it should still be able
   to overflow into other color chests as well, and basically dynamically adjust it");
3. else Overflow chests with room (chests not in the plan count as Overflow);
4. else the item stays in the input chest (never picked up).

Inside the tier, chests that already hold (or remember) the item win; the golem then goes to the nearest. In planned mode
there is no "one group per chest" and no "one new type per trip": the plan decides. The toggles Group similar items, Stack
vertically and Remember items matter only without Auto sort (remembered items are still recorded when that setting is on).
`takePlaceable` promises room per chest (what the carry holds and what it takes this call), so two item types never count
the same free slots twice. Keep layout (storing) still protects non-empty chests; Auto sort may fill an empty one.
Busiest items are not pulled forward (the creative/table order starts at the block nearest the input chest). One golem per
hall; several golems each have their own plan (lead's defaults).

A chest the golem cannot reach (walking to it 900 ticks without arriving) is skipped for 1200 ticks and another target chosen.

## API for the UI and highlight tasks (stable)

```java
StoragePlan.get(ServerLevel, CopperGolem) -> View
record View(boolean planned, List<BlockView> blocks, int newChestCount, List<StorageCategories.Slot> unplaced)
record BlockView(int index, List<ChestView> chests, int w, int h, int d)       // chests in fill order, index 0 = nearest the input
record ChestView(BlockPos pos, int cat, int sub, boolean painted, Status status)  // + color(), catName(), subName()
enum Status { SORTED, WRONG, EMPTY }   // all contents belong to its category / holds another category / empty
StoragePlan.replan(ServerLevel, CopperGolem) -> boolean                          // false: part of the area unloaded, or no chest
StoragePlan.paint(ServerLevel, CopperGolem, BlockPos, int cat) -> boolean         // cat 0..12, redistributes the subs
StoragePlan.unpaint(CopperGolem, BlockPos)
StorageCategories.ALL / OVERFLOW / classify(ItemStack) -> Slot(cat, sub) / catName(cat) / subName(cat, sub) / color(cat) -> DyeColor
GolemData.storage : StoragePlanData                                              // settings, slots (see above)
```

`get` lists all chests of the area (also with no plan: then `planned` is false and all show as Overflow). A chest's colour is
the category's `DyeColor`. WRONG is by category, so spill items in a chest of the same category are SORTED. `paint`
takes the level in addition to `(golem, pos, cat)` because it needs the area's chests.

## Tests

`StoragePlanTest` (see [../architecture/testing.md](../architecture/testing.md)): classify table, blocks (aisle split,
nearest first, vertical/horizontal joins, double chest once, fill orders), plan (every sub a chest, spare, even sorting, painted,
too few chests), growth, shrink, emptied category, no re-plan while partly unloaded, placement (sub chest, spill, overflow,
stays in input, layout marker), shared-slot promise, timing, pruning, codec. Not covered by a test: the unreachable-chest
skip (needs a 900 tick walk), the double chest across an unloaded chunk edge (guard only, see destinations).
