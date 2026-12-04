# Collector profession

Collects the items of every inventory in an assigned area into one output chest: an inverted [Distributor](distributor.md).
Id `coppergolemsrevamped:collector`. Code: `profession/collector/CollectorProfession:init` (declaration),
`profession/collector/CollectorLogic:tick` (loop).

Why (user request): "Also add a 'Collector' profession, which is just an inverted distributor. It should collect from an
area of chests and put it into a single chest."

The details below (assign layout, speed, retry times, icon item, status texts) are the lead's defaults, chosen where the
request is silent; the user can change them.

## Declaration

- Assigns: `targets` (`Kind.AREA`, max 16x16, Y is the span of the two corners, scanned at most 32 high: the Distributor's
  limits) and `output` (`Kind.CHEST`).
- Slots: group `carry`, 9 slots, no filter group: the Transporter's carry layout (`TransporterProfession:CARRY_SLOTS`). Same
  speed (1.0) and [transfer budget](../architecture/transfer-limit.md) as the Transporter.
- Icon: `profession_collector` in `menu/GolemIcon`, base item `hopper_minecart`. No custom texture and no
  `assets/minecraft/items/hopper_minecart.json` override, so the picker shows the plain vanilla item (the same approach as the
  Distributor's `dropper`). `hopper` was not used because the Cleaner already has it.
- Status (`CollectorLogic:status`, hooked in `profession/ProfessionStatus`): "Collecting from N inventories", "Nothing to
  collect", "Output chest is full", "Delivering to the output chest", "Output chest is full: holding the items", "No output
  chest set". The help text is on the declaration.

## Targets

`DistributorLogic:scanArea` (shared; the Distributor's `rescan` calls it too), every 100 ticks and right after a target failed:
every `Container` block entity in the area except machines (`DistributorLogic:isMachine`) and the output chest with its other
half. A double chest counts once. The order is nearest-first from the golem (`DistributorLogic:nearestFirst`).

## Loop

Phases (`CollectorLogic.Phase`): COLLECT <-> DELIVER.

1. COLLECT: the golem picks the nearest inventory that has something it may take now and walks there. "May take" per slot
   (`CollectorLogic:wanted`): `TransporterLogic:takeable` (Keep layout Take leaves 1 per slot), at most what the output chest
   can still hold and what the carry can still hold. The output room is simulated on a copy of the output chest with the carry
   already inserted (`simulate`, Keep layout Store respected: merge into existing stacks only), and reserved slot by slot
   while taking, so the golem never carries what it cannot deliver. Why: a full output would otherwise strand items in the
   golem.
2. When no inventory qualifies (carry full, nothing more fits the output, or every inventory is empty) and the carry is not
   empty, DELIVER: walk to the output and insert with `TransferBudget.insert(..., keepLayoutStore)`. A budget cut stays and
   goes on next window. If the output is full the golem holds the items, shows the status and retries every 40 ticks; nothing
   is dropped. With an empty carry it shows "Output chest is full" (inventories still hold items) or "Nothing to collect" and
   retries every 40 ticks.
3. After a restart a golem that already carries something delivers it first (`State.fresh`).

Unloaded, gone or unreachable inventories (200 ticks without progress, then skipped for 600) are passed over and a rescan is
forced, as in the Distributor. A budget-cut take stays at the inventory (it is still the nearest) and resumes next window.

Tests: `CollectorTest` (see [testing.md](../architecture/testing.md)).
