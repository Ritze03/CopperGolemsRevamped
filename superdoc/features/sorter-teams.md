# Sorter teams (leader and supporters, one hall)

A Chest Sorter in the **Supporter** role helps the **Leader** that uses the same input chest: it works the leader's hall with
the leader's plan and settings, so the hall sorts faster. A leader is an ordinary Chest Sorter with its own targets,
settings and plan; leaders never merge.

Why: user request, "Could we implement an easy way to use multiple chest sorter golems for the same area, just to speed it
up a bit?" Then, after the first design (same input and area form a team, smallest UUID leads): "The settings should be kept
in sync. In the settings, add a toggle to switch between leader/supporter (leader by default). This setting should
essentially disable all of the other settings for it and take it from the leader." And: "But connecting them using the same
input chest is good, so that should be the only target set-able". The UUID election is gone because it let a newcomer with a
smaller UUID replace the hall's plan.

Code: `profession/chest_sorter/SorterTeam` (all team logic), `AutoSorters` (registry with `team`, `leaderUsing`, `members`,
`halls`), `core/SorterRole`, `GolemData:role` / `GolemData:leader`, `ChestSorterLogic` (idle, booking, claims), `Reorder`
(`Foreign`, `findSource` skip). Tests: `SorterTeamTest`.

## Role and binding

- `GolemData.role` (`leader` default) and `GolemData.leader` (the bound leader's UUID) are saved in the sorter sub-codec
  (`sorter_role`, `sorter_leader`, lenient and written only for non-default values: missing or garbage = leader, no leader). The team itself is derived at runtime.
- Settings tab, Chest Sorter only, cell (3,6) **Role** (`lead`, glint for Supporter; `GolemMenu:toggleRole`,
  `SorterTeam:toggleRole`).
- **Nametag**: a supporter shows "Chest Sorter (S)", a leader "Chest Sorter" (`GolemService:updateName`, reached through
  `GolemService:syncName` from `AutoSorters:refresh`, so on toggle, on load and for golems saved before this). A name the player
  gave (name tag) is never replaced (the `autoName` rule). Why: user request, "The nametag of the golem should show "Chest
  Sorter (S)" for the supporters. For the Leader, just keep "Chest Sorter"".
- **Binding is only by the input chest.** A supporter's leader is the registered Auto-sort leader (same dimension) whose input
  chest is the supporter's input chest; with several, the one with the most supporters, ties the smallest UUID
  (`AutoSorters:leaderUsing`). Re-evaluated every tick (`AutoSorters:refresh` -> `SorterTeam:bind`), so assigning another
  input re-binds, and an input no leader uses unbinds.
- **Unbound supporter**: not registered (it is no hall), does nothing, status "Supporter: set the input chest of a leader".
  Switching a leader to Supporter whose input is not a leader's gives exactly that. A supporter also idles
  ("waiting for its plan") while the leader has no plan yet, so it never sorts by chest contents.
- **Leaders switch silently**: because binding follows the input chest, a supporter moves to another leader (or unbinds) as soon as
  the leader using its input changes, with no chat message; the Status tab and the team line show the current leader.
- A **leader** assigned an input another leader uses stays independent; the chat says "This input feeds <name>'s hall. Switch
  this golem to Supporter to help it." (`SorterTeam:afterInputAssigned`, called from `AssignMode:click`). A supporter assigned
  such an input is bound at once (chat "Supporting <name> (N golems)").

## Mirroring (live, every tick)

While bound and the leader is loaded, the supporter copies the leader's **area** (`area_a`, `area_b`), Auto sort, Stack
vertically, Group similar, Remember items and Keep layout (take and store), and its `GolemData.storage` *is the leader's
`StoragePlanData` object* (shared reference). So paint, re-plan, preview/apply, slots, `targets` and `Reorder` through either
golem act on the one plan. Each member's save serializes the shared object, so its own save always holds a current copy.
Not mirrored: the input chest (the supporter's own, it is the binding), `seenItems` (remembered items), Follow, Freeze.
Switching to Supporter throws away the golem's own plan and layout slots (the leader's are used).

- **Hidden in the UI**: on a supporter the Settings tab shows only Role (plus the generic Follow and Freeze): the cells for Keep
  layout x2, Remember items, Clear remembered items, Group similar, Stack vertically and Auto sort are filler (`GolemViews:settings`).
  Targets tab: only the input's Assign/Show/Clear show; the area column is empty. The server-side guards stay as a safety net
  (the toggles ignore calls, `AssignMode:arm` and `GolemMenu:clear` refuse the area with a hint). The Storage plan button stays: it
  is the way to view and edit the leader's plan. Its "Auto sort is off" cell still hints "Set by the leader".
  Why: user request, "When a golem is set as a supporter, it should hide all of the sorter settings for it and the assign area
  button." (Before, the cells were greyed out with a hint.)
- **Picking a supporter's input** shows the nearest leader inputs, see [assign-mode.md](assign-mode.md) "Leader input hint".
- **Plan edits** (paint, unpaint, re-plan, settings, apply, slots) opened on a supporter act on the leader's plan, but only
  while the supporter is bound and the leader loaded (`SorterTeam:canEdit`); otherwise "Leader not loaded". A supporter never
  runs `StoragePlan:sync` (`ChestSorterLogic:destinations`), so it never resets or re-plans a shared object.
- `StoragePlan:syncInner` copies on write when the anchor differs, so no golem ever clears a shared plan object in place.
  `StoragePlan:Preview` remembers its source object and `apply` refuses another one.

## When the leader goes away

- An **idle supporter** (unbound, or the leader has no plan yet) first takes what it carries back to its input chest (nothing is
  lost; what the input cannot take stays in the carry) and releases the chunk tickets of its old area.

- **Leader not loaded** (registered but its entity absent, or expired while `GolemData.leader` is still set): the supporter
  keeps working with the last mirrored settings and area and a private copy of the plan (read-only, edits refused), status
  "Supporting <name> (leader not loaded)".
- **Leader vanished** (killed, removed): the registry entry expires after 100 ticks and the entity is not found; after
  `SorterTeam.ABSENT_TICKS` (6000, 5 minutes) of that the supporter clears `GolemData.leader` and is unbound (private copy kept).
  `AutoSorters:halls` prefers a loaded leader's entry, then a loaded supporter's, so highlights stay while the leader is unloaded.
- **Leader gone for good** (changed profession, switched to Supporter, assigned another input): the leader's entity is loaded
  but no longer a leader using the input, so the supporter is unbound and idles with its private copy, status "Supporter: set
  the input chest of a leader". It does not turn into a leader by itself.
- A leader's profession change (`GolemService:changeProfession`) calls `SorterTeam:leave` first: the leader gets a private copy
  before its plan is cleared, so its supporters keep the plan. The same for a supporter's change (the leader's is untouched).
- **Role chat**: leader to supporter says its own plan, painted chests and layout slots are replaced by the leader's; supporter
  to leader warns that the golem now has its own plan on the same area (give it a different area, or both leave each other's
  chests alone). The storage menu's "Auto sort is off" cell on a supporter shows the leader hint instead of "Click to turn on".
- **Supporter back to Leader**: `SorterTeam:leave` gives it a private copy of the plan, settings and area and it is an
  independent hall. Its area overlaps the old leader's; `Reorder.Foreign` keeps the two halls apart (neither reorders the
  other's chests).

## Splitting the work

- **Room booking is team-wide**: `ChestSorterLogic:takeWith` books the room for the golem's own carry *and* the carry of every
  loaded teammate (`SorterTeam:mates`: the leader and the other supporters), so two golems never take for the same free slots.
  A carry stays booked until delivered or returned; it is read from the carry slots each take (stateless). A mate that is
  frozen, paused after an error (`GolemTicker:coolingDown`) or returning items (`Mode.BACK`) books nothing, so a stuck golem
  cannot hold room forever. Taking from the input is atomic per tick, so it needs no lock.
- **Reorder claims**: a source chest a member starts a reorder trip from is claimed for `CLAIM_TICKS` (200); the others skip
  claimed chests in `Reorder:findSource`. A member drops its claims when its next cycle starts.
- **Sort claims**: a chest a member walks to for content sorting (chest-sorter.md, "Sorting chest contents") is claimed the same way, so members never sort one chest at once.
- **Reorder.Foreign** ignores teammates (same team id); any other hall's input and area stays foreign.
- Unreachable-chest blocks (`WalkWatch`) stay per golem; area chunk tickets (`GolemChunkLoader:keepArea`) are per golem and
  refcounted per chunk, so releasing one member keeps the others'.

## UI and registry

- "Team: N golems (leader: <name>)" (loaded members only) in the storage plan bar info and as an icon on the Status tab.
- A team is one hall for highlights and the browser: `AutoSorters:halls` keeps the leader's entry per team (else the smallest
  UUID), so outlines and labels are not doubled. `AutoSorters:near` still lists every member (Reorder, tests).
- Registry entries carry `team` = the leader's UUID (a leader's own UUID for itself).
