# Sorter teams (several Chest Sorters, one hall)

Auto-sort Chest Sorters that share the same input chest and the same area work **one storage hall together**, to speed
sorting up. Nothing is saved for it: membership is derived at runtime from the `AutoSorters` registry.

Why: user request, "Could we implement an easy way to use multiple chest sorter golems for the same area, just to speed it
up a bit?" Before this the plan was per golem and a second sorter on the same area was treated as a foreign hall (its chests
were not reordered, two plans would fight).

Code: `profession/chest_sorter/SorterTeam` (all team logic), `AutoSorters` (`Key`, `members`, `halls`, `keyOf`),
`ChestSorterLogic` (booking, claims), `Reorder` (`Foreign`, `findSource` skip). Tests: `SorterTeamTest`.

## Team and leader

- **Team** = registered Auto-sort sorters with the same `AutoSorters.Key`: dimension + input chest + both area corners (the
  plan anchor). A different input or area (even one block) is another hall, not a teammate.
- **Leader** = the member with the smallest UUID that is loaded (`SorterTeam:leaderOf`). Registry entries expire after
  `AutoSorters.EXPIRY` (100) ticks; an unloaded member is skipped at once, so the next member leads.
- **One plan object**: `AutoSorters:refresh` (every tick, before the golem's early returns) calls `SorterTeam:onRefresh`, which
  makes a helper's `GolemData.storage` *the leader's `StoragePlanData` instance* (shared reference). So `StoragePlan`
  sync / get / paint / unpaint / replan / preview / apply / set* / loadSlot, and `targets` and `Reorder`, opened or run on
  any member act on the leader's plan without any redirect code, and the revision/cache logic keeps working.
  Why a shared reference and not a copy-on-change: edits from a helper's menu land in the one plan at once, no sync step
  can lag or fight.
- **Fallback / handover**: each member saves the shared object with its own data, so its save always holds the current
  layout. When the leader is gone, the next member leads and keeps working on that object (or its own saved copy after a
  restart). If the old leader returns with an older save it leads again (smallest UUID) and its plan wins; accepted edge case.
- **Leaving**: a member whose key changes or vanishes (new area or input, Auto sort off, profession change, `forget`) gets a
  private copy of the plan (`SorterTeam:detach`, revision bumped) before anything else touches it, so the others keep the
  shared plan and it keeps the layout it had.

## Joining (easy setup)

- Assigning a Chest Sorter an **input chest another Auto-sort sorter already uses** (`AssignMode:click`, after the save) calls
  `SorterTeam:autoJoin`: it copies that hall's area and Auto sort settings (Stack vertically, Group similar, Remember
  items, Auto sort on), registers the golem at once and tells the player "Joined the storage hall of <golem name> (N golems)".
  Assigning a different area later leaves the team (anchor differs).
- Golem menu, Settings tab, Chest Sorter only, cell (3,6) **Join nearby hall** (`lead`): `SorterTeam:joinNearby` joins the nearest
  other Auto-sort hall whose input chest is within 16 blocks (`JOIN_RANGE`) of the golem, copying its input, area and
  settings (for a golem that already has other targets). Says so in chat when there is none.

## Splitting the work

- **Room booking is team-wide**: `ChestSorterLogic:takeWith` books the room of the target chests for what the golem
  carries *and for what every loaded teammate carries* (`SorterTeam:mates`), so two golems never take for the same last free
  slots. A carry stays booked until it is delivered or returned (it is simply read from the mates' carry slots each take:
  stateless, nothing to release or leak). Taking itself is atomic per tick, so the input needs no lock.
- **Reorder claims**: a source chest a member starts a reorder trip from is claimed for `CLAIM_TICKS` (200); other members
  skip claimed chests in `Reorder:findSource`. A member drops its claims when its next cycle starts.
- **Reorder.Foreign** ignores teammates (same `Key`): their input and area are the same hall. A different, overlapping hall is
  still foreign.
- **Unreachable-chest blocks** (`WalkWatch`) stay per golem; the area chunk tickets (`GolemChunkLoader:keepArea`) are
  per golem and refcounted per chunk, so releasing one member keeps the others' (test `releasingOneMembersTicketsKeepsTheOthers`).

## UI

- Storage plan bar info lore and the Status tab show "Team: N golems (leader: <name>)" (`SorterTeam:info`), only with 2+ members.
- A team is one hall for highlights and the hall browser: `AutoSorters:halls` keeps the leader's entry per team
  (`PlanHighlights`, `HallBrowser`), so outlines and labels are not doubled and the browser lists the hall once. Reorder and
  the registry itself still see every member (`AutoSorters:near`).
