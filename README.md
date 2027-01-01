# The Block Games (Fabric, Minecraft 1.21.11)

A complete Hunger Games / Survival Games mode as a Fabric mod. Everything runs on the server, so
**only the server (or the singleplayer/LAN host) needs the mod**. Friends can join with plain
vanilla Minecraft 1.21.11.

## New in 2.0

**Five arenas, all at once.** Build one of each style (each in its own space; the mod refuses overlaps):
`/hg arena build <first|tenth|paradise|classic|clock> confirm`. With two or more built, every `/hg start`
opens a 20 s **vote** (`/hg vote <arena>`). Turn voting off with `/hg arena voting false` and pick one with
`/hg arena use <arena>`. `/hg arena` lists them; `/hg arena forget <arena>` drops one.

**The 75th Games: the clock arena.** A sand island with a golden horn in a round saltwater lake, twelve sand
spokes, a beach, then jungle (giant jungle trees with vines) rising to the rim. The lightning tree stands at
twelve o'clock. Once the grace period ends the clock starts: every 30 s it strikes the next hour, and that
hour's wedge gets its horror for 20 s: lightning, blood rain, poison fog, monkey mutts, jabberjays or a giant
wave. Set off any of them with `/event lightning|bloodrain|fog|monkeys|jabberjays|wave`.

**The reaping.** Before each match the tributes' names are drawn one by one, each with their training score.
Off with `/hg set reaping false`.

**Training scores.** Between matches, `/hg train` puts 6 dummies around you (near, middle and far). Hit them
all, as fast as you can, with fists, a sword or a bow. You get a score from 1 to 12, shown at the reaping.
Tributes scoring 9 or more get sponsor gifts 1 point cheaper. Anyone who doesn't train gets 3 to 7 from the Gamemakers.

**Stats and leaderboard.** Wins, kills, deaths, games and best place are saved across matches:
`/hg stats [player]`, `/hg top [wins|kills|games]`.

**The victor's crown.** Winners get a shining golden Victor's Crown (theirs to keep) and fireworks.

**The 50th Games, two more horrors.** Touch the flowering hedge and a ladybug swarm pours out. Burn a path with
flint and steel (it grows back after the match). The porcupine mutt is tough and its quills are poison (`/event porcupine`).

**The Capitol hub.** `/hg lobby build confirm` builds the Capitol around you (500 blocks across, in its own
space away from the arenas; it takes a few minutes): the City Circle plaza with a fountain and the clickable signs (Join, Leave, Train,
Stats and one per kit), the President's mansion with a gold dome and a giant screen, the parade avenue with its
red carpet up to the glass Training Center, gardens, six bright skyscrapers, a whole city of flats, round glass towers, shops with stripy awnings and stepped pyramids, and red-and-gold Capitol banners
everywhere. Players return there after each match, and new arrivals between matches land there too.
`/hg lobby tp` takes you there.

**Edit the loot.** `config/hungergames-loot.json` (created on first launch) lists every chest item per tier:
item id, min and max count, and weight. Edit it and run `/hg reload`.

**Renamed** to The Block Games, with the logo as the mod's icon. `/bg` works as well as `/hg`.

**The Dome.** `/hg arena build dome confirm` builds an original arena under a giant glass dome, sized by
`/hg radius`. Eight areas surround a meadow with a glass-and-gold cornucopia: forest, cherry grove, desert,
badlands mesas, snowy mountains, swamp, jungle and ruins. A river runs in a ring through all of them with a
bridge in each area. Each area has a lake, a landmark with good loot (watchtower, pavilion, pyramid, canyon fort,
ice fortress, stilt hut, temple, ruined castle) and a hidden bunker under a trapdoor. Hidden pressure plates set
off traps (arrows, fire, cobwebs, an alarm, a blast). Every 90 seconds (`/hg set storms <s>`) a storm hits one
area: sandstorm, toxic fog, blizzard, tracker jackers, monkeys, rockslide, wolves or peacekeepers. Set them off
with `/event sandstorm`, `toxicfog`, `blizzard`, `grovejackers`, `junglemutts`, `rockslide`, `forestwolves`
or `peacekeepers`. Spectators can go to the gallery under the dome's crown with `/hg watch`.

**Big events.** `/hg eventpreset` sets everything up for 24 players on an 850-block Dome: Quarter Quell with
12 districts of 2, 12 cornucopia chests, 320 chests across the map, a longer match and a slower border. Then
build with `/hg arena build dome confirm`. Build it well before the event: a map that size takes a while.

**Launch lifts.** At the start of each match every tribute stands in a lit glass tube under their pedestal and
rises up into the arena; the tube opens and the countdown begins. Turn them off with `/hg set lifts false`, or
change the ride time with `/hg set liftSeconds 6`.

**Pictures.** Put a PNG or JPG in `config/hungergames/pictures`, look at a wall and run
`/hg picture <name> <width> <height>` (in blocks). The mod turns it into map art in glowing frames, so everyone
sees it without any mods. `/hg picture list` shows what's in the folder.

## Small or free servers

Turn on low-lag mode with `/hg set lite true`. Arenas and the Capitol then build more slowly but without freezing
the server, and no more than 6 mutts are alive at once. A smaller arena also helps: `/hg set radius 80` before
`/hg arena build`.

## Build it

You need **Java 21** (e.g. from adoptium.net).

```
cd hungergames
./gradlew build          # Windows: gradlew.bat build
```

The first build downloads Gradle, Minecraft and Fabric (a few minutes). The mod ends up in
`build/libs/theblockgames-2.0.0.jar` (ignore the `-sources` jar).

To test straight from the project: `./gradlew runClient` (or `runServer`).

## Install it

1. Install Fabric Loader for 1.21.11 (fabricmc.net/use) on your server or client.
2. Put `theblockgames-2.0.0.jar` **and** Fabric API (1.21.11) in the `mods` folder.

## Play

1. Stand where you want the cornucopia and run `/hg setcenter` (optional; otherwise `/hg start` uses your position).
2. Players type `/hg join` and pick a kit with `/hg kit <name>` (`/hg kits` lists them).
   If nobody joins, everyone online who isn't spectating plays.
3. An operator runs `/hg start`.

### Two arenas to build (optional, recommended)

| Arena | Build command | What it is |
|---|---|---|
| **Paradise** | `/hg arena build paradise confirm` | The 50th Games: a deadly flower meadow, volcano, poisoned water, mutts, the sabotage tank, a pavilion cornucopia |
| **First** | `/hg arena build first confirm` | The 1st Games: the old Capitol Arena stadium. A bare field with the supplies in the middle, concrete stands, four locked gates. Nowhere to hide |
| **Tenth** | `/hg arena build tenth confirm` | The 10th Games: the same stadium after the bombing. Craters, rubble and collapsed stands, plus tunnels under the field that some craters break into. Rainbow snakes are released at 6:00 |
| **Classic** | `/hg arena build classic confirm` | The 74th Games: an open field with a big golden horn cornucopia, dense rolling forest (oak, birch, spruce), a lake with a stream, and a pond |

Only one arena is used at a time: the last one you built. The paradise arena is the 50th Games. In the classic arena, the force field still throws
things back, but there's no poison, mutts, volcano or tank.

### The stadium arenas (1st and 10th Games)

Tip: the stadium fills most of the arena radius, so `/hg radius 80` before building gives a tighter fight.

- The field in the middle is where the supplies are. The stands rise up around it in tiers, and you can climb them for height.
- Gates on all four sides lead out through the stands, but the far end of each is locked with iron bars.
- **10th only:** the bombing left craters across the field. The ones over the tunnel ring drop you into a network of dark,
  lantern-lit tunnels under the field, with 8 supply chests hidden along them.
- **10th only:** at 6:00 (`/hg set snakesAtSeconds <s>`, or `/event snakes`) rainbow snakes are released: a nest in
  the middle of the field, plus some heading for tributes. Their bite poisons you.

### The poisoned-paradise arena

Inspired by the 50th Games arena in the new film: it looks like paradise, and almost everything in it is deadly.

1. Make a **new world** (ideally a superflat or plains world) and stand where you want the centre.
2. Run `/hg arena build confirm`. It **permanently reshapes** everything within the arena radius
   (default 120, change with `/hg radius <n>` first). It builds over a few seconds.
3. From then on, `/hg start` always uses this arena. Build it once, play as many matches as you like.

What's in it:
- A flat plaza in a huge flower meadow. In the middle is the **cornucopia**: a round pavilion on a white terrace, with copper columns and a golden glass dome. Its 4 best chests are inside
- A **snow-capped mountain** to the north that is really a **volcano**, with a lava crater
- Colourful **woods** of cherry, birch and flowering azalea to the east
- A winding **stream** and lily-pad **pools** to the south
- A ring of flowering **hedge**, then **jagged rocks**, then a **sheer drop**. The force field sits over the drop.

And the hazards (`/hg arena hazards false` turns them off):
- All the water is **poisoned**. So are **alliums** and **lilies of the valley** if you stand in them.
- **Stinging butterflies** (vexes) and **golden squirrels** (silverfish) attack some tributes in waves, from 2:00 and then about every 2 minutes.
- At 7:00 the **volcano erupts** for 30 s, setting anyone on the mountain on fire.
- The **force field throws things back**: arrows, ender pearls and thrown items bounce off the border.

#### The sabotage

Somewhere beneath the woods (east of the cornucopia) is the arena's **water tank**. At the start of
each match a rumour points tributes towards the woods. Look for a **trapdoor hidden in the grass
among the trees**: a ladder leads down to a lit chamber with a big glass tank and a **TNT fuse**.

Light the fuse with **flint and steel** (or a fire charge) during the match and:
- the tank explodes, the glass shatters and the chamber floods with poisoned water. Climb fast!
- **the arena glitches for 60 s**: all mutts vanish, the volcano dies down, the border stops shrinking,
  the sky flickers between day and night, the force field flashes red and lightning crackles across the meadow
- then **a backup generator outside the arena kicks in** and everything comes back online

It works once per match, only for living tributes, and not during the deathmatch. Survival players
can't dig into the chamber or start fires inside it. Flint and steel turns up in chests, the hunter
kit, and as a 2-point sponsor gift (`flint`). Glitch length is `sabotageGlitchSeconds` in the config.
The tank is rebuilt automatically when the match ends.

`/hg arena` shows the arena's location. `/hg arena forget` goes back to using normal terrain.

### What happens

| Time (default) | Event |
| --- | --- |
| 0:00 | Tributes frozen on pedestals in a ring around the cornucopia, 10 s countdown |
| Start | Grace period, 30 s, no PvP |
| 5:00 | Every chest is refilled |
| 7:00 | Feast warning with coordinates |
| 8:00 | The feast: a ring of top-tier chests at the cornucopia |
| 10:00 | World border shrinks from 240 to 60 over 5 minutes |
| 15:00, or 3 tributes left | Deathmatch: survivors teleported to the centre, glowing, border 40 → 10 |
| Last one standing | Victor announced; after 10 s the arena is restored |

- **Cannon** sounds for everyone on every death, and the sidebar shows living tributes and their kills.
- Dead tributes become spectators instead of seeing a death screen; their items drop where they fell.
- **Sponsors:** spectators start with 3 points and earn 1 every 30 s.
  `/hg gifts` lists gifts, `/hg sponsor <tribute> <gift>` sends one.
- The action bar shows the next event, tributes alive, border size and (for spectators) sponsor points.
- When the match ends or is stopped, every block the mod placed is removed, dropped items in the arena
  are cleared, the world border goes back to how it was, and everyone returns to survival.

### Commands

| Command | Who | |
| --- | --- | --- |
| `/hg join` / `/hg leave` | everyone | Enter/leave the lobby |
| `/hg kits`, `/hg kit <name>` | everyone | archer, warrior, scout, medic, hunter, builder |
| `/hg gifts`, `/hg points`, `/hg sponsor <tribute> <gift>` | spectators | Sponsor a tribute |
| `/hg status` | everyone | Match info |
| `/hg start`, `/hg stop` | ops | Start / end a match |
| `/hg setcenter`, `/hg radius <n>` | ops | Arena centre and size |
| `/hg reload` | ops | Reload the config file |
| `/hg arena build <paradise or classic> confirm` | ops | Build an arena around you |
| `/hg settings`, `/hg set <setting> <value>` | ops | See and change settings in game |
| `/hg district <n>` | everyone | Pick your district for a Quarter Quell |
| `/hg arena hazards <true/false>`, `/hg arena forget` | ops | Arena hazards on/off; stop using the arena |
| `/hg arena cornucopia` | ops | Rebuild just the cornucopia (swaps an old horn for the pavilion) |
| `/event <name>` | ops | Set off an event now: volcano, butterflies, squirrels, feast, refill, border, deathmatch, glitch, endgrace, fallen |

## The Launch Complex

Under the Dome there can be a permanent launch complex: 24 launch rooms in a ring, one under each pedestal slot, joined by a circular corridor. Build it once with `/hg launchroom build` (after the Dome is built). Anyone can visit it any time outside their own match with `/hg launchroom`, or `/hg launchroom <1-24>` for one room. That's handy for filming a pre-game show.

Each room has white walls, a lit ceiling, a mirror, a wardrobe, a bench, a red carpet to the glass launch tube, a name plate and a stylist. In a match, each tribute starts in their own room. The stylist hands them the arena jacket: the same for everyone, or in their district's colour in a Quarter Quell, and with no armour value. Their name goes on the door, and a countdown runs. When time's up, they're in the tube, the glass slides shut and the lift rises to their pedestal. Tributes can't dig into the complex from the arena.

Settings: `/hg set rooms true/false`, `/hg set roomtime 30` (seconds). Rooms need lifts on and at most 24 tributes.

## People of the Capitol

The Capitol hub fills with NPCs that vanilla players can see without any mods. They're mannequins with player skins:

- **Peacekeepers** in white armour stand guard at the mansion, the Training Center, along the parade avenue, round the City Circle and at the city gates. They follow you with their eyes.
- **Cheering crowds** line the parade avenue waving banners, bobbing and setting off fireworks when someone walks past.
- **Citizens** in loud Capitol fashion stroll round the City Circle, up and down the avenue and along the ring boulevard.
- **The President** stands on the mansion porch, watches the plaza, gives a speech every few minutes and talks when clicked. Rename him with `/hg president name <name>`, and speak through him with `/hg president say <speech>`.
- **The Escort, the Mentor and the Stylist** talk when you right-click them. The Stylist dresses you in a random Capitol outfit.
- **Shops:** the **Outfitter** picks your kit, **Capitol Treats** hands out free snacks and fireworks, and the **Sponsor Office** lets spectators send gifts during a match.

They move in by themselves when the Capitol is built, or on the first start after updating. Commands for operators: `/hg npcs` (place them again) and `/hg npcs remove`. Settings: `/hg set crowd 48`, `/hg set walkers 18` (low-lag mode halves both).

## Hazards in every arena

Mutts are hostile mobs, so they can't exist on Peaceful. If your world is on Peaceful, the mod switches it to
Easy for the match and back afterwards. Mutts also keep hunting the nearest tribute now instead of wandering off.

| Arena | Hazards (times after the start, all changeable with `/hg set`) |
|---|---|
| 1st | Capitol hounds come in through the gates (3:20, then every 3:20) |
| 10th | Rebel bombs (2:30, then every 2:30): flames mark each spot a few seconds before it explodes. Rainbow snakes at 6:00 (their bite poisons) |
| 50th (paradise) | Stinging butterflies, golden squirrels and candy-pink birds take turns (from 2:00). The volcano erupts at 7:00. Poisoned water and flowers. The sabotage tank |
| 74th (classic) | Tracker jacker swarms (2:30, then every 3:00): their stings poison and blind you, so run for water. A wall of fire sweeps the forest at 5:30. Wolf mutts hunt the survivors in the deathmatch |
| all | The force field throws back anything thrown at it |

Nothing happens during the grace period. Set off any of them yourself with `/event`: birds, trackerjackers,
firewall, hounds, bombs, snakes, volcano, butterflies, squirrels, glitch...

## What the arenas look like now

- **74th forest:** towering 30-block spruces, big branching oaks (some with tracker jacker nests hanging
  under a branch), wide dark oaks, fallen mossy logs, large ferns, moss and podzol under the trees.
- **50th woods and meadow:** big blossoming cherry trees, tall birches, a few lone cherries out in the meadow,
  and rose bushes, lilacs and peonies among the flowers.
- **Stadiums (1st and 10th):** floodlight towers, red and gold Capitol flags along the wall, a glass-fronted VIP box,
  a giant screen, stone arches over the gates and lamp posts outside. The 1st has white field markings. In the 10th,
  towers have toppled, flags are burnt, the VIP glass and the screen are smashed.

Rebuild an arena to get the new look: `/hg arena build <first|tenth|paradise|classic> confirm` (in a fresh world).

## Extras

- **Exploding pedestals:** step off your pedestal before the countdown ends and it explodes. Jumping on the spot is fine.
  `/hg set mines false` turns it off (you're frozen in place instead).
- **Quarter Quell:** `/hg set quell true`. Tributes are paired into districts of two, with coloured names and a `[D#]` tag.
  Partners start side by side, can't hurt each other, and win together. Pick a district with `/hg district <n>`
  before the match (if there's room). You need at least 3 players so there are 2 districts.
- **The fallen:** every 5 minutes (`/hg set fallen <seconds>`, 0 = off) the sky goes dark and a short tune plays.
  Then the names of everyone who died since the last showing are written in glowing particles in the sky.
  `/event fallen` shows them right away.
- **Parachute gifts:** sponsor gifts float down on a silver parachute near the tribute. Anyone can grab them!
- **Chests at the cornucopia** now sit on the cornucopia's floor (they used to end up on the roof) and face outwards.

## Configure it

Change any setting in game: `/hg settings` lists them all, `/hg set <setting> <value>` changes one
(e.g. `/hg set grace 30`, `/hg set quell true`). Short names: grace, countdown, radius, minplayers,
quell, mines, chests, cornucopia, hazards, fallen. You can still edit the file too:


`config/hungergames.json` is created on first launch. Every timing, the arena size, chest counts,
deathmatch trigger, sponsor points and `minPlayers` live there. Set `minPlayers` to `1` to try a
match alone (a solo match runs until `/hg stop`). Edit, then `/hg reload`.

Loot tables are in `src/main/java/com/hungergames/LootTables.java`, kits in `Kits.java`, and
sponsor gifts in `Sponsors.java`. Each is a short list of `item, count, weight` entries.

## Notes

- Large arenas generate chunks when the match starts, so expect a short pause with a big radius.
- The arena is the real world: players can break and place blocks. Only the mod's own blocks are restored.
- Written against Mojang's official names for 1.21.11. If a build error points at a Minecraft
  method, it's almost always a renamed method; the error line tells you which.
