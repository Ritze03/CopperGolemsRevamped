# Chest Sorter profession

Takes items from an **input chest** and puts them into the chests inside an assigned **area** (up to 16x16), but only items
that some chest in the area can take. It moves at the Transporter's speed and has the Transporter's inventory. Id
`coppergolemsrevamped:chest_sorter`.

Why: user request, "takes an area of up to 16x16 and places items into the chests inside it; takes from an input chest and
only takes items it can actually place; same speed and inventory as the Transporter". The earlier version was vanilla
sorting with a higher visited-chest limit and no targets.

## Entry points

- `profession/chest_sorter/ChestSorterProfession:init` declares it: slot group `carry` (the Transporter's:
  `TransporterProfession:CARRY_SLOTS` = 9 slots, max 64, same GUI cells, shown in the hand; no filter group); assigns `input`
  (`Kind.CHEST`, "Assign Input Chest") and `area` (`Kind.AREA`, "Assign Area", max 16); tick `ChestSorterLogic::tick`.
- `profession/chest_sorter/ChestSorterLogic:tick` is the work loop; `ChestSorterLogic:status` feeds the Status tab.

## Setup

- **Assign Input Chest**: any container the Transporter accepts as a source (`TransporterLogic:containerAt`), not only
  copper chests. A golem built next to a chest gets it prefilled (the first CHEST assign, `GolemService:prefillSpawnChest`).
- **Assign Area**: two opposite corners, footprint at most 16x16 (see [assign-mode.md](assign-mode.md): a larger request is
  capped to 16x16 at assign time, not refused; `AssignMode:areaFits` / `clampCorner`). The box is the Cleaner's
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
- An area larger than 16x16 is clamped to 16x16 (`AssignMode:clampCorner`), not refused. Why: the user confirmed clamping is
  fine, in line with the other area professions.
- An item goes only to a chest that **already holds the same item type** (`ItemStack.isSameItem`, components ignored, as
  vanilla's sorter does) or **was seen holding it** (see Remembered items) and has room (`ChestSorterLogic:targets`). There is
  no empty-chest fallback: a chest that is full, empty and never seen with the item, or holds only other types is skipped.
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

## Same speed and inventory as the Transporter

- Inventory: the same carry group (9 slots, 64 each, same cells and hand display). Test `sameInventoryAsTransporter`.
- Speed: `Interact:approach` at speed 1.0, lid open/close via `Interact:openChest`, and every move through the
  `TransferBudget` (16 items per 5 ticks; see [../architecture/transfer-limit.md](../architecture/transfer-limit.md)). A take
  cut short by the budget stays at the chest (`State.loading`) and continues next window, exactly like the Transporter's.
- Reused from `TransporterLogic`: `carry`, `containerAt`, `takeable`, `takeAll`, `insertAll` (via `TransferBudget`),
  `isEmpty`, plus `roomFor` (new, how many items a container can take under Keep layout; next to `canInsert`). Not copied.
- Not carried over: the Transporter's far-walk give-up for chests in unloaded chunks. The sorter treats an unloaded input
  chest as "missing" and retries in 40 ticks; the area is at most 16x16 and assigned near the golem.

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

`sameInventoryAsTransporter`, `areaLimit16`, `unassignedSorterIdles`, `sortsOnlyIntoHoldingChests` (input with
cobblestone and dirt; chest A holds 1 cobblestone, B is empty: cobblestone goes to A, dirt stays in the input, B stays empty;
the golem comes from a Transporter stint), `unplaceableItemsStayInTheInput` (checked every tick that the golem never carries it), `takesOnlyWhatFits`,
`overflowStaysInTheInput`, `rememberedItemsKeepAnEmptiedChestATarget`, `clearedMemoryForgetsTheEmptiedChest`, `rememberOffRecordsAndUsesNothing`, `chestsOutsideTheAreaAreIgnored`, `keepsLayout`, `keepLayoutNeverFillsEmptyChest`,
`unstackableGoesToChestHoldingIt`, `movesAtTheTransferLimit`,
`onlyChestsAndBarrelsAreDestinations` (hopper and furnace holding the item are never filled; barrel, trapped and copper chest are). Elsewhere: `FreezeTest:frozenChestSorterDoesNotSort`,
`MenuTest` (carry group like the Transporter's; `settingsRememberItemsToggleIsChestSorterOnly`, `settingsClearRememberedItemsIsChestSorterOnly`), `GolemDataTest` (`seen_items`, `remember_items` round trip and default).
