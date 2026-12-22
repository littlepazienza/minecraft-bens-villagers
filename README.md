# Bens Villagers

A Fabric mod for Minecraft 26.3 and 26.4 (26.4 and 26.4.1) that gives a village someone to keep order: the registrar.

- **The Town Map.** Place it and an unemployed villager takes the job of registrar. Open it to
  see the village: houses, beds, workstations, bells, who lives where.
- **Deeds.** The registrar hands each villager a deed for their bed and their job, and keeps them
  in a deed book you can read. Break a bed and the deed ends; the registrar finds them another.
  Villagers don't climb ladders, so beds that need one are skipped.
- **Rounds.** Every working day the registrar walks the whole village, meeting everyone. She plans
  each walk all the way there, takes your bridges and paths, and leads villagers to far-off beds.
  At the afternoon gathering she stands at the bell nearest to where the day took her.
- **Births by the bed count.** Babies come only when there is a bed for them.
- **Registrar offices** appear in plains, desert, savanna, taiga and snowy villages, built from each village's own blocks.
- **Deaths and the witch doctor.** A villager who dies leaves remains and a keepsake,
  something of their own like a hoe or a book, tied with a ribbon. Brush the remains to get it,
  as digging them up destroys it. Lay the
  keepsake and a totem on the witch doctor's altar. He works at night, and they come back at dawn.
- **Gossip.** Villagers who see a death tell the others, and the registrar writes it down once he
  hears. If nobody saw it, he finds out at the empty bed.
- **Outposts.** A raider who gets away takes the keepsake to the chest of the nearest pillager outpost.
- **The inspector.** Place a cello and a villager without a job becomes the inspector. He walks
  to where someone died and finds out how, and it rains while he looks. A gold ingot buys
  you his report of one death. Hold it up like a map to read it as you walk.

Works in single player and on servers. The mod is needed on both the server and every player.

## Building

See [README_BUILD.md](README_BUILD.md). Needs JDK 25.

One build per Minecraft version: `gradlew build` makes the 26.3 jar in `build/libs`, and
`gradlew build -Pmc=26.4.1` makes the jar for 26.4 and 26.4.1 in `build-26.4.1/libs`. Code shared by both is in
`src/main/java`; what differs between them is in `src/mc/<version>`.

## License

[MIT](LICENSE)
