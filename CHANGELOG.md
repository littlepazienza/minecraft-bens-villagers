# Changelog

All notable changes to Bens Villagers. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and versions follow [Semantic Versioning](https://semver.org/). Each version is released as one jar for
Minecraft 26.3 and one for 26.4 and 26.4.1.

## [1.1.0] - 2026-12-22

### Added

- Inspector profession, with the cello as its workstation. The inspector walks to the scene of a death
  and records its cause and location in the deed book. ([#2])
- Cello block. Recipe: planks, string, a stick and a note block.
- Case reports. The inspector gives one report per gold ingot, one death per report, and sells each report
  once per player. The report is held and read like a map, and every case has its own title. ([#2])
- Client-side rain near an inspector who is on a case. It does not affect the world.
- Villagers who witness a death pass the news on when they chat, and the registrar records it on hearing it. ([#1])
- A raider who escapes with a keepsake takes it to a chest in the nearest pillager outpost within
  1,000 blocks. ([#10])
- Villagers who drown are carried 20 to 50 blocks along the water, and their remains sink to the bottom.
- Trades for the witch doctor, for brewing ingredients. They replace the cleric trades, also for witch
  doctors in existing worlds. ([#7])

### Changed

- Keepsakes are an item that fits the villager's trade, such as a hoe or a book, tied with a colored ribbon.
- Breaking a villager's remains destroys the keepsake. Brush them to recover it. In 1.0.1, breaking them
  dropped it.
- The witch doctor works at night and has to stay at the altar until dawn for the ritual to succeed. If it
  is interrupted, the offerings stay on the altar. ([#7])
- Villagers plan the full route to a distant bed, workstation or bell, and no longer give up one they hold
  a deed to because the walk is long. ([#9])
- The registrar goes to the bell nearest to where the day's rounds ended. ([#3])
- Children without a bed are led to a free one.
- The deed book lists the most recent death first.

### Removed

- The registrar no longer sells maps to remains. The inspector's reports replace them.

### Fixed

- The Town Map item showed its translation key instead of its name.
- Beds that villagers cannot walk to, such as those reached only by ladder, were assigned to them.
- Beds stayed marked as occupied with nobody in them, for example after restoring a backup made at night. ([#6])
- Trial chambers beneath a village were counted as part of it. ([#4])
- The registrar did not notice a death when passing the villager's bed. ([#8])
- A witch killed during the ritual left no remains. ([#7])
- Deaths in the deed book were not updated once resolved.
- On Windows, saving village data failed if another program had the file open. It now retries.

### Upgrading

- Install 1.1.0 on both the server and every client.
- Worlds from 1.0.1 load without conversion. Back up your world first, as for any update.

## [1.0.1] - 2026-12-21

### Changed

- Each deed book belongs to the Town Map that wrote it and shows only that village.
- Free beds up to 24 blocks above or below the village are assigned.

### Fixed

- Dedicated servers crashed on startup.
- The registrar did not return to a bed at a different height at night.

### Removed

- Development test commands from the released jar.

## [1.0.0] - 2026-12-20

### Added

- Town Map block and screen, showing the houses, beds, workstations, bells and residents of a village, with
  areas and villagers that can be renamed.
- Registrar profession, with the Town Map as its workstation. The registrar makes daily rounds, assigns beds
  and jobs by deed, and leads villagers to free beds.
- Deed book listing the owner of every bed and job.
- Villager births limited by the number of beds.
- Registrar offices in plains, desert, savanna, taiga and snowy villages.
- Remains and keepsakes left by villagers who die.
- Witch doctor profession and altar, to revive a villager with their keepsake and a totem of undying.
- Support for Minecraft 26.3, 26.4 and 26.4.1.

[1.1.0]: https://github.com/littlepazienza/minecraft-bens-villagers/compare/e4ef351...f04b071
[1.0.1]: https://github.com/littlepazienza/minecraft-bens-villagers/compare/192d1f4...e4ef351
[1.0.0]: https://github.com/littlepazienza/minecraft-bens-villagers/commit/192d1f4
[#1]: https://github.com/littlepazienza/minecraft-bens-villagers/issues/1
[#2]: https://github.com/littlepazienza/minecraft-bens-villagers/issues/2
[#3]: https://github.com/littlepazienza/minecraft-bens-villagers/issues/3
[#4]: https://github.com/littlepazienza/minecraft-bens-villagers/issues/4
[#6]: https://github.com/littlepazienza/minecraft-bens-villagers/issues/6
[#7]: https://github.com/littlepazienza/minecraft-bens-villagers/issues/7
[#8]: https://github.com/littlepazienza/minecraft-bens-villagers/issues/8
[#9]: https://github.com/littlepazienza/minecraft-bens-villagers/issues/9
[#10]: https://github.com/littlepazienza/minecraft-bens-villagers/issues/10
