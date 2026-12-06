# Highlights

Per-player outlines, dots and text drawn in the world for ONE player, with a vanilla client and no resource pack.
Used by the `/coppergolem` settings (storage plan, debug mode) and by the Targets tab "Show" buttons.

Why: user request. Players set up highlights once and the settings count for every storage hall ("Players should
set it up once and settings should count for all storage halls"); the Show buttons always see through walls
("always seethrough"); a debug mode shows pathfinding and targets ("add a debug mode setting, which shows path
finding, target block and so on"); see-through is a choice ("Can we decide whether it is see-through?").

## How it works: fake display entities

`highlight/FakeDisplays` builds real `Display.BlockDisplay` / `Display.TextDisplay` instances that are never added
to a level (ids come from the entity id counter). Their synced data is read (`getNonDefaultValues`) and sent only to
that player: `ClientboundAddEntityPacket` + `ClientboundSetEntityDataPacket`, later `ClientboundRemoveEntitiesPacket`.
Nothing is saved, ticked or tracked. The private display setters are reached with invoker mixins
(`mixin/DisplayAccess`, `BlockDisplayAccess`, `TextDisplayAccess`).
Why not real entities: they would be visible to everyone, saved with the chunk and tracked.

| Kind | Drawn as |
|---|---|
| `BLOCK` through walls | glowing stained glass cube (nearest of the 16 dyes), grown by `inflate` (default 0.002), glow colour override = the highlight's ARGB (glow outlines render through walls). Why stained glass: every texel has alpha, so the outline is a clean silhouette; plain glass has a frame and streaks and leaves specks. The face is tinted like the outline |
| `BLOCK` not through walls | the same glass without glow, 0.008 larger, full brightness: blocks hide it |
| `BOX` | 12 thin (0.06) block displays along the edges of the box over both corner blocks, same two looks |
| `DOT` | tiny (0.15) glowing cube, a path node |
| `TEXT` | `TextDisplay`, billboard centre, translucent background, full brightness, drawn in the highlight's colour, flagged see-through (otherwise walls hide it) |

Roles that can overlap use different `inflate` values so cubes never z-fight: plan 0.002, Show flash 0.01, debug heading 0.02 (a colour of exactly -1 means "no override", so white is `0xFFFFFFFE`). Box edges stop short of each other at the corners. Every piece gets a view range (2, or larger for big boxes).

## API (`highlight/Highlights`)

- `Highlight.block(pos, argb, throughWalls)`, `Highlight.box(a, b, argb, throughWalls)`, `Highlight.dot(pos, argb)`,
  `Highlight.text(pos, text, argb)`; value-equal highlights are the same client entities.
- `Highlights.set(player, channel, Collection<Highlight>)`: replaces a named channel (`"plan"`, `"debug"`, any other);
  empty clears it. `Highlights.clear(player, channel)`.
- `Highlights.flash(player, Collection<Highlight>, ticks)`: timed, in the `"flash"` channel; re-flashing renews it.
- `Highlights.registerSource(PlanHighlightSource)`: `List<Highlight> collect(ServerPlayer, HighlightSettings)`, called every
  10 ticks per player whose Show is not Off. The source decides what is shown and applies the range itself (the plan source: the whole hall when the player is
  within `range` of its area); the service applies only the entity cap and the player's through-walls setting. With no source registered the Show modes show nothing
  (the sorter's storage plan registers one).
- Pure helpers (tested): `diff(sent, wanted)`, `cap(all, maxEntities, from)`.
- State for tests: `wanted(player)`, `sent(player)`, `sentEntityCount(player)`, `sync(player)`, `update(player)`.

Packets of one sync (removes and adds) go out in `ClientboundBundlePacket`s of at most 4000. Each highlight's ids are recorded in the sent map before sending. The channel name `flash` is reserved (`set` rejects it).

Diff: every 10 ticks (`Highlights:tick`, server tick event) the union of all channels (expired dropped) is compared
with what was sent; only adds and removes are sent. Cap: 1024 entities per player (a box counts 12), the farthest
are dropped. State is dropped on disconnect and on server stop. On a respawn (new player object) or a dimension change it
is cleared AND a remove packet for every sent id goes out (a same-dimension respawn keeps the client's level, so the
entities would stay as ghosts); the Fabric respawn and level-change events trigger this at once. The update loop skips a
player with highlights Off, no debug and nothing wanted or sent. The settings attachment is registered in the mod
initializer (`HighlightSettings:init`), before the first player's data is read.
Range: only the plan source uses `range`: distance to the NEAREST point of the storage area, then the whole area shows; once a hall is shown
it stays until range + 2 (`PlanHighlights.HYSTERESIS`, no flicker at the edge). The Show flash is not range-filtered (it has priority in the
entity budget, `Highlights:wanted`, and its pieces' view range grows with the distance so far flashes render); debug uses
`DebugHighlights.RADIUS`.

## Settings (`highlight/HighlightSettings`)

One set per player, global for all halls and golems: `show` (`OFF` / `CATEGORIES` default / `STATUS`), `range`
(4..32 step 2, default 12), `throughWalls` (default false), `debug` (default false), `labels` (default true, missing in old saves/templates = on), `hideEmpty` (default false, saved as `hide_empty`, missing = off), `category` (int, -1 = all, else a category id = index into `StorageCategories.ALL`, the original table order, not the importance order). Stored as a persistent Fabric data attachment on the player, copied on
respawn (`HighlightSettings.ATTACHMENT`); the codec is lenient and snaps the range. Defaults apply only to players with no saved settings; saved per-player settings are never overwritten.
Why these defaults: user request with a screenshot of the dialog, "Make these the default settings for all players." (Show Categories, Category All, Range 12, Through walls off, Debug off, Labels on, Hide empty off).

## Command and dialog (`highlight/HighlightCommand`)

`/coppergolem` (alias `/cg`, permission level 0) opens the storage hall browser ([hall-browser.md](hall-browser.md)); `/cg settings` and the browser's Settings button open a vanilla dialog (`ServerPlayer#openDialog`, `HighlightCommand:openSettings`), built from dialog
JSON: single option Show, single option Category (All + the 13 category names in importance order; the option ids stay the category ids, so saved filters and old templates keep their meaning), number range "Range (distance to a storage area)" 4-32 step 2, booleans Through walls, Labels, Hide empty chests and Debug mode (last, just above the buttons; the template is keyed by `$(name)`, so the order does not matter to it), buttons Save / Cancel.
Initial values are the current settings.
Save is `dynamic/run_command` with the template `coppergolem set all $(show) range $(range) walls $(walls) debug $(debug) category $(category) labels $(labels) hideempty $(hide_empty)` (a template without the trailing `category <v>`, `labels <v>` and/or `hideempty <v>` still works and keeps the stored values);
the command runs as the player, so no custom payload or mixin is needed. By hand: `/coppergolem set show|range|walls|debug|category|labels <value>`
(show: off/categories/status; category: `all` or id 0..12 (ids are stable, see storage-plan.md Categories); booleans true/false/on/off; range is clamped and snapped).
Why run_command and not `dynamic/custom`: `MinecraftServer#handleCustomClickAction` has no player. The vanilla client
shows a confirmation screen for a command from a click event only when it fails to parse or is a restricted command
(for example `/gamemode`); ours is unrestricted (permission level 0). Not tried on a real client.

## Show modes: Categories and Sorting status (`highlight/PlanHighlights`)

The `PlanHighlightSource` registered in `Highlights:init`. For a player with Show not Off it takes every Auto-sort Chest
Sorter hall (a [sorter team](sorter-teams.md) once, `AutoSorters:halls`) from the registry `profession/chest_sorter/AutoSorters` (golem UUID to dimension, area box, input; refreshed by
`GolemTicker:tick` for every Chest Sorter before its early returns (frozen, following, walking, error cooldown), so a paused golem keeps
its hall; dropped after `AutoSorters.EXPIRY` ticks without a refresh) whose area box is within the player's
range (`PlanHighlights:distanceTo`, 0 inside), looks the golem up by UUID (`ServerLevel#getEntity`: loaded chunks only, so it
never loads one), reads `StoragePlan.get` (cached 10 ticks) and outlines ALL chests of the hall, always
as a BLOCK highlight (the service applies the through-walls setting). The category setting (not -1) keeps only that category's chests (and labels).

### Hide empty chests

With `hideEmpty` on, chests whose `ChestView.status` is EMPTY get no outline in either Show mode (fresh, never-planned empty chests too).
A double chest is one container, so it is empty only if both halves are; when shown, both halves are outlined. Labels: runs are computed over
ALL chests of the category filter (hidden empties never split a run, the label stays where it was), and a run with no non-empty chest gets no label.
Why: user request, "Add a toggle that allows not highlighting empty chests, so only chests with any item in them are highlighted (off by default)".

### Labels

With the Labels setting on, `PlanHighlights:labels` adds one floating text per run (connected by block faces over all cells, both halves of a double chest included; `Map` lookup, linear) of one top-level category (fresh Overflow apart) in one block, half a block above the centre of the run's whole bounding box (`Highlight.at`, exact point), in the category colour; identical labels of overlapping halls collapse and labels on one spot are nudged up 0.3:
the category name only (for example "Earth"), "Overflow", "New — Overflow" for never-planned chests; Sorting status appends " · N wrong" when
the run holds WRONG chests (summed over the category run). Why category level: user request after a hall showed a wall of overlapping
labels ("Earth > Obsidian", "Earth > Clay & mud", "Stone > Quartz", "Wood > Crimson"): "Make the strings above the chests show up only for the general category. Not the individual sub-categories."
Outlines and colours are unchanged. Why runs, not chests: user request, "Can it show text on that area, so it says what is in those chests?";
a label per chest of a 250-chest hall would be unreadable. Budget: `Highlights:cap` keeps outlines first, labels fill what is
left, so a full 1024 budget drops labels before outlines.
View cone: `Highlights:update` drops a plan label unless `Highlights:labelVisible` says the player sees it: the angle between the look vector and the
direction from the eye to the label is within `LABEL_CONE_DEGREES` (50), or the label is within `LABEL_NEAR` (3 blocks). Re-evaluated on every refresh (10 ticks); the normal diff adds or
removes only the labels whose visibility changed, so nothing flickers. Outlines are never cone-filtered. Why: user request, "If possible, only show the tag, if the user is looking at the general direction."
Height rule: `PlanHighlights:collect` adds a hall's labels only while `Highlights:labelHeightVisible` holds: `lowestY - 1 <= playerY <= highestY + 1`, with lowestY/highestY the block Y range of the hall's storage area and playerY the player's feet block Y. Per hall, per player; `LABEL_NEAR` does not bypass it. Outlines, flash and debug labels are unaffected. Why: user request, "The text labels should only be rendered, if the player is at the following height value: lowestYofSelection - 1 >= playerY && highestYofSelection + 1 <= playerY. So they are not displayed through floors anymore." The formula as typed can never be true; it was corrected to the intended range above.
Focus mode: while a player has any flash (hall browser item click, Targets-tab Show, Storage menu block flash), `Highlights:wanted` leaves the `plan` channel out for that player (outlines and labels), so only the flashed chest(s) and
their text label (the item's display name, or the Show target name such as "Input") remain; debug is unaffected. When the flash expires or is `unflash`ed the plan returns at the next sync. Why: user request,
"While a single chest is highlighted, remove the highlights and names from all the others, and additionally show the name of the item the chest was highlighted for."
A golem whose area (plus margin) is not fully loaded is skipped before `get` is called, because `get` goes through
`ChestSorterLogic:destinations`, which syncs (creates or repairs) the plan when Auto sort is on; with the area loaded that
is the same thing the golem does itself. A golem with no plan shows nothing.
Both halves of a double chest are outlined (the plan lists one). Overlapping halls (two sorters sharing an area) emit each
position once (first golem wins), so two colours never z-fight.
Why a registry: assignments have no range limit (assign-mode.md), so the golem can be anywhere relative to its hall and an
entity scan around the player or the hall would miss it. The same registry serves `Reorder:foreign`.
Why the whole hall: user request, "The range slider should decide, how far away from the area the player can be, until it
renders the whole area." So the Range setting is the distance to the area, not to each chest.
Side effect, accepted: the highlight path calls `StoragePlan.get` -> `destinations` -> `sync` even for frozen, paused or
Follow golems, and that updates `seenItems` and may create or repair the plan. The menu's paint and replan do the same.

| Mode | Colour |
|---|---|
| Categories | the category's dye colour (`DyeColor:getTextureDiffuseColor`, so the stained glass of `FakeDisplays` is that dye) |
| Sorting status | sorted green `0x55FF55`, wrong red `0xFF5555`, empty grey `0xAAAAAA`, never planned (fresh) yellow `0xFFFF55` |

Why: user, "players should be able to decide whether they want the highlights or not, and what it should show, like the
individual categories or the sorting status". Hence the two modes and the category filter (Show was Off by default until the defaults change above).
Why debug last: user request, "put the Debug mode all the way to the bottom".

## Debug mode (`highlight/DebugHighlights`)

For every copper golem with a profession within 32 blocks, every 10 ticks, always through walls: path nodes from the
current index as dots (max 32), the block it heads to in white (`Interact:headingTo`, set by `Interact:approach`, else
the open container, else `WalkTo:current`), assigned targets in orange (blocks outlined, areas as boxes) and a text line
above the golem with `ProfessionStatus:doing`.

## Targets tab "Show"

`GolemMenu:show` flashes the target (both halves of a double chest; the golem does not move, see [assign-mode.md](assign-mode.md)) to the clicking player for 10 s: gold block
outline or box edges plus a text label with the target name (for example "Input"), always through walls regardless of the settings; plan highlights are hidden meanwhile (focus mode, see Labels).
