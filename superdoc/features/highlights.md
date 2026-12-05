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
| `BLOCK` through walls | glowing glass cube, scale 1.002, glow colour override = the highlight's ARGB (glow outlines render through walls) |
| `BLOCK` not through walls | bright stained glass (nearest of the 16 dyes to the colour), scale 1.01, no glow: blocks hide it |
| `BOX` | 12 thin (0.06) block displays along the edges of the box over both corner blocks, same two looks |
| `DOT` | tiny (0.15) glowing cube, a path node |
| `TEXT` | `TextDisplay`, billboard centre, translucent background, full brightness |

## API (`highlight/Highlights`)

- `Highlight.block(pos, argb, throughWalls)`, `Highlight.box(a, b, argb, throughWalls)`, `Highlight.dot(pos, argb)`,
  `Highlight.text(pos, text, argb)`; value-equal highlights are the same client entities.
- `Highlights.set(player, channel, Collection<Highlight>)`: replaces a named channel (`"plan"`, `"debug"`, any other);
  empty clears it. `Highlights.clear(player, channel)`.
- `Highlights.flash(player, Collection<Highlight>, ticks)`: timed, in the `"flash"` channel; re-flashing renews it.
- `Highlights.registerSource(PlanHighlightSource)`: `List<Highlight> collect(ServerPlayer, HighlightSettings)`, called every
  10 ticks per player whose Show is not Off. The source decides what is in an area; the service keeps what is within
  `range` blocks and applies the player's through-walls setting. With no source registered the Show modes show nothing
  (the sorter's storage plan registers one).
- Pure helpers (tested): `diff(sent, wanted)`, `cap(all, maxEntities, from)`, `inRange`, `filterRange`.
- State for tests: `wanted(player)`, `sent(player)`, `sentEntityCount(player)`, `sync(player)`, `update(player)`.

Diff: every 10 ticks (`Highlights:tick`, server tick event) the union of all channels (expired dropped) is compared
with what was sent; only adds and removes are sent. Cap: 1024 entities per player (a box counts 12), the farthest
are dropped. State is dropped on disconnect, on server stop; on a dimension change or a respawn (new player object) it
is cleared, since the client lost the entities.
Range: spherical, distance to the NEAREST point of the highlighted blocks, so a big area counts when any part is in range.

## Settings (`highlight/HighlightSettings`)

One set per player, global for all halls and golems: `show` (`OFF` default / `CATEGORIES` / `STATUS`), `range`
(4..32 step 2, default 8), `throughWalls` (default true), `debug` (default false), `category` (int, -1 = all; the
dialog option list comes with the plan task). Stored as a persistent Fabric data attachment on the player, copied on
respawn (`HighlightSettings.ATTACHMENT`); the codec is lenient and snaps the range.

## Command and dialog (`highlight/HighlightCommand`)

`/coppergolem` (alias `/cg`, permission level 0) opens a vanilla dialog (`ServerPlayer#openDialog`), built from dialog
JSON: single option Show, number range Range 4-32 step 2, booleans Through walls and Debug mode, buttons Save / Cancel.
Initial values are the current settings.
Save is `dynamic/run_command` with the template `coppergolem set all $(show) range $(range) walls $(walls) debug $(debug)`;
the command runs as the player, so no custom payload or mixin is needed. By hand: `/coppergolem set show|range|walls|debug <value>`
(show: off/categories/status; booleans true/false/on/off; range is clamped and snapped).
Why run_command and not `dynamic/custom`: a command without signed arguments is sent as it is by the client (the
confirmation screen is for signable arguments); `MinecraftServer#handleCustomClickAction` has no player.

## Debug mode (`highlight/DebugHighlights`)

For every copper golem with a profession within 32 blocks, every 10 ticks, always through walls: path nodes from the
current index as dots (max 32), the block it heads to in white (`Interact:headingTo`, set by `Interact:approach`, else
the open container, else `WalkTo:current`), assigned targets in orange (blocks outlined, areas as boxes) and a text line
above the golem with `ProfessionStatus:doing`.

## Targets tab "Show"

`GolemMenu:show` keeps the walk (`WalkTo`) and also flashes the target to the clicking player for 10 s: gold block
outline or box edges, always through walls regardless of the settings.
