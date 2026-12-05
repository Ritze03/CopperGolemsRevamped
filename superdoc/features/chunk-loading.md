# Chunk loading

Every golem with a profession keeps the chunks around it loaded and entity-ticking, so it keeps
working while no player is near. Code: `chunk/GolemChunkLoader`. Index: [../README.md](../README.md).

## Behaviour

- One ticket at the golem's chunk, radius 3 = ticket level 30. Vanilla levels:
  `ChunkLevel#ENTITY_TICKING_LEVEL` is 31, so the golem's chunk and its 8 neighbours (3x3) tick
  entities; the next ring is block-ticking only.
- Only golems with a profession (`core/GolemService:profession` not null) hold a ticket. Follow mode
  does not change that (a following golem with a profession keeps loading; harmless).
- The ticket moves with the golem: `GolemChunkLoader:keep` runs first in `core/GolemTicker:tick` and
  re-adds the ticket when the chunk changed, then drops the old spot.
- Released (`GolemChunkLoader:release`): profession set to None (`core/GolemService:changeProfession`,
  and the ticker for a golem that has none), golem removed for good (killed, discarded, converted to a
  statue, dimension change), via `ServerEntityEvents.ENTITY_UNLOAD` when
  `Entity#getRemovalReason().shouldSave()` is false. A plain chunk unload (`UNLOADED_*`, which saves)
  never releases.
- `changeProfession` calls `keep` right away, so the chunks load without waiting for a tick.

## Work area of the Chest Sorter (Auto sort)

With Auto sort on and an area assigned, the Chest Sorter additionally keeps the area box plus a one block margin loaded
(`GolemChunkLoader:keepArea`, called from `ChestSorterLogic:tick`): one radius-0 ticket (level 33, FULL, no entity ticking) per chunk,
at most 6x6 chunks for a 64x64 area, refreshed with the golem's ticket, released with it (`release`, Auto sort off, profession
change). Why: the golem's own ticket (radius 3) leaves a 64-long area partly unloaded when the golem stands at one end, and the storage
plan is only made or changed for a fully loaded area ([../features/storage-plan.md](../features/storage-plan.md)). Limit: no player
near is fine, but the area chunks stay loaded as long as the golem lives and has Auto sort.

## Unloaded targets

A golem never loads a chunk by reading one of its targets. Every read of an assigned position goes through
`ai/Interact:loaded` (`Level#hasChunkAt`, which does not load): `TransporterLogic:containerAt` returns null for an
unloaded position (all professions get their chests through it), Lumber checks the tree spot, Farmer the field corners
(`FarmerLogic:fieldLoaded`), Crafter the crafting table, Smelter (`SmelterLogic:furnaceAt`) and Distributor and Collector (`DistributorLogic:scanArea`)
their area scans; `GolemService:prefillSpawnChest`, `Interact:canStand` and the lid release check too.

- An unloaded target counts as "not available right now": the profession waits (its normal "chest missing" retry) and
  works again once the chunk is loaded. Nothing is skipped or forgotten.
- `Interact:approach` never reads an unloaded target: it walks towards it (`Interact:walkTowards`, aims 16 blocks ahead
  in the target's direction, because `GroundPathNavigation#createPath` returns null for a target in an unloaded chunk) and
  starts the stand-spot search once the chunk is loaded. The golem's own ticket moves with it, so the target loads as it
  gets near.
- The **Transporter** is the one profession that walks to a far chest on purpose: a chest that is unloaded (not missing) is
  walked to when it is the next target. Taking from A while B is unloaded skips the "B can take it" check; a type B then
  refuses goes back to A as usual (see [transporter.md](transporter.md)). The other professions wait instead. Why: they work
  several targets at once (field + chests, area + chests); walking to a far chest would unload the field and walk back,
  over and over.

- The Transporter's far walk gives up: no 2-block progress in 200 ticks (no distance limit), then a 1200-tick
  wait near the last good position and a retry (`TransporterLogic:farGiveUp`, see [transporter.md](transporter.md)). Why:
  the ticket follows the golem, so an endless walk without a path dragged a golem (and loaded chunks) off into the world.

Why (perf review #5): reading a block in an unloaded chunk loads it synchronously on the server thread, and the
professions read their chests on every tick or retry. A golem in Follow mode far from its chests, or chests about 64
blocks apart (beyond the ticket's loaded ring), loaded distant chunks again and again. `ServerLevel#getBlockState` and
`#getBlockEntity` load; `hasChunkAt`, entity queries (`getEntitiesOfClass`), `noCollision` and path finding do not.

Which chunks are loaded around a golem: the ticket (level 30) makes chunks up to 3 away from the golem's chunk FULL
(level 33 = `ChunkLevel#FULL_CHUNK_LEVEL`), i.e. a 7x7 area; targets inside it are always available.

Far assignments (no assignment range, assign-mode.md) are covered by `TransporterTest:farOutputLoadedIsDelivered` and
`farOutputUnloadedIsDelivered`: output chest 80 blocks away along a stone strip, delivered whether its chunks are forced loaded
(`approach` paths with the navigation's range) or unloaded when the golem sets off (`walkTowards`).

## Far assignments: costs (no assignment range)

- A long Transporter route moves the radius-3 ticket along with the golem: chunks load and unload as it walks (churn), and the first
  trip through ungenerated terrain generates it. The give-up rule above is what stops an endless walk.
- A Chest Sorter's `keepArea` tickets are placed at the hall wherever it is, so a hall far from the golem and from any player is kept
  loaded as long as the golem lives with Auto sort on (up to 36 chunks per hall).
- Non-Transporter professions never walk to an unloaded target: status "Waiting: target not loaded" (`ProfessionStatus`), and assigning
  a block more than 32 blocks away to one of them prints a chat note.

## Why this API

`TicketType` in 26.3 is a record registered in `BuiltInRegistries.TICKET_TYPE`; its public constructor
`TicketType(long timeout, int flags)` accepts a custom type. A type with `FLAG_PERSIST` is saved natively
by the level's `TicketStorage` (a `SavedData`, codec writes the registry name of the type), and tickets
loaded from disk are activated on level load. So no own `SavedData` is needed: after a restart the
ticket is back, the golem's chunks load and the golem ticks and refreshes it.
Why not `ServerLevel#setChunkForced`: it is the same persisted force-load as `/forceload`; removing it
for a golem could undo a player's forceload of that chunk.

Flags: `PERSIST | LOADING | SIMULATION | KEEP_DIMENSION_ACTIVE`. The last one matters: without a player
or forced chunk a dimension stops ticking, which would freeze a golem in the Nether.

Registry sync: Fabric registry sync syncs an explicit list of registries (sounds, fluids, blocks, items,
entity types, ...); ticket types are not on it, so no client needs the entry.

Why a timeout (600 ticks) with a refresh (every 100 ticks): a ticket whose golem vanished without our
hook (world edit, crash, an old save with a golem at another chunk) expires by itself instead of pinning
chunks forever. Timeouts only count down for loaded chunks.

Why reference counting (`USERS`): tickets of one type and level at one chunk merge into one, so two golems
in a chunk share it; it is removed only when the last holder leaves. Why the `HELD` map is runtime
only: after a restart the first golem tick re-adds the ticket, nothing needs saving beyond the vanilla storage.

## Limits

- 9 chunks per working golem are loaded and ticking; many golems in far-apart places add up.
- Only the golem's own area is loaded (3x3 entity ticking, 7x7 accessible), not the chunk of every assigned target. A
  target outside the 7x7 area is unavailable until the golem gets near (see "Unloaded targets"): the Transporter walks
  there, every other profession waits.
- A golem that moved to another chunk since the last world save leaves a stale saved ticket: it
  expires after 30 s of its chunk being loaded; if the golem's own chunk is not among the loaded ones it
  stays asleep until a player comes near.
- A golem removed without a removal event (world edit) leaves a ticket that expires by timeout.

## Tests

`src/gametest/.../ChunkLoadTest`: ticket present at the golem's chunk (level <= 30), moves to another chunk, released on None and on discard, kept while a second golem still shares it, and a
`TicketStorage.CODEC` round trip of our ticket type (the restart case; a real restart cannot be a GameTest), and
`unloadedTargetIsNeverLoaded` (a Transporter whose chest B is 4096 blocks away: `containerAt` reports it missing, the far
chunk is never loaded on any tick, the golem takes from A and heads for B; walled in with glass so it stays inside its
own test, see the test-bounds note below; its status reads "no path" after ~200 ticks without progress), `unreachableFarTargetIsGivenUp` (B about 212 blocks away,
golem walled in: after ~200 ticks the status reads "no path" and B's chunk was never loaded) and `golemsDoNotUsePortals`
(golems in an end and a nether portal block for 100 ticks stay in their dimension; `mixin/EntityMixin` cancels
`Entity#setAsInsidePortal` for a CopperGolem that is not in Follow mode, so the golem keeps its workplace).

Why `ticketMovesWithGolem` teleports the golem 40 blocks up (no gravity) into the next chunk: GameTest
structures are packed side by side, so the next chunk lies inside another test's bounds, and that test's
`GameTestInfo#succeed` discards every entity in its bounds. The golem was discarded before its first
tick, so `keep` never ran ("no ticket at ..." in about 1 of 4 runs, depending on which neighbour finished
on the same tick). It was a test race, not a production bug. Tests that move entities must keep them out
of other tests' bounds. (A far chunk held by a test-own ticket was tried: it never became entity-ticking.)

Why `ticketMovesWithGolem` has `maxTicks = 3000`: it waits for the next chunk to be entity-ticking before
teleporting. GameTests tick as fast as the server can, but chunk generation/promotion runs on worker threads;
in a batch of 50 parallel tests that sometimes took longer than the old 200 ticks (~1 s), giving about 1 failure
in 3 full runs ("waiting for the next chunk to tick on tick 202"). The ticket logic was not at fault (the ticket
is added the same tick). The wait is for a condition, so the large bound only matters when the server is slow.
