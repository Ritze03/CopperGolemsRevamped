# Assign mode

An "Assign ..." button in the golem GUI arms the player's next block right-click(s) as that golem's
target. Server-side only; see the [vanilla copper golem reference](../architecture/vanilla-copper-golem.md)
for the golem API.

## Flow

1. GUI closes its menu, then calls `AssignMode.arm(player, golem, key)` (AREA: the spec's base key).
2. `arm` checks the key exists in the golem's current profession `assigns`; else message, no-op.
   Otherwise stores one `Pending` per player (arming again replaces it) and prints a prompt built by `ProfessionHelp:prompt` (what to click and what it is for, e.g. "Right-click two opposite
   corners of the area to clean, max 16x16, larger areas are capped"; the number comes from the spec's max size, the Chest Sorter's is 64x64).
3. Main-hand block right-clicks of that player are consumed (`InteractionResult.SUCCESS`, so the
   target block's own GUI never opens) and validated; off-hand events are ignored.
4. On success the position goes into `GolemData.assignments` and `GolemData.save` is called.
   A Chest Sorter's **input chest** also binds a Supporter to the leader using that chest (chat "Supporting <name> (N golems)");
   a Leader assigned another leader's input only gets a hint ([sorter-teams.md](sorter-teams.md), `AssignMode:click`). A Supporter
   cannot arm the area (`AssignMode:arm` refuses): its area comes from the leader.
5. After a chest/table/block assign the golem walks next to the block as visual confirmation (see Walk-to below).
   An area assign only stores the area and confirms in chat.

## Leader input hint (supporter's input)

Arming the input chest of a Chest Sorter in the Supporter role (`AssignMode:arm` -> `leaderHint`) outlines, for that player, the
inputs of the 3 nearest registered Auto-sort leaders of the dimension (`AutoSorters:leadersByInputDistance`, nearest to the player
first; nearest green, the others cyan, through walls, highlight channel `AssignMode.HINT_CHANNEL` = `assign`, set with
`Highlights:set`, not range-filtered) and prints "Nearest leader input: <leader name> at x y z (N blocks)."; with no leader
"No leader hall found - set a golem as Leader with Auto sort first." The channel is cleared by every end of the assignment
(assigned, sneak-cancel, timeout, golem gone, profession changed; `AssignMode:drop`, the tick timeout) and when another
assignment is armed. Leaders and other targets get no hint.
Why: user request, "While selecting an input of a supporter, show the nearest master input chest (so its easier, to select the
right one)" ("master" = Leader): a supporter binds only through the input chest, so picking the right chest is the whole job.

## Validation per `Kind`

- `CHEST`: block is a `ChestBlock` (wooden, trapped and copper chests all are; `CopperChestBlock extends ChestBlock`).
- `CRAFTING_TABLE`: `Blocks.CRAFTING_TABLE`.
- `BLOCK`: any non-air block.
- `AREA`: two clicks on non-air blocks. A second corner that makes the footprint larger than `maxSize` is capped,
  not refused: `AssignMode:clampCorner` moves it toward the first corner on each axis (first + sign(d) * (max - 1), Y
  kept), the capped corner is stored and the player gets "Area capped to NxN (max)". Stored as `key_a`, `key_b`
  (written once the second corner is in). Other kinds store under `key`.
  The limit applies to X/Z only; Y is unbounded (the Cleaner adds 2 blocks above the higher corner, see
  [cleaner.md](cleaner.md)). Each profession's limit is its `AssignSpec` `maxSize`. `AssignMode:areaFits` is the pure
  size check (still used by tests and logic that re-validates stored areas).
  Why capped: user decision, "cap out at the max size ... rather than decline the area".
- Wrong block: message, stays armed.

## Walk-to (visual confirmation)

After a successful BLOCK assignment within `AssignMode.CONFIRM_WALK_MAX` (32) blocks of the golem, `AssignMode:click` starts
`ai/WalkTo:toBlock`, run by `GolemTicker:tick` before follow mode and the profession tick: driven by `Interact:approach`, the
same walk the professions use (1-block stand position, 2-block fallback, see
[../architecture/interaction.md](../architecture/interaction.md)); it ends when `Interact` counts the golem in reach or after
`WalkTo.BLOCK_TIMEOUT_TICKS` (600). Why: the old "within 1 block of a stand position" check stopped the golem too early
(user: "it stops too early", should be the transporter's algorithm). After arriving the golem stands still for
`WalkTo.HOLD_TICKS` (60 = 3 s), looking at the block, then the profession resumes (a walk that times out does not hold). Why
hold: user request ("he should stay there for 3 seconds"). Freeze still wins. Transient (weak map), a profession change
cancels it.
Area assigns and far blocks start no walk (areas: user request "remove the walking around the marked area thingy again").
The Targets-tab Show button does NOT walk either, at any distance: user request, "It shouldnt walk anywhere anymore for the
Show button. It should just highlight the area." It only flashes the target ([highlights.md](highlights.md)).

## Cancel / timeout / range

- Sneak + right-click on a block: cancel. This is a `UseBlockCallback`, so sneak-clicking air does nothing
  and the timeout still applies.
- Timeout 5 min (6000 ticks, `AssignMode.TIMEOUT_TICKS`), checked on click and every server tick (the
  player gets "Assignment timed out."). The first AREA click restarts the timer. An action bar reminder repeats every 40 ticks while armed.
  Why 5 min: no assignment range, so a far target may need a walk on foot before it can be clicked (the old 30 s made that impossible).
- A block more than 32 blocks from a non-Transporter golem prints "N blocks away - works while that area is loaded (only the Transporter
  walks there)."; far targets of the other professions are waited for, see [chunk-loading.md](chunk-loading.md).
- No range limit: a target (and each AREA corner) can be any distance from the golem. The AREA size cap (64 per axis) stays.
- Cancelled automatically if the golem is dead, removed or in another dimension, or if its profession
  id differs from arming time.
- Pending state is dropped on player disconnect and cleared on `ServerLifecycleEvents.SERVER_STOPPING`
  (the static map holds strong golem references, which must not leak into another world).

## Entry points

- `AssignMode:init` registers `UseBlockCallback.EVENT`, `ServerTickEvents.END_SERVER_TICK`,
  `ServerPlayConnectionEvents.DISCONNECT`, `ServerLifecycleEvents.SERVER_STOPPING`.
- `AssignMode:arm`; pure helpers `AssignMode:areaFits`, `AssignMode:clampCorner`, `AssignMode:matches`.

## Why

- No assignment range, user request: "There should be no max range for selecting stuff with the golem (right now 32
  blocks)". (The old limit was the vanilla container search radius, which our professions do not use.) Consequences: the
  Auto-sort registry (`AutoSorters`, highlights.md / storage-plan.md) replaces entity scans around the golem; the confirmation
  walk after a block click is skipped when the block is more than `AssignMode.CONFIRM_WALK_MAX` (32) blocks away
  horizontally, so a click never sends the golem across the world; far targets are reached as in chunk-loading.md
  ("Unloaded targets"): the Transporter walks there, other professions wait until the target is loaded.
- Server-side only: the server holds all state. The server consuming the click means the chest menu
  never opens; the client only plays the arm swing.
