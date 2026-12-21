# 1.0 test night

The mod in your Minecraft is the one to test (installed 21:08). The server upload
folder `dist/server-bundle` has the same mod now. Tick each line or note what went wrong; any
line that fails, tell me which and what you saw.

## 1. A registrar village (new world)

New world, seed **9114216831550536996**. Spawn is near -32, 70, -80.

- [ ] At **-106, 73, 84** there is the registrar's office: oak and cobblestone, yellow and white
      awning over a counter window, a blue globe flag, a clock on the gable.
- [ ] The Town Map is in the counter window, and a villager in the registrar's outfit works there.
- [ ] Before the registrar reaches them, villagers sleep in any free bed (couch surfing).
- [ ] During the day the registrar walks round the village, tossing deeds to villagers.
- [ ] By the next day everyone has a bed of their own: no crowd standing over the beds at night.

## 2. The Town Map and the deed book

- [ ] Town Map: right-click opens it; the side panel, map button and names work as before.
- [ ] Away from any Town Map, **M** opens it.
- [ ] Empty book and quill in the Town Map's slot gives a deed book.
- [ ] Reading the book: kept by the registrar, villagers and beds count, who has which bed and
      workstation, who has no bed.
- [ ] Holding the book makes nearby deeded beds sparkle for a moment.
- [ ] Using the book on a villager or a bed does nothing special (it is read-only now).

## 3. Order in the village

- [ ] Breeding stops once every bed has an owner; add a bed and a baby can come.
- [ ] Break someone's bed: their deed ends, and the registrar finds them a free one later.
- [ ] A villager who can't reach a far bed gets led there by the registrar.

## 4. Losing the registrar

- [ ] Kill the registrar (or take away the Town Map): nearby players get a message.
- [ ] Beds stay with their owners for about a day.
- [ ] After that day the village goes back to the game's own rules.
- [ ] A new Town Map with an unemployed villager nearby makes a new registrar, and order returns.

## 5. Your existing worlds

- [ ] Your main world loads; names and areas you set before are still there.
- [ ] Placing a Town Map in an old village gives it a registrar who hands out deeds for the beds
      villagers already sleep in.
- [ ] Villages already explored don't change; offices only appear in new land.

## 6. Deaths and the witch doctor (new tonight)

Set up: a registrar village, a few villagers with deeds. Craft an **altar**: a candle on top, then
amethyst shard, soul sand, amethyst shard. Place it near an unemployed villager: they become the
**witch doctor** (green robe).

- [ ] A villager with a deed who falls to death leaves **disturbed earth** (or suspicious sand or
      gravel) where they died, and the chat says how they died. Brushing it gives their
      **keepsake**, which shows their trade (a book for a librarian, wheat for a farmer). Mining it
      drops the keepsake too.
- [ ] After the registrar has been by, the deed book's **Deaths** pages list them: cause, day, and
      what is left where.
- [ ] Raise the registrar to journeyman: he sells a **Map to <name>'s Remains** for 8 emeralds and a
      map, with an X. With nobody to find it is crossed out.
- [ ] Lay the keepsake and a **totem of undying** on the altar (use them on it; empty hand takes
      the last one back). They show on its top. With a witch doctor working there the altar
      smoulders; at dawn they walk out at the altar, alive, with their name, job, level and trades,
      and the registrar brings their deed if the bed is free. (One who never traded comes back
      jobless and takes a new workstation, as vanilla does.)
- [ ] Killed by a zombie (Easy): the zombie holds the keepsake in its off hand and drops it when
      killed. Left lying 5 minutes, it sinks into the ground as remains.
- [ ] Killed by a pillager in a raid: same, with the pillager.
- [ ] Drowned: remains at the bottom of the water. Burned in lava: nothing; the book says so.
- [ ] Turned into a zombie villager (Hard): cure them the normal way and they keep their deed. If
      they die as a zombie villager, the keepsake is **tainted** and the altar also needs a golden
      apple.
- [ ] Struck by lightning: the witch keeps; bring her within a few blocks of the altar (boat or
      minecart) and lay a totem on the altar. At dawn she is the villager again.
- [ ] The altar won't take a keepsake from the player who killed that villager; someone else can.
- [ ] Re-check from the first test night: in a **new** world the Town Map stays on its own village
      after beds are broken or placed, and with M in the middle of the village.

## 7. Multiplayer server

- [ ] Upload both jars from `dist/server-bundle` to the server's mods folder and restart.
- [ ] You can join; the Town Map and M work; names you change are kept after a restart.
- [ ] Repeat a couple of lines from 1-4 and 6 on the server.

## 8. The registrar finds her way (new tonight)

On your server village. She plans each walk all the way there before setting off, so watch a
long one: she should take the bridge rather than swim, and keep to your dirt paths where they go
her way.

- [ ] She crosses the river by the bridge, and climbs out on her own if she ends up in water.
- [ ] Walls of stacked trapdoors are walls to every villager; a single trapdoor is still stepped over.
- [ ] She doesn't stand stuck on a garden fence or in a corner for more than half a minute.
- [ ] By evening she has met everyone who can be walked to. Villagers sealed in (like the stone
      hut at 170, 64, 116) are skipped, not chased all day.
- [ ] With a second Town Map and registrar in a big village, the two share the rounds and
      nobody is left out.

## When it passes

I tag the commit as 1.0 and merge it into master.
