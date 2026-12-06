# Transporter profession and follow mode

Transporter golems move everything from chest A (`input` assignment) to chest B (`output`
assignment), up to 9 full stacks per trip. Vanilla signatures behind this are in
[vanilla-copper-golem.md](../architecture/vanilla-copper-golem.md).

## Entry points

- `profession/transporter/TransporterProfession:init` declares it (id `coppergolemsrevamped:transporter`,
  slot group `carry` = 9 slots, max 64, `data.items` indices 0..8, plus the `filter` group (below); assigns `input`, `output`;
  tick = `TransporterLogic::tick`).
- `profession/transporter/TransporterLogic:tick` is the work loop; static helpers below.
- `ai/FollowMode:tick` is follow mode.

## Far-walk give-up

A chest in an unloaded chunk is walked to blindly (`Interact:walkTowards`), which needs a way out. `TransporterLogic:farGiveUp`
gives up when the horizontal distance to the target has not improved by 2 blocks within 200 ticks (no distance limit: assignments
have no range, user request, so the old 256-block cap is gone). It then stops navigation, waits 1200 ticks (walking back to the last position that made progress, so
it ends up near the loaded chest it came from) and tries again. While waiting, `TransporterLogic:status` feeds the Status
tab (`ProfessionStatus`): "Can't reach chest B (no path)". A reachable chest is unaffected: it keeps
making progress, and the counter resets whenever the target changes or its chunk is loaded.

Why: without a path (river, cliff, other island) the walk never ended, and the golem's chunk ticket moved with it, so a
golem "randomly disappeared" into the wilderness. The no-progress rule is the only exit now, so a golem sent to a far chest across an
ocean stops after 200 ticks. The cooldown retries because the obstacle (a bridge, a moved chunk) may be gone later.

## Work loop (`TransporterLogic:tick`, one call per server tick)

1. Give-up wait or cooldown running: decrement, return (a give-up wait also walks back to the last position with
   progress, see "Far-walk give-up").
2. Either assignment missing, or either block no longer a container: stop navigation, retry in 40 ticks. A chest whose
   chunk is not loaded is not "missing": when it is the next target the golem walks towards it without reading it
   (`Interact:approach`), and a take while B is unloaded skips the "B can take it" check (a type B refuses then comes
   back to A). See [chunk-loading.md](chunk-loading.md), "Unloaded targets".
3. Target = A when carry is empty (or a take is still loading), B when B accepts at least one carried stack
   (`TransporterLogic:acceptsAny`), else A (return trip, below).
4. Not in reach: `Interact:approach` walks to a stand position within 1 block of the chest (2 blocks as
   fallback if none is reachable), see [../architecture/interaction.md](../architecture/interaction.md).
   For an unloaded target `TransporterLogic:farGiveUp` runs first (see below).
5. In reach: stop, look at chest, then
   - carry empty: `takeAll(A, carry)` of only the stacks B can take right now (`canInsert(B, stack, keepLayoutStore)`, plus the
     filter); nothing moved (A empty, or nothing B accepts) -> wait 40 ticks; else open A's lid
     (`Interact:openChest`, `TAKE`) and wait 20 (`Interact.OPEN_TICKS`).
   - carry non-empty, at B: `insertAll(carry, B)`; leftovers stay in carry and mean B is full -> wait 40; else open B's lid
     (`INSERT`) and wait 20. If B still refuses the whole carry after the wait, step 3 sends the golem back to A.
   - carry non-empty, at A (return trip): `insertAll(carry, A)` puts it back (same lid/wait handling); what A refuses too
     stays in carry and is retried every 40 ticks at whichever chest accepts first.
6. `GolemData.save` after each take/insert.

### Types B refuses

Why: with Keep layout (storing) on, B only accepts types it already holds a non-full stack of. The golem used to take every type
from A, deliver what B took, and stand at B with the rest forever (retrying every 40 ticks); e.g. A with 64 sticks and
64 logs, B with only a stick placeholder: 63 logs stuck in the carry. Now the take only picks types B can take, and a
carry B refuses entirely (B changed meanwhile, or is physically full) goes back to A, so the items are in a chest, not
the golem, and the golem is free for anything B accepts later. This holds with Keep layout off too: there it only
matters when B is full. `canInsert` checks `canPlaceItem` like `insertAll`, so a "B accepts" never ends in a 0-item
insert (no A/B ping-pong). Cost: a type B has only a little room for is taken in full; the rest rides back to A.
Tests: `TransporterTest:keepLayoutLeavesTypesBCannotTake`, `TransporterTest:carryBRefusesGoesBackToA`.

### Duplicate assignments

Assigning the same chest as both A and B (or any other duplicate assignment) is allowed on purpose: nothing checks
for it. Why: user decision, "if someone wants to do it, let them".

**Keep layout:** `TransporterLogic:tick` passes `GolemData:keepLayoutTake` to the budgeted take and `keepLayoutStore` to the budgeted insert, so with taking on chest A keeps 1 item per slot and with storing on chest B only gets merged into non-empty same-item slots; types B has no such stack for stay in A (see "Types B refuses" above). See [keep-layout.md](keep-layout.md).

**Transfer limit:** `takeAll` / `insertAll` run through `TransferBudget` (16 items per 5 ticks). A take cut short by the budget sets `State.loading` so the golem stays at A (lid kept open, wait until the next window) and only delivers once a take ends with budget left; a cut insert just repeats at B. See [../architecture/transfer-limit.md](../architecture/transfer-limit.md).

Reach is `Interact:inReach` (1 block, plus diagonal-up and below), fallback `Interact:nearReach` (2 blocks); a container
target out of any adjacent spot (tall pillar) uses the extended vertical reach, see interaction.md "Vertical reach".
The old 2-block `TransporterLogic:inReach` was deleted once every profession used `Interact`.

Why wait 20 ticks after a successful move: the lid is open for `Interact.OPEN_TICKS`, and the golem should stand
there while it is (otherwise it walks off and the lid closes early on distance).

Why: navigation is driven by the profession itself because the vanilla brain does not tick for a
Transporter (`GolemTicker` skips it). `PathNavigation` is ticked in `Mob#serverAiStep` before
`customServerAiStep`, independent of the brain, so `moveTo` works while the brain is skipped.

## Filter tab (user request: a filter of up to 9 items, then "different modes" instead of empty = none)

The Transporter has a second slot group `filter` (`TransporterProfession:FILTER_FROM` = `data.items` indices 9..17, max 1,
`filterAt(3, 0)`), shown on the **Filter** tab (see [gui.md](gui.md)) in the same cells as carry on the Inventory tab.
The items are real: the player puts one in, it stays in the golem, and it is dropped to the player on a profession change
and on death like every other slot (`GolemService:drop`); nothing in the work loop touches them. Why in `items` and not a
new list: drop, reset and the container/menu code then work unchanged; the carry code uses `TransporterLogic:carry`, a
live `subList(0, 9)` view, so the filter slots are never carried.

`GolemData.filterMode` (`core/FilterMode`, saved as `filter_mode`, default Off, reset to Off on a profession change) is
cycled Off -> Whitelist -> Blacklist by the button at (2,4) (icon glass pane / white wool / black wool, lore explains):
- **Off**: everything moves, the filter items are ignored.
- **Whitelist**: only stacks matching a filter slot move. An empty whitelist moves nothing (Status: "Whitelist is empty:
  nothing to move").
- **Blacklist**: everything except matches moves.
Matching is `ItemStack.isSameItem` (item type only, components ignored). Why: keep it simple; a named or damaged item
counts as its type.

`TransporterLogic:tick` takes from A through `TransferBudget:take(..., accepts(data))`; non-passing stacks stay in A.
"Nothing passing in A" is "nothing moved", so the golem waits 40 ticks like for an empty chest. The delivery to B never
filters: carried items that no longer pass (filter changed mid-trip) are still delivered, never stranded. (The take also
skips what B cannot take, see "Types B refuses".)

Migration: old saves have 9 items and no `filter_mode`. `TransporterProfession:migrate` pads the list to 18 (called from
`GolemTicker` and the `GolemMenu` constructor, like the other per-profession migrations); the mode reads as Off.

## State

- Persistent: `data.items` (carry 0..8, filter 9..17, survive reload), `data.filterMode` and `data.assignments`.
- Transient: cooldown and re-path timers in `TransporterLogic`'s `WeakHashMap<CopperGolem, State>`.
  After a reload the golem simply recomputes from carry and assignments. A profession change drops the entry
  (`TransporterLogic:forget`, the `Profession.Forget` hook every logic class with a `STATES` map has).

## Item helpers (static, usable from a GameTest)

- `takeAll(Container src, List<ItemStack> carry): boolean` (optional limit and `Predicate<ItemStack>`) merges same-item stacks (normal max
  stack size), then fills empty slots; shrinks the source.
- `insertAll(List<ItemStack> carry, Container dst): boolean` same into a container
  (`canPlaceItem`, container max stack size respected); remainder stays in `carry`.
- `canInsert(Container dst, ItemStack stack, boolean keepLayout)`: would the insert move at least one item (no change
  made); `acceptsAny(carry, dst, keepLayout)` is the same over a carry.
- `containerAt(Level, BlockPos): @Nullable Container`, `isEmpty(list)`.

Why a hand-written merge loop instead of `HopperBlockEntity.addItem(from, to, stack, dir)`: that
method has hopper side effects (cooldown, `from`-sided logic) and needs a source container; the
loop is small and deterministic.

## Double chests

`containerAt` uses `ChestBlock.getContainer(ChestBlock, BlockState, Level, BlockPos, boolean ignoreBlocked)`
with `ignoreBlocked = true`, which returns a combined container for double chests, so both halves
count. Non-chest blocks fall back to `level.getBlockEntity(pos) instanceof Container`.

## Not done

Showing the first carried stack in the golem's hand is done as a display copy that cannot duplicate (marked copy, drop
chance 0, `CopperGolemMixin` blocks vanilla's "throw the held item" for it), see "Hand display" in [gui.md](gui.md). (The
chest lid animation is done, see
[../architecture/interaction.md](../architecture/interaction.md).)

## Follow mode (`ai/FollowMode:tick`)

GUI toggle sets `data.following` and `data.followPlayer`; the golem follows that player.
- Player not found in the golem's level (offline, other dimension, spectator): stand still, flag kept.
- Distance > 3: `moveTo(player, 1.0)`, path recomputed at most every 10 ticks.
- Distance <= 2: stop navigation and look at the player. No teleport.

Why: the profession pauses while following because `GolemTicker` calls `FollowMode.tick` instead of the
brain or the profession tick whenever `data.following` is set; nothing in the profession code
needs to know. The transient timers are not shared with the Transporter, so resuming starts clean.
