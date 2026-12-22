# Modrinth: what to put in each field

## Creating the project

| Field | Value |
|---|---|
| Name | Bens Villagers |
| URL (slug) | `bens-villagers` |
| Summary | A registrar keeps order in your village: deeds for beds and jobs, a Town Map, daily rounds, births by the bed count, and a witch doctor who brings the dead back. |
| Visibility | Public (or Unlisted while you check the page) |

## Settings → General

| Field | Value |
|---|---|
| Icon | `dist/modrinth-icon.png` (the deed book, 512×512) |
| Client side | Required |
| Server side | Required |
| Contains AI-generated content | **On** (the code and textures were written with an AI coding assistant) |

## Settings → Tags

- Categories: **Game Mechanics**, **Mobs**, **Management**
- Additional (not shown as the main ones): **Utility**

## Settings → License

- License: **MIT License**
- License URL: `https://github.com/littlepazienza/minecraft-bens-villagers/blob/master/LICENSE`

## Settings → Links

| Field | Value |
|---|---|
| Source code | `https://github.com/littlepazienza/minecraft-bens-villagers` |
| Issue tracker | `https://github.com/littlepazienza/minecraft-bens-villagers/issues` |
| Wiki, Discord | leave empty |

## Description (paste into the Description tab)

```markdown
Every village gets someone to keep order: **the registrar**.

### The Town Map
Place a Town Map and an unemployed villager takes the job of registrar. Open it to see the
whole village: houses, beds, workstations, bells, and who lives where.

### Deeds
The registrar hands every villager a deed for their bed and their job, and keeps them all in a
deed book you can read. Break a bed and that deed ends; the registrar finds them another.

### Rounds
Each working day the registrar walks the whole village and meets everyone. She plans every walk
all the way there, takes your bridges and paths, and leads villagers to beds too far for them to
find alone. A big village can have more than one registrar; they share the rounds.

### Births by the bed count
Babies come only when there is a bed for them.

### Registrar offices
Plains, desert, savanna, taiga and snowy villages can generate with a registrar's office, built
from the village's own blocks.

### Deaths and the witch doctor
A villager who dies leaves remains and a keepsake, something of their own like a hoe or a book, tied
with a ribbon. Brush the remains to get it, as digging them up destroys it. Lay the keepsake and a
totem of undying on the witch doctor's altar. He works at night, and they come back at dawn.

### The inspector
Place a cello and a villager without a job becomes the inspector. He walks to where someone died and
finds out how, and it rains while he looks. A gold ingot buys you his report of one case. Hold it up
like a map to read it as you walk.

### Gossip and outposts
Villagers who see a death tell the others, and the registrar writes it down once he hears. A raider
who gets away takes the keepsake to the nearest pillager outpost.

Works in single player and on servers. Install it on the server **and** on every player's game,
along with Fabric API.

### How it was made
Designed and play-tested by Ben; code and textures written with an AI coding assistant (Claude),
under my direction.
```

## Uploading the versions (Versions → Upload, twice)

Minecraft 26.4 changed the game's screens and textures, so each Minecraft version gets its own
file. Upload two versions with the same details apart from these:

| Field | First upload | Second upload |
|---|---|---|
| File | `dist/bens-villagers-1.1.0+26.3.jar` | `dist/bens-villagers-1.1.0+26.4.jar` |
| Version number | `1.1.0+26.3` | `1.1.0+26.4` |
| Game versions | 26.3 | 26.4 and 26.4.1 (tick both) |

| Field | Both |
|---|---|
| Version title | Bens Villagers 1.1.0 |
| Release channel | Release |
| Loaders | Fabric |
| Dependencies | Fabric API: **Required** (search "Fabric API") |
| Changelog | Paste the text below |

```markdown
- **The inspector.** Place a cello and a villager without a job looks into deaths. Give him a gold ingot for his report of a case, and hold it up like a map to read it.
- **Gossip.** Villagers who see a death tell the others, until the registrar hears.
- **Outposts.** A raider who gets away takes the keepsake to the nearest pillager outpost.
- **Keepsakes** are now something of the villager's own, tied with a ribbon. Brush the remains to get it; digging them up destroys it.
- **The witch doctor** leads the ritual himself, works at night and has his own trades.
- Villagers plan long walks home and to work instead of giving up.
- The registrar goes to the nearest bell in the afternoon and notices deaths when passing the bed.
- Fixes: beds that stayed taken with nobody in them, beds nobody can walk to being handed out, trial chambers counted as part of the village above.
```

## Gallery

Upload the pictures in `dist/gallery`, in order. Suggested titles:

1. The village map
2. A desert registrar's office
3. A savanna registrar's office
4. A plains registrar's office
5. The Town Map
6. The Town Map, opened
7. Inside the office
8. A taiga registrar's office

Mark the first one as featured.
