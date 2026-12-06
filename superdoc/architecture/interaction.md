# Interaction helper (`ai/Interact`)

Shared by every profession (all with the extended container reach, see "Vertical reach"): where a golem stands to touch a block, and the visible chest lid. A profession
only calls two methods, `Interact.approach` while walking and `Interact.openChest` when it moves items.
Adopted by every profession that moves items or walks to a block: Transporter, Cleaner, Crafter, Farmer and Lumber
(chests and, for the non-chest targets, `approach` only); see "Adopting". The old 2-block `TransporterLogic:inReach`
is gone; the 2-block rule survives only as the `nearReach` fallback.

## Reach rule

User rule: golems get within 1 block of what they interact with, 2 blocks only if that is impossible. Lumber reaches up the
trunk from the ground, so the break check for a tree log is its own horizontal rule (`LumberLogic:breakAllowed`,
`LumberLogic:REACH_H`); the walking still goes through `approach`. Target P, golem feet block F, offset = F - P. A stand position is one of:

| Stand spot (offset) | Meaning |
| --- | --- |
| 4 orthogonal neighbours at P.y (dy 0) | normal case |
| 4 orthogonal neighbours at P.y-1 | target diagonally one block up |
| 4 orthogonal neighbours at P.y+1 | target diagonally below (golem on a step); ranks lower |
| P.above() (dy +1, same x/z) | golem stands on the target, interacts below it; ranks lower |

Not stand spots: the 4 horizontal diagonals (that is 2 blocks away).

A spot is valid when `Interact:canStand` holds (bounding box free of collision, solid support below; checked with
the golem's real `getBbWidth/Height`) and navigation can finish a path to it (`createPath(spot, 0)`, `Path#canReach`).
Standing on a chest is allowed (vanilla golems do too: its collision shape is not empty).

### Vertical reach (every profession)

User request: "All golems should get the extended chest reach, like the chest sorter. They should still try to get close."
Why in `approach` itself: the 5-argument form now passes `vReach = CONTAINER_REACH` (6) when the loaded target block holds a
`Container` (chests, barrels, furnaces, hoppers...) and 0 for everything else (crops, trees, crafting table, so a Farmer never
harvests from 6 up). Every profession therefore gets the sorter's walk target (closest normal 1-block spot first, tall spot only
when none exists) and `arrivedOpen` unchanged: golems still walk adjacent when they can and do not stop at max reach. The
6-argument form stays for explicit values (0 = off).

`approach(..., int vReach)`. With `vReach > 0` the normal spot search runs first;
when it finds none, `Interact:tallPos` takes the best standable, path-reachable spot with feet within 1 block horizontally
(Chebyshev) of the target and at most `vReach` above or below it (nearest in height first) **and with an open L-shaped path**
(`Interact:openLine`, from the spot's eyes: either up/down the golem's own column to the target's height and sideways into the
target, or sideways at eye height into the target's column and along it to the target; passes if either leg path has no
full collision block, the target excluded (leg (a) never touches the golem's support or what the target rests on; leg (b) crosses only the target's column between eye height and the target, so it may pass the block the target rests on); a diagonal spot may use either corner column). `Interact:tallReach` (pure geometry) plus `openLine` from the golem's block-centre eye height (the same origin `tallPos` uses) counts the
golem as arrived (`Approach.tall`); at the target's own height (dy == 0) the line check is skipped, so a chest between barrels
arrives from a diagonal at once. It replaces the 60-tick wait for the 2-block fallback.
`openChest(..., closeDist)` lets a golem keep the lid open at that distance; the default is now `TALL_CLOSE_DIST` (8) for every
profession (the old 3 was removed: a golem 6 up is farther than 3). The sorter's constant is `ChestSorterProfession:REACH`: [../features/chest-sorter.md](../features/chest-sorter.md).

Why an L and not a straight eye-to-centre line: a straight line crosses the full blocks directly below/above the target in its own column (top of a barrel stack, chest on glass) and the golem's own support block (reaching down from a ledge). Why the line rule: no reach through floors. Without it a chest above a slab (or in a sealed room below) got a
stand spot on the other side of the solid block and the golem took/inserted through up to 5 blocks of floor. A chest with
no open spot is given up like any unreachable target. Tests: `ReachTest` (sorter, Transporter and Smelter: chest on a pillar works, chest above a slab does not).

## API

All static, `com.coppergolemsrevamped.ai.Interact`.

- `boolean approach(ServerLevel, CopperGolem, BlockPos target, Interact.Approach st, double speed)`: call once per
  tick while the golem should be at `target`. Returns true when the golem is in reach and standing still (navigation
  stopped): do the work now. Otherwise it drives navigation and returns false. It does not set a look target.
  - `Interact.Approach` is the per-golem walk state (one field in the profession's transient `State`, create it
    with `new Interact.Approach()`). It resets itself when `target` changes. Call `st.reset()` after the work at the
    target is finished (only on success; on "nothing to do, retry later" keep it, so a fallback stays in force).
  - Fallback: if no reachable 1-block spot is found 3 repaths in a row (60 ticks), or the golem makes no progress
    towards the chosen spot for 60 ticks (that spot is blacklisted, the next one is tried), `approach` switches to the
    legacy behaviour for that target: walk to the block centre and accept `nearReach` (horizontal <= 2.0 to the
    centre, target 2 below to 1 above the feet). `st.isLegacy()` reports it.
  - Legacy give-up: a legacy walk that gets no closer to the target for `LEGACY_STUCK_TICKS` (200, airborne ticks do
    not count) resets the `Approach` and starts over with the spot search. Why: the legacy walk had no limit, so a golem
    blocked for good walked against the wall forever; a reset also notices a path that has opened since. Callers with
    their own give-up (Farmer, Crafter, Smelter, Lumber skip lists) are unaffected: they act on the distance, not the mode.
  - Unloaded target: `approach` never reads it (no `standPos`, no fallback counting); it calls `walkTowards` at repath
    rate and returns false until the chunk is loaded. See [../features/chunk-loading.md](../features/chunk-loading.md),
    "Unloaded targets".
- `boolean inReach(CopperGolem, BlockPos target)`: strict 1-block rule (feet on one of the spots above).
- `boolean nearReach(CopperGolem, BlockPos target)`: the 2-block fallback rule.
- `@Nullable BlockPos standPos(ServerLevel, CopperGolem, BlockPos target)`: best reachable 1-block spot, nearest to
  the golem first; null if none. One path search per candidate, so call at repath rate (`approach` does). When the
  best spot fails and more than one is left, one multi-target search (`PathNavigation#createPath(Set, int)`) asks whether
  any of the rest is reachable; if not, it returns null at once. Why: the unreachable case (walled off, out of path range)
  cost up to 13 full searches per repath (perf review #11); the per-spot order still picks the spot, so the choice is the same.
- `boolean loaded(Level, BlockPos)`: the chunk guard every assigned-position read goes through.
- `void walkTowards(CopperGolem, BlockPos target, double speed)`: walk in the direction of a target whose chunk is not
  loaded (16 blocks ahead, `LandRandomPos` as a fallback).
- `boolean canStand(ServerLevel, CopperGolem, BlockPos feet)`.
- `void openChest(ServerLevel, CopperGolem, BlockPos chest, Interact.Action)`: open the lid now, close it later
  (below). `Action.TAKE` sets state `GETTING_ITEM`, `Action.INSERT` sets `DROPPING_ITEM`. No-op if the block is not a
  container. Calling again for the same chest only extends the timer.
- `void closeChest(CopperGolem)`, `boolean isOpen(CopperGolem)`; `int OPEN_TICKS = 20`.

Why `approach` owns the whole walk and not just a position: every caller had the same copy-pasted
"repath every 20 ticks / when done" block, and the fallback needs timers and a blacklist, which belong with the walk
state. A caller shrinks to one `if (!approach(...)) return;`.

Why a no-progress timeout and a "3 nulls in a row" rule: the same reasoning as the Cleaner give-up rule (see
[../features/cleaner.md](../features/cleaner.md)): `createPath` returns null for a few ticks on the spawn tick or
mid-air, which must not trigger the fallback; a golem that cannot actually get there must not walk against a wall forever.

## The chest lid

`openChest` does what vanilla's `TransportItemsBetweenContainers` interaction does (see
[vanilla-copper-golem.md](vanilla-copper-golem.md) section 4): `golem.setOpenedChestPos(pos)`, then
`container.startOpen(golem)` on the block entity at `pos`, then the golem state. The block entity's
`ContainerOpenersCounter` plays the open sound and drives the lid (and a barrel's `OPEN` blockstate). For a double
chest only the half at `pos` is opened; the renderer takes the larger lid openness of the two halves.

Close: a server-tick hook (`ServerTickEvents.END_SERVER_TICK`, registered lazily on the first `openChest`, so no
profession has to call anything per tick and nothing needs registering at startup) closes the lid when the
golem's timer ran out (`OPEN_TICKS` = 20 ticks after the last `openChest`), the golem is farther than `TALL_CLOSE_DIST` (8) blocks from the
chest, it is dead or removed, it changed dimension, or it opens a different container. `SERVER_STOPPING` closes all.
Closing is `stopOpen` then `clearOpenedChestPos` then state `IDLE`.

Why the opener count cannot leak:
- `ContainerOpenersCounter#recheckOpeners` (a block tick scheduled every 5 ticks while count > 0) recounts the
  entities near the chest whose `ContainerUser#hasContainerOpen` is true and overwrites `openCount` with that number.
  `CopperGolem#hasContainerOpen` is true only while `openedChestPos` equals the chest (or its double-chest partner),
  which is why `setOpenedChestPos` is mandatory and why a removed or dead golem is dropped from the count by itself.
- `decrementOpeners` decrements blindly, so `Interact` only calls `stopOpen` when `getEntitiesWithContainerOpen()` still
  lists the golem (a recheck may have dropped it already); otherwise the counter would go negative.
- The counter is not saved, so an unload or stop cannot leave a chest "open" (a barrel's blockstate is fixed by the
  first recheck/`SERVER_STOPPING`).

Why a global map in `Interact` and not per-profession state: the close must outlive a profession change and a
profession tick that stops running (cooldown, profession swapped), and every profession needs identical handling.

Behaviour contract for callers: the lid stays open `OPEN_TICKS`, so after a successful move set the profession
cooldown to `Interact.OPEN_TICKS` (Transporter and Cleaner do) so the golem stands there while it is open and the
animation state plays; do not open on a failed take/insert (empty source, full target), or an idle golem would
open and close the chest every retry.

A transfer cut short by `TransferBudget` (see [transfer-limit.md](transfer-limit.md)) keeps the lid open the same way: call `openChest` again and wait `TransferBudget.waitTicks`, instead of `OPEN_TICKS`.

## Adopting it in a profession

1. Add `final Interact.Approach walk = new Interact.Approach();` to the profession's `State`.
2. Replace a hand-written `if (!inReach(...)) { moveTo...; return; }` with
   `if (!Interact.approach(level, golem, pos, s.walk, SPEED)) return;`, then `setLookAt` as before.
3. After a take/insert that moved items: `Interact.openChest(level, golem, chestPos, Interact.Action.TAKE|INSERT)`,
   cooldown `Interact.OPEN_TICKS`, and `s.walk.reset()`.
4. For non-chest targets (crops, crafting table, the tree to plant at) use `approach` only. Lumber additionally
   checks `LumberLogic:breakAllowed` before breaking a log (see [../features/lumber.md](../features/lumber.md)).

Callers: `TransporterLogic:tick`, `CleanerLogic:tick`, `CrafterLogic:tick`/`CrafterLogic:walkTo`, `FarmerLogic:tick`,
`LumberLogic:tick`/`LumberLogic:breakBlock`.

Tests: `TransporterTest` (`standPosPicksNearestOneBlockSpot`, `reachRules`, `openChestClosesAfterTimer`,
`killedGolemDoesNotLeakOpener`, `walkingAwayClosesChest`, `transporterStandsCloseAndOpensLids`,
`walledOffChestUsesTwoBlockFallback`), `CleanerTest:opensOutputChestWhenDelivering`,
`CrafterTest:lidsOpenAndReachIsOneBlock`, `FarmerTest:seedsGoToSeedChestRestToOutput` (lid opened and closed),
`FarmerTest:axeHarvestsFruitLeavesStems` (1-block reach at each harvest), `LumberTest:walledInTrunkIsFelledFromTwoBlocks`
(2-block fallback). The `Interact` unit tests live in `TransporterTest` because a new test class must be listed in
`src/gametest/resources/fabric.mod.json`.
