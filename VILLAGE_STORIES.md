# Town Map: user stories (draft)

Draft from 2026-12-20. The goals are the user's; the mechanics are proposals.
Built on 2026-12-20: A1, B1, B2, B4, C1, C2, then the deed book and registrar (E1-E5),
then the registrar's rounds and the bed limit (F1-F6), then registrar villages (G1-G3).
The deed book was made read-only the same day, which takes back B1, B2, C1 and C2 for now.
Then first versions of D1-D11 (deaths, remains, the registrar's map, the witch doctor). The rest is
not built.

## The rule

The screen shows you things. Changing the village takes an item, made at the block and used in the
world. No button moves, rehomes or revives a villager.

## The loop

1. Pick a villager in the block's window (the side panel, as today).
2. Put an item in the block's slot. The result slot gives an item tied to that villager.
3. Carry it into the world and use it.

| Put in | You get | Use it |
|---|---|---|
| Book and quill | A blank **deed book** | Read it: the registrar's record (read-only) |
| Compass | That villager's **compass** | Hold it: the needle follows them |

## Stories

### A. Find the ones in trouble

- **A1** I can tell which villagers have no bed, so I know who needs one.
  - Done when: homeless villagers come first in the villagers tab and look different without any text.
- **A2** I can tell which villagers are stuck, so I can dig them out.
  - Done when: a villager who keeps failing to reach their bed or job is marked the same way.
- **A3** I can walk straight to a villager.
  - Done when: their compass points at them as they move, and spins if they are dead or far away.
- **A4** The village can warn me while I am doing something else.
  - Done when: a comparator on the block gives a signal that grows with the number of homeless villagers.

### B. Decide who lives and works where

- **B1** I can give a villager a certain bed.
  - Done when: using the book with their name on a bed makes them walk there and sleep in it, and nobody else claims it.
- **B2** I can give a villager a certain workstation, under the same rules.
- **B3** I can move a villager to another area or village.
  - Done when: a deed for a bed beyond walking range makes it theirs once I bring them near it.
- **B4** I can undo it.
  - Done when: breaking the bed or workstation ends the claim.

### C. Stop the village growing at random

- **C1** I can stop new babies without breaking beds.
  - Done when: a deed book with **no name** on a bed reserves it. Villagers only
    breed when they can claim an empty bed, so a village with every spare bed reserved stops growing.
- **C2** I can let it grow again by releasing the reserved bed.

### D. Death matters, but is not always final

The registrar doesn't bury anyone: he keeps the record. How a villager died decides what is left of
them and where, and each cause is its own small puzzle built on what the game already does. A
witch doctor can bring them back. First versions built 2026-12-20; not yet: the dead greyed out in
the Town Map's list and on its map (D1), and a witch doctor's house in villages (D11).

**The record**

- **D1** I find out who died, how, where and when.
  - Done when: on his rounds the registrar notices the death and writes it down. The deed book shows
    it, the dead stay in the Town Map's list greyed out, with a spot on the map.
  - Only villagers with a deed get a record. Without a registrar nobody writes one, and a death
    with no record is final.
- **D2** The registrar can point me to them.
  - Done when: the registrar sells a map to a villager's remains, unlocked at journeyman, for an
    empty map and emeralds. Like the cartographer's explorer maps the offer is fixed and the map is
    drawn when bought: named for the dead ("Map to Ann's Remains"), with an X.
  - One death per map, the oldest not yet recovered first. With none open the offer is crossed
    out, as a sold-out trade is, and comes back with the next death.

**What each cause leaves**

- **D3** Fell, suffocated, starved, hit by an arrow and the like: their **remains**, a block where
  they died, brushed like suspicious sand to give their **keepsake**. On sand or gravel it is
  suspicious sand or gravel; elsewhere it is a new block, disturbed earth, made the same way.
  - The vanilla rules for suspicious blocks apply: mined instead of brushed, blown up, or left
    with nothing under it so it falls, the keepsake is lost. Remains last until then, as the
    suspicious sand in trail ruins does.
  - The map's X is the spot.
- **D4** Drowned: the remains settle into the bottom as suspicious sand or gravel. The X marks the
  stretch of water; finding it means diving and searching.
- **D5** Killed by a zombie: the zombie that did it takes the keepsake in hand and, holding it,
  never despawns. (Vanilla zombies pick things up only sometimes; this one always does.)
  - On Hard a zombie always turns the villager instead (D6), and on Normal half the time, so D5
    is mostly an Easy and Normal story.
  - When it dies the keepsake drops, as anything a mob picked up does. From there it is an item:
    5 minutes on the ground, destroyed by lava, fire and cactus, so where I kill it matters.
  - If nobody picks it up in time, it sinks into the ground as remains where it lay, and the
    registrar's map points there instead. The X starts where the villager died; the zombie may
    have wandered.
- **D6** Turned into a zombie villager: not dead. I cure them the vanilla way and they keep their
  deed and their record is closed. If they die as a zombie villager they leave remains as in D3,
  with a **tainted** keepsake that looks it.
- **D7** Killed in a raid: the raider who did it carries the keepsake, as the zombie does (D5).
  Win the raid and it drops with that raider; if the raid is lost the raider stays around the
  village with it. (Changed from the outpost chest: raiders don't come from an outpost, which can
  be thousands of blocks away.)
- **D8** Burned in lava: nothing is left. The record says so and the registrar sells no map.
- **D9** Struck by lightning: vanilla makes them a witch, and vanilla already keeps that witch
  from despawning. The record says so and the X marks where. To bring them back I get that witch
  to the witch doctor's altar: a witch won't take a lead, so it means a boat or a minecart, the way
  players already move villagers, while she throws potions at me.
- **D10** Killed by a player: remains as in D3, and the record names the player, so everyone can
  read it. The witch doctor won't revive them for that player; someone else must.

**The witch doctor**

- **D11** A new villager with a new workstation: a small altar of things like soul sand, candles and
  an amethyst shard. Every vanilla block that would fit already has a job. An unemployed villager
  takes the altar as they take any workstation. Later, a witch doctor's house could generate in
  swamp villages or beside witch huts.
  - The keepsake and a totem of undying are laid on the altar, where they show, like books in a
    chiseled bookshelf; a tainted keepsake also takes a golden apple, the cure's own ingredient.
    With a witch doctor working the altar the ritual takes a night. At dawn the villager walks
    out at the altar with the same name, job, level and trades.
  - The witch from D9, brought to the altar, is turned back the same night for a totem alone.
  - Each keepsake shows the villager's trade: a book for a librarian, wheat for a farmer.
  - If their bed is still free, the registrar brings them their deed again.

### The deed book

- **E1** An empty book and quill in the Town Map's slot makes a deed book. A book and quill with
  writing in it isn't accepted.
- **E2** Use it in the air to read the registrar's record in vanilla's book screen: who has which
  bed and workstation, the number of villagers and beds, who has no bed, who couldn't be reached
  and when each was last seen. Deeds nobody keeps are gray.
- When you take the book in hand, deeded places within 32 blocks sparkle for three seconds.
- **Read-only since 2026-12-20.** The book used to write deeds: on a villager to pick them, then on
  a bed or workstation to give it to them, blank to reserve a place, sneaking to release one, and on
  the Town Map to appoint a registrar. That was free control, so it was taken out until there is a
  way to earn control (see "To decide"). Deeds written before stay; breaking the place ends them.

### The registrar

- **E4** The Town Map is a workstation. An unemployed villager nearby takes it by themselves and
  becomes the registrar.
- Registrars trade with the librarian's and cartographer's plainer vanilla trades.
- A registrar keeps every deed within 256 blocks of their Town Map, loaded or not. Two Town Maps
  with a registrar each back each other up.
- **E5** When the last one dies, turns into a zombie or loses the job, the deeds pause: they stay
  written, but reserved places open up and villagers drift as in vanilla. A new registrar puts them all back in force. Nearby players are told of the death, as
  with a pet.

### The registrar's rounds

- **F1** On workdays a registrar walks from place to place and looks in on every villager, those
  not seen for longest first. They go to the bell when the others do, and home at night.
- **F2** Nobody keeps a bed without a deed. Everyone who has a bed when a registrar starts keeps it,
  and the registrar brings them its deed. Those without one sleep in any free bed until the
  registrar gives them a deed, for the free bed nearest their workstation. The registrar never
  changes a deed you wrote.
- **F4** A dead villager's bed stays theirs until a registrar has been there.
- **F5** There are never more births than beds in the whole village. A child needs no deed and
  sleeps in any free bed, and looks for another when someone gets a deed for it. Grown up, they need a deed.
  - Villagers who move in, are cured or are spawned can still outnumber the beds; then nobody is born.
- **F6** Someone whose only free bed is more than 64 blocks away is led there by the registrar.
- A registrar without a way out of where they live can't do rounds. Others still try.
- Without a registrar all of this stops and the game's own rules apply, a day after the last one
  is gone, so the next can take over first.

### Registrar villages (built: plains)

- **G1** About one new plains village in three is built with a registrar's office, made of the
  same blocks as the other plains houses: a counter window with the Town Map under a wool awning, a
  notice board, a clock on the gable and a globe flag. Inside are filing shelves, a records chest
  and the registrar's bed. The registrar is built with it and starts work at once. Never two in one
  village: a second becomes the cartographer's house, which has the same footprint.
- **G2** In such a village nobody had a bed before the registrar, so the registrar hands out every
  bed, nearest each villager's work, on the first day. Meanwhile they couch surf.
- **G3** A new registrar in a village without an office works as in F2.
- Villages that are already explored don't change. Desert, savanna, snowy and taiga offices are to come.

## What the game already does (checked in the 26.3 code)

- A villager who can't reach their bed or job for long enough gives it up without any sign. The mod
  therefore has to watch for failed trips itself (A2).
- Breeding tries to claim a vacant bed first (C1).
- Dying releases the villager's bed, job and bell, so the mod must save the villager at death (D1, D11).

## Order

1. Deeds: B1, B2, B4, C1, C2, plus A1 so you can see who needs one
2. Compass and stuck villagers: A2, A3
3. Death: the record and the map (D1, D2), then the causes (D3-D10), then the witch doctor (D11)
4. A4 and B3

## To decide

- How a player earns control over who lives where. The registrar keeps order by himself; control
  should take skill and play, built around the registrar, not a free tool. Ideas tried and set
  aside: deeds written with the book (too free), a deed kept in a chest to steal, a deed lying on
  the bed to pick up (both just a hunt for a token).

- What disturbed earth, the keepsake and the witch doctor's altar look like.
- What the witch doctor trades besides reviving.
