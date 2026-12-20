# Bens Villagers: Map Block UI Spec

Authoritative for what the Town Map block's screens look like and do. Written 2026-12-19 from the
user's own messages, up to 2026-12-19 19:28Z.

- **Where this disagrees with another document, this wins.** That covers the UI parts of
  `UX_DESIGN.md` (especially sections 10-18), `map-ux-flows.html`, and the memory note
  `map-ui-requirements-current.md`.
- **Functional requirements stay in `MAP_REQUIREMENTS_v4.md`** (naming, village scope, sync,
  persistence, server). Nothing here changes them.
- **Dates are transcript UTC.** Local time is UTC-5, so `12-17 01:08Z` is the evening of 12-16 local.

Each rule carries one of these labels:

| Label | Meaning |
|---|---|
| **[U date]** | The user said it |
| **[V]** | Vanilla fact, read from the 26.3 jar (section 8) |
| **[D]** | Derived by combining the two. Change it if the user disagrees |
| **[Qn]** | Undecided, see section 7. Do not treat a candidate as a requirement |

All coordinates are GUI pixels. `leftPos`/`topPos` are the container's top-left corner.

---

## 1. Philosophy and hard rules

1. **Use the vanilla object.** Reuse the actual class or sprite. Extend or duplicate only when
   explicitly necessary. [U 12-16 21:00Z, 23:32Z] If a class cannot be reused because it is tied to
   recipes, copy its geometry and sprites exactly. [D]
2. **Show, don't tell.** No hints, captions or key legends. "The user has to figure it out."
   [U 12-16 02:54Z]
3. **No tooltips on the mod's controls.** [U 12-16 13:25Z, 13:46Z] Normal item tooltips on the
   player's own inventory slots are vanilla behavior and stay. [D]
4. **No popups for editing.** Editing works like an anvil, in the default pane. [U 12-16 23:32Z]
5. **The default screen is a container window, never terrain.** The map appears only after the map
   button is clicked. [U 12-16 23:32Z, 12-17 02:07Z]
6. **Never open the crafting recipe list.** The recipe book's look is reused, its recipes are not.
   [U 12-17 01:10Z]
7. **No status counters** (groups, beds, work tables, bell), **no trash can, no legend.**
   [U 12-16 13:06Z, 13:46Z]
8. **Follow the player's GUI Scale exactly like vanilla containers.** Nothing squished, clipped or
   off-screen. [U 12-16 01:58Z to 02:20Z]
9. **Terrain rendering and the server backbone are preserved, always.** [U 12-17 02:05Z]

---

## 2. Screens and transitions

| ID | Screen | How you get there |
|---|---|---|
| S1 | Default container pane | Right-click the Town Map block |
| S2 | Default pane with side panel open | Click the side-panel button in S1 |
| S3 | Full-screen spyglass map | Click the map button in S1 or S2 |
| S4 | Anvil-style editing, a state of S1/S2 | Use the name field in the pane |

```
 world --right-click block--> S1 <--side-panel button--> S2
   ^                          |                          |
   |                          +-------map button---------+
   +------------ESC-----------+                          v
                              ^                    S3 spyglass map
                              +---------ESC--------------+
```

| Input | S1 | S2 | S3 |
|---|---|---|---|
| **ESC** | Closes the screen [V] | Closes the screen; if the window is too narrow for both panes, closes the panel first [V]. With search focused: [Q9] | Returns to the default pane, not the world [U 12-16 23:32Z] |
| **Inventory key (E)** | Closes the screen [V] | Same; types a letter while a text field is focused [V] | [Q8] |
| **M** | No user requirement [Q8] | Same | Same |
| **WASD / arrows** | Nothing | Nothing | Pan the map (existing behavior) |
| **Scroll wheel** | Nothing | [Q4] | Zoom the map (existing behavior) |

While a text field is focused, every letter, including E, M, N, G, H and R, types into it. [D]

---

## 3. Screen specs

### S1. Default container pane

**Looks like:** a vanilla workstation window, specifically the loom. Our controls are on top and the
player's inventory is below. [U 12-16 23:32Z, 12-19 18:31Z] It is *not* the player's own inventory
screen: no armor slots, player model, offhand slot or 2x2 crafting grid.

```
 leftPos                                leftPos+176
  +------------------------------------------+  topPos
  | <village name>                           |
  | [ name field, anvil style ]       [MAP ] |   buttons: ON the pane,
  |                                   [BOOK] |   right-hand side
  |                                          |
  | Inventory                                |  +72
  | [ ][ ][ ][ ][ ][ ][ ][ ][ ]              |  +84
  | [ ][ ][ ][ ][ ][ ][ ][ ][ ]              |
  | [ ][ ][ ][ ][ ][ ][ ][ ][ ]              |
  | [ ][ ][ ][ ][ ][ ][ ][ ][ ]   hotbar     |  +142
  +------------------------------------------+  topPos+166
```

| Element | Vanilla source | Position and size |
|---|---|---|
| Window | `AbstractContainerScreen` | 176x166, centered: `(width-176)/2`, `(height-166)/2` [V] |
| Panel art | Same gray material as `textures/gui/container/loom.png` | Opaque, full 176x166. Omit loom-only slots and pattern list [D] |
| World behind | `Screen.extractTransparentBackground` | Dark gradient `0xC0101010` to `0xD0101010`, no blur [V] |
| Village name | Container title label | x+8, y+6; the loom itself uses y+4 [V] |
| "Inventory" label | `inventoryLabelX/Y` | x+8, y+72 [V] |
| Inventory slots | `addStandardInventorySlots(inv, 8, 84)` | 3 rows of 9 from (8,84), hotbar at y+142 [V] |
| Side-panel button | `ImageButton` with `RECIPE_BUTTON_SPRITES` | 20x18, the vanilla green book [V] |
| Map button | Same `ImageButton` frame and hover style, map icon | 20x18 [U 12-16 23:32Z]; icon art [Q2] |

**Button placement.** Both buttons sit *on* the pane, on its right side, placed the way the recipe
button is placed in the crafting table or inventory. [U 12-17 01:08Z, 01:19Z] They are not on the
screen edge, and not hanging off the pane. Vanilla reference points:

- Crafting table: `leftPos+5, height/2-49`, which is 5px in from the left edge, 34px down.
- Inventory: `leftPos+104, height/2-22`, which is 61px down.

Exact pixels are [Q1].

**Deed slots** (only at the block, not with M) [built 12-20 from `VILLAGE_STORIES.md`]: a book slot at
(24,48) with a ghost book icon, the crafting table's arrow at (52,49), and a result slot at (86,48).
A book and quill in gives a blank deed book, which only reads the registrar's record.

**Interactions**

- Side-panel button: toggles S2. Vanilla button click sound.
- Map button: opens S3.
- Inventory slots behave as in any vanilla container. [D]
- The village name follows the existing rule: never show a wrong name; show loading or nothing until
  it is settled. [U 12-12, 12-10]

### S2. Side panel open

**Looks like:** the crafting table with its recipe book open (reference screenshot
`2026-12-16_08.24.12.png`). The panel opens on the **LEFT** and the main pane shifts right.
[U 12-16 13:25Z, repeated 21:00Z, 23:06Z, 23:32Z]

```
   tabs stick out
   of the LEFT edge
        |     panel 147x166          2px     main pane 176x166
        v   +----------------------+     +--------------------------+
     +------+ (o) [Search...     ] |     | <village name>           |
     | AREA   +---+---+---+---+---+|     | [ name field ]     [MAP ]|
     +------+ |   |   |   |   |   ||     |                    [BOOK]|
      +-----+ +---+---+---+---+---+|     |                          |
      | EGG | |   |   |   |   |   ||     | Inventory                |
      +-----+ +---+---+---+---+---+|     | [ ][ ][ ][ ][ ][ ][ ][ ] |
            |   5 x 4 squares      |     | [ ][ ][ ][ ][ ][ ][ ][ ] |
            |      <  1/2  >       |     | [ ][ ][ ][ ][ ][ ][ ][ ] |
            +----------------------+     +--------------------------+
```

Let `bookX = (width-147)/2 - 86` and `bookY = (height-166)/2`. All values below are [V].

| Element | Vanilla source | Position and size |
|---|---|---|
| Panel | `RecipeBookComponent`, `textures/gui/recipe_book.png` at u=1, v=1 | `bookX, bookY`, 147x166 |
| Main pane when open | `updateScreenPosition` | `leftPos = 177 + (width-176-200)/2` |
| Tabs | `RecipeBookTabButton`, sprites `recipe_book/tab`, `tab_selected` | 35x27 at `bookX-30`, `bookY+3+27*i` |
| Selected tab | Same | Drawn 2px further left, with the `tab_selected` sprite |
| Tab icon | Same | Tab x+9, y+5 |
| Search box | `EditBox` | `bookX+25, bookY+13`, 81x14, max 50 characters, white text |
| Search hint | `gui.recipebook.search_hint` | "Search..." |
| Magnifier | Same component | Starts at `bookX+8`, on the search box's row |
| Entry squares | `RecipeButton`, sprite `recipe_book/slot_craftable` | 25x25 at `bookX+11`, `bookY+31+25*row`; 4 rows, each with the entry's name beside the square [U 12-19, Q4] |
| Page arrows | `RecipeBookPage` | 12x17, back at `bookX+38`, forward at `bookX+93`, both `bookY+137` |
| Page number | Same | Centered on `bookX+73`, `bookY+141`, only when there is more than one page |

**Tabs** [U 12-16 13:25Z; icons approved 21:00Z]

1. Areas: Town Map block icon.
2. Villagers: villager spawn egg icon.

Tabs have no text. They stick out of the panel "as if they were sticky notes sticking out of a book"
[U 12-16 23:06Z]. They overlap the panel by 5px, so the selected tab blends into it. They exist only
while the panel is open.

**Interactions**

- Click a tab: selects it and lists its entries.
- Type in search: filters the current tab live. [U 12-14 23:21Z]
- Click a villager with a book in the slot: writes their name in the deed book instead of opening the map. [built 12-20]
- Villagers without a bed come first and use the red `slot_uncraftable` square. [built 12-20]
- Click an entry: opens the map centered on it, with the spyglass sound [builder's choice; confirm].
- Click the side-panel button again: closes the panel and re-centers the pane.
- Open or closed is remembered for next time. [U 12-16 02:13Z]
- Lists show only the current village's areas and villagers. [U 12-13 14:01Z]
- Both buttons move with the main pane. [V]
- Narrow windows (`width < 379`): vanilla draws the panel centered in place of the pane's contents
  instead of side by side. Follow vanilla.

### S3. Spyglass map

**Looks like:** using a real spyglass. The scope takes over the whole screen, and the terrain is what
you see through it. [U 12-16 23:36Z]

```
 +--------------------------------------------------------------+
 |##################.--------------------.######################|
 |###############/                          \###################|
 |#############/        terrain map,          \#################|
 |#############|        100% filled,          |#################|
 |#############|        edge to edge          |#################|
 |#############\                              /#################|
 |###############\                          /###################|
 |##################'--------------------'######################|
 +--------------------------------------------------------------+
   # = vanilla scope art and solid black. No window, no panel.
```

| Element | Vanilla source | Detail |
|---|---|---|
| Scope | `Hud.extractSpyglassOverlay`, `textures/misc/spyglass_scope.png` | Centered square, side `floor(min(width,height) * scale)` [V] |
| Surround | Same | Solid black `0xFF000000` out to the screen edges [V] |
| Opening animation | `Hud` field `scopeScale` | Starts at 0.5 and eases to 1.125: `lerp(0.5 * deltaTicks, scale, 1.125)` [V] |
| Opening sound | `SoundEvents.SPYGLASS_USE` | Volume 1, pitch 1 [V]; required [U 12-16 23:32Z] |
| Closing sound | Vanilla uses `SoundEvents.SPYGLASS_STOP_USING` | [Q7] |

Vanilla also narrows the field of view to 0.1 while scoping (`AbstractClientPlayer`). The map covers
the world here, so that has no visible effect. [D]

**Map rules**

- The lens is always 100% filled with terrain at every zoom and pan. No gray gaps.
  [U 12-16 01:18Z, 01:34Z, 01:42Z]
- Nothing is drawn outside the lens. [U 12-16 01:18Z]
- The view starts at the **village center**, not the block. [U 12-16 01:51Z]
- Panning reaches all the terrain the game has loaded around the player. If the village is larger than
  the lens zoomed all the way out, panning still reaches its edges. [U 12-20]
- The pan limit adapts to zoom: any part of the village visible zoomed out can be reached zoomed in.
  [U 12-16 01:48Z]
- Terrain loads fully on the first open, including multiplayer. [U 12-16 01:47Z] Waiting shows a
  loading state [U 12-16 01:47Z, 01:50Z]; its look in the scope is [Q6].
- Nearby villages appear only as a central dot and a name; their groups and POIs are hidden and
  locked. [U 12-13 14:01Z, 14:13Z] The current village's group names do show [U 12-14 23:21Z],
  except zoomed out, where it is only a dot and its name at every GUI scale. [U 12-20]
- No edit buttons, rename box or selection popup with actions. [U 12-16 23:32Z]
- No compass, block scale, zoom readout, coordinates or list. [U 12-19, Q5]
- "New area" is the first row of the areas tab. It opens the map with a ring the size of an area;
  a click places it. The ring is red where an area would not belong to the village. [U 12-19]
- Clicking a villager, or their bed or job site, shows only that villager until the next click. [D]

**Exit:** ESC returns to the default pane. A second ESC closes the screen.

### S4. Anvil-style editing

**Looks like:** the anvil's name field, inside the default pane. There is no overlay, dialog or dimmed
backdrop. [U 12-16 23:32Z] The user expects to "iterate on the edit boxes" [U 12-17 01:08Z], so
treat this as a first version.

```
  | torta ville                              |
  | +----------------------------+    [MAP ] |
  | | torta ville_               |    [BOOK] |
  | +----------------------------+           |
```

| Element | Vanilla source (`AnvilScreen`) | Size and anvil position |
|---|---|---|
| Field art | Sprite `container/anvil/text_field` | 110x16 at (59,20) [V] |
| Text | Borderless `EditBox`, white, max 50 characters | 103x12 at (62,24) [V] |

- The field sits in the top half of the pane and is pre-filled with the current name. [D]
- Minimum content: the village name and a way to edit it. [U 12-16 23:32Z]
- No "Enter save / Esc cancel" caption and no character counter. [U 12-16 02:54Z]
- The anvil's exact field position would overlap a button mirrored from the crafting table by 2px,
  so one of them must move [Q1].
- After looking at a villager or area on the map, ESC returns with that name in the title and the
  field, selected so typing replaces it. Enter saves. Opening the map from its button, or reopening
  the window, goes back to the village name. [U 12-19]
- On the map, dragging an area's name moves the area; the ring is red where it can't go, and letting
  go there puts it back. Clicking the name selects the area and the Delete key removes it. [U 12-19]
- The stored name limit is set by existing functional rules. The current overlay shows 32; do not
  raise it to 50 just to match the anvil. [D]

---

## 4. Acceptance checklist

Mark each item pass or fail. **(shot)** can be judged from one screenshot; **(play)** needs
interaction. Items that depend on an open question are left out on purpose.

### General

- [ ] **UX-G-01** (shot) No tooltip appears over any mod button, tab or entry.
- [ ] **UX-G-02** (shot) No instructions, key hints or captions anywhere.
- [ ] **UX-G-03** (shot) No group, bed, work table or bell counters.
- [ ] **UX-G-04** (shot) No trash can icon and no legend.
- [ ] **UX-G-05** (shot) No parchment, brown-framed or riveted panels; containers are vanilla gray.
- [ ] **UX-G-06** (play) At every GUI Scale the display offers, S1 is the same size as the crafting table window.
- [ ] **UX-G-07** (play) At every GUI Scale, no text or control is squished, clipped, overlapping or off-screen.
- [ ] **UX-G-08** (play) Leaving the screen open for an hour does not degrade performance.

### S1 Default pane

- [ ] **UX-S1-01** (play) Right-clicking the block opens the container pane, not terrain.
- [ ] **UX-S1-02** (shot) The window is centered, 176x166, with an opaque vanilla gray panel.
- [ ] **UX-S1-03** (shot) The world behind is darkened like the crafting table's, and not blurred.
- [ ] **UX-S1-04** (shot) No armor slots, player model, offhand slot or 2x2 grid.
- [ ] **UX-S1-05** (shot) 27 inventory slots plus 9 hotbar slots, with visible slot squares, where the loom has them.
- [ ] **UX-S1-06** (shot) The village name is inside the pane.
- [ ] **UX-S1-07** (shot) The edit field is inside the pane.
- [ ] **UX-S1-08** (shot) The side-panel button is the vanilla green recipe-book button, 20x18.
- [ ] **UX-S1-09** (shot) The map button has the same frame and size, with a map icon.
- [ ] **UX-S1-10** (shot) Both buttons are fully inside the pane, on its right side, not overlapping anything.
- [ ] **UX-S1-11** (shot) No mod button sits at the edge of the screen or outside the pane.
- [ ] **UX-S1-12** (play) Both buttons highlight on hover and respond to the first click.
- [ ] **UX-S1-13** (play) The crafting recipe list never appears.
- [ ] **UX-S1-14** (play) ESC closes the screen.
- [ ] **UX-S1-15** (play) The name shown on opening never changes to a different village by itself.

### S2 Side panel

- [ ] **UX-S2-01** (shot) The panel is to the LEFT of the main pane.
- [ ] **UX-S2-02** (shot) The main pane has shifted right, leaving about a 2px gap, with equal heights.
- [ ] **UX-S2-03** (shot) The panel is the vanilla recipe-book background, 147x166.
- [ ] **UX-S2-04** (shot) Exactly two tabs: Town Map block, then villager spawn egg. No text on them.
- [ ] **UX-S2-05** (shot) The tabs stick out of the panel's left edge, not inside it.
- [ ] **UX-S2-06** (shot) The selected tab sits 2px further out and blends into the panel.
- [ ] **UX-S2-07** (shot) No tabs are visible while the panel is closed.
- [ ] **UX-S2-08** (shot) The search box matches the recipe book in position, size, black fill, magnifier and "Search..." hint.
- [ ] **UX-S2-09** (shot) Entries use the vanilla 25x25 square, four to a page, with the name beside it.
- [ ] **UX-S2-10** (shot) Page arrows and number appear in the vanilla position only when there are more than 4 entries.
- [ ] **UX-S2-11** (play) Clicking each tab switches the list.
- [ ] **UX-S2-12** (play) Typing filters the list live, and E or M types a letter.
- [ ] **UX-S2-13** (play) The side-panel button closes the panel and the pane re-centers.
- [ ] **UX-S2-14** (play) The open or closed state is remembered after reopening.
- [ ] **UX-S2-15** (play) Only the current village's areas and villagers are listed.
- [ ] **UX-S2-16** (play) In a window too narrow for both, the panel behaves like the vanilla recipe book.

### S3 Spyglass map

- [ ] **UX-S3-01** (play) Only the map button opens the map.
- [ ] **UX-S3-02** (play) Opening plays the spyglass sound.
- [ ] **UX-S3-03** (play) The scope grows into place with the spyglass animation.
- [ ] **UX-S3-04** (shot) The scope fills the screen with vanilla art and black surround; no window frame.
- [ ] **UX-S3-05** (shot) No inventory, side panel or container pane is visible.
- [ ] **UX-S3-06** (shot) Terrain fills the whole lens, with no gray or checkered gaps.
- [ ] **UX-S3-07** (play) The lens stays full at minimum zoom and at every pan limit.
- [ ] **UX-S3-08** (shot) No marker, line or label extends outside the lens.
- [ ] **UX-S3-09** (play) The map opens centered on the village center.
- [ ] **UX-S3-10** (play) At maximum zoom every part of the village can be reached.
- [ ] **UX-S3-11** (play) In multiplayer, the first open loads fully without reopening.
- [ ] **UX-S3-12** (shot) Nearby villages show only a dot and a name.
- [ ] **UX-S3-13** (shot) The current village's group names are visible zoomed in, and only the village name
  is visible zoomed all the way out.
- [ ] **UX-S3-14** (play) Clicking on the map never opens an editing popup.
- [ ] **UX-S3-15** (play) ESC returns to the default pane; a second ESC returns to the world.

### S4 Editing

- [ ] **UX-S4-01** (shot) The field uses the anvil's text-field art, not a plain black or brown box.
- [ ] **UX-S4-02** (shot) It is pre-filled with the current village name.
- [ ] **UX-S4-03** (play) Letters, spaces and backspace work, and no shortcut fires while typing.
- [ ] **UX-S4-04** (play) No popup, overlay or dialog appears at any point while editing.
- [ ] **UX-S4-05** (play) A saved name appears in the pane and on the map, and survives reopening.

---

## 5. Conflicts resolved

| # | Older statement | Latest user statement | Decision |
|---|---|---|---|
| C1 | Memory: the block opens the telescope map directly | Default is a container pane; map only on button click (12-16 23:32Z, 12-17 02:07Z) | Container pane first |
| C2 | Memory, `map-ux-flows.html`, `UX_DESIGN.md` 17: panel slides out right. Also the user on 12-16 01:58Z ("tab is on the right") | Open on the left (12-16 13:25Z, then three more times) | Left |
| C3 | Memory and flows: buttons on the right *edge* | "Did I ask for buttons on the right edge?" / "buttons on the pane" (12-17 01:17Z, 01:19Z) | On the pane, right-hand side |
| C4 | Flows: default is the player inventory window (`InventoryMenu`) | "Just the normal inventory... more like the loom" (12-19 18:31Z) | Loom-style window |
| C5 | Last session: translucent `0x8017120E` panel, reading "opaque" on 12-19 18:31Z as the fault | After that change: "still messed up", not "the expected pane" (12-19 19:07Z) | Opaque gray panel, vanilla dimming behind. Confirm [Q10] |
| C6 | 12-16 01:18Z to 01:34Z: brown wooden telescope border | "Exact same view as the spyglass" (12-16 23:36Z) | Vanilla scope; no custom barrel |
| C7 | Memory: telescope in a 176x166 window | "Take over the screen" (12-16 23:36Z) | Full screen |
| C8 | Memory: search is "Filter...", 24 characters, "not black" | Same search bar as the recipe book (12-16 23:32Z) | Vanilla box, whose fill *is* black. The complaint was that ours did not match |
| C9 | Memory, flows: one-column rows with the name beside the icon (`SlotRowWidget`) | "Exact same objects down to the squares" (12-16 23:32Z) | Vanilla squares with names beside them (approved 12-19) |
| C10 | `UX_DESIGN.md` 12-13: panel is 177 wide | Exact recipe book (12-16 23:32Z) | 147 wide; 177 is the pane-shift constant |
| C11 | 12-16 02:20Z: "use icons with tooltips" | Tooltips feel "very un-minecrafty" (12-16 13:46Z) | No tooltips |
| C12 | 12-14 23:45Z: village name, edit and status on a map card | Name and editing in the default pane (12-16 23:32Z); counters removed (13:46Z) | Default pane, no status |
| C13 | 12-14 to 12-16: polish the rename/move/delete popup | No editing in popups (12-16 23:32Z) | Popup removed. Other actions are [Q3] |
| C14 | 12-16 01:58Z: legend toggleable | Keep the legend off (12-16 13:06Z) | No legend |
| C15 | 12-16 12:46Z: 20% larger than default | Same view and objects as vanilla (12-16 23:32Z) | Vanilla size, no multiplier. Confirm [Q10] |
| C16 | 12-16 12:46Z: widgets in side panes | "Doesn't really make sense" (12-16 13:06Z) | No side panes; the widgets are removed |
| C17 | `MAP_REQUIREMENTS_v4.md` 12-13: no group names on the map at all | Missing group names reported as a fault (12-14 23:21Z) | Current village's names show; neighbors' do not |
| C18 | Last session read 12-17 01:10Z as "inventory is the wrong default" and reverted it | Complaint was the *craftable items* list; inventory default reaffirmed (12-17 02:07Z) | Keep the pane, never the recipes |

---

## 6. Known bad states

| Screenshot | What is wrong |
|---|---|
| `2026-12-16_08.24.41.png` | Blurred world, panel on the right, text tabs, counters, card and scale bar over the lens |
| `2026-12-16_20.09.37.png` | No gray panel or slot squares, armor slots showing, book button at the screen edge, plain black box top left |
| `2026-12-16_20.09.43.png` | Crafting recipes open, map window on top of them, rename popup with instructions, scale bar off-screen, gray gaps in the lens |

---

## 7. Open questions

The user has not decided these. Candidates are suggestions only.

1. **Q1. Exact positions of the two buttons and the name field?** Candidate: map button at (151,14),
   book button at (151,34), field moved left to (8,20). The book button then mirrors the crafting
   table's position exactly.
2. **Q2. What should the map button's icon be?** A filled map, the Town Map block, or new art. Vanilla
   has no ready-made map version of this button.
3. **Q3. How does editing work beyond the village name?**
   - Answered 12-19: click an area or villager, ESC from the map, type, Enter.
   - Answered 12-19: create with "New area" in the areas tab, move by dragging the name on the map,
     delete with the Delete key while selected.
4. **Q4. (Names beside the icons approved 12-19; clicking opens the map on the entry, to be confirmed.) How do you tell entries apart, and what does clicking one do?** Vanilla squares show only an
   icon, every villager has the same egg, and tooltips are ruled out. Clicking could load the entry
   into the name field, open the map centered on it, or both. Whether the wheel turns pages is also open.
5. **Q5. (Answered 12-19: removed.) Do the compass, block scale, zoom and coordinates remain in the spyglass view?** If so, where?
   Vanilla's spyglass shows none of them.
6. **Q6. What does loading look like inside the scope?** The existing card has text and a progress bar
   and predates the full-screen design. Built for now: the word "Loading…" on black.
7. **Q7. Should closing the map play the vanilla spyglass "stop" sound?** Only the opening sound was
   requested.
8. **Q8. What should M do, and should E close the map?** The user never mentioned M.
   `MAP_REQUIREMENTS_v4.md` says the M key was removed on purpose, but the current code uses it as a
   developer shortcut to open the screen, and to close it.
9. **Q9. What does ESC do while the search box is focused?** Vanilla closes the whole screen. On 12-14
   the user wanted one ESC to leave the filter, but that was so WASD could pan a map that is no longer
   on this screen.
10. **Q10. Confirm two readings.** Opaque loom-style panel (C5), and dropping the 20% enlargement (C15).
11. **Q11. Keep the recipe book's "craftable only" toggle?** It is part of the vanilla panel, at
    `bookX+110, bookY+12`, 26x16, but has no meaning for areas or villagers.
12. **Q12. What happens to the settings gear and its options?** Hints, tooltips and legend no longer
    apply; high contrast and large text might. No place for settings has been requested in this design.

---

## 8. Vanilla sources

Read with `javap` from the project's named Minecraft 26.3 jar. No `-sources.jar` was available, so
these come from bytecode. Sprite sizes were read from the PNG files.

| Fact | Class and method |
|---|---|
| 176x166 window, title (8,6), inventory label (8, height-94) | `AbstractContainerScreen` constructors; centering in `init` |
| Inventory key closes; game not paused | `AbstractContainerScreen.keyPressed`, `isPauseScreen` |
| Dimming gradient, no blur for containers | `Screen.extractBackground`, `extractTransparentBackground`; `AbstractContainerScreen.isInGameUi` |
| Loom title raised 2px; loom texture | `LoomScreen` constructor, `extractBackground` |
| Inventory slots at (8,84), hotbar 58 lower | `LoomMenu`, `CraftingMenu`; `AbstractContainerMenu.addStandardInventorySlots` |
| Recipe button position | `CraftingScreen.getRecipeBookButtonPosition`, `InventoryScreen.getRecipeBookButtonPosition` |
| Recipe button 20x18, moves with the pane; 379 width threshold | `AbstractRecipeBookScreen.initButton`, `init` |
| Panel size, 86 offset, search box, magnifier, filter toggle | `RecipeBookComponent.initVisuals`, `getXOrigin`, `getYOrigin` |
| Pane shift | `RecipeBookComponent.updateScreenPosition` |
| Tab positions | `RecipeBookComponent.updateTabs` |
| ESC in the panel | `RecipeBookComponent.keyPressed` |
| Tab size, selected offset, icon offset | `RecipeBookTabButton` (`WIDTH`, `HEIGHT`, `extractIcon`) |
| Grid, page arrows, page number | `RecipeBookPage.init`, `extractRenderState` |
| 25x25 squares | `RecipeButton` constructor |
| Anvil field | `AnvilScreen.subInit`, `extractBackground` |
| Scope art and size | `Hud.extractSpyglassOverlay`; the animation is in the `Hud` method that calls it |
| Spyglass sounds | `SpyglassItem.use`, `stopUsing` |
| 0.1 field of view | `AbstractClientPlayer`, where it checks `isScoping`; `SpyglassItem.ZOOM_FOV_MODIFIER` |
