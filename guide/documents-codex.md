# Documents, the Journal, the Codex and bosses

## Documents

![A book open on the reading screen](images/book.png)

Books, scrolls, notes, letters and contracts are all one item, `storybound:document`, which remembers which document
it is. The text comes from the document's definition, so when you edit a document, the copies players already hold
change too.

```json
// config/storybound/my_story/documents/mypack/elder_letter.json
{
  "kind": "letter",
  "title": "mypack.document.elder_letter.title",
  "journal": { "category": "letters", "add_on_read": true },
  "on_read": { "type": "set_flag", "key": "mypack:read_elder_letter" }
}
```

The text itself is a separate file for each language, for example
`config/storybound/my_story/texts/en_us/mypack/elder_letter.sbt`, or `assets/mypack/storybound/texts/en_us/elder_letter.sbt`
in a resource pack. How to format it is described in [Long texts](languages.md#long-texts).

| Field | Default | What it does |
| --- | --- | --- |
| `kind` | required | `book` is a two-page spread with page turning. `scroll`, `note`, `letter` and `contract` are one sheet that scrolls. |
| `title` | required | The document's title, also used as the item's name. |
| `content` | the document's id | Which text file to show. |
| `style` | depends on `kind` | How it looks: `book_leather`, `scroll`, `parchment`, `note_torn` or a style of your own. |
| `journal.category` | depends on `kind` | The Journal section it is kept in: `books`, `scrolls`, `notes`, `letters`, `contracts` or one of your own. A section of your own takes its name from the key `<namespace>.journal.category.<name>`. |
| `journal.add_on_read` | `true` | Keeps the document in the Journal after the first read. |
| `on_read` | none | Actions that run the first time the player reads it. |
| `contract` | none | `{ "quest"?, "conditions"?, "reward"?, "hint"? }` turns the document into a notice from a notice board. Reading it starts the quest, and the reward and hint are printed under the text. |
| `custom_model_data` | none | Lets a resource pack give the document a model of its own. |
| `loot` | none | Where the document turns up in chests or mob drops. See [Documents in chests](#documents-in-chests). |

### Giving documents to players

![A contract from a notice board](images/contract.png)

- the `give_document` action;
- the command `/storybound document give|open|mark_read <players> <document>`;
- the document's own `loot`, which puts it in chests and mob drops (see below);
- loot tables, with `set_components` and `storybound:document`;
- KubeJS: `Item.of('storybound:document', '[storybound:document={id:"mypack:x"}]')`.

On Forge 1.20.1 the last two are written differently, see [Minecraft 1.20.1 (Forge)](README.md#minecraft-1201-forge).

The Storybound creative tab lists every document.

### Documents in chests

A document's `loot` lists the places where it can turn up, so a player finds a diary in a ruin rather than being
handed it:

```json
"loot": [
  { "structure": "#minecraft:village", "chance": 0.3, "once": "player" },
  { "tables": "minecraft:entities/pillager", "chance": 0.05,
    "conditions": [ { "type": "quest", "quest": "mypack:raiders", "state": "active" } ] }
]
```

| Field | Default | What it does |
| --- | --- | --- |
| `tables` | any chest | Loot tables to put it in: chests (`minecraft:chests/abandoned_mineshaft`) or mob drops (`minecraft:entities/pillager`). Without it, any chest. |
| `dimension`, `biome`, `structure` | anywhere | Only where the chest or the mob is. Each takes an id or a `#tag`, and `biome` and `structure` a list. |
| `chance` | `1` | From 0 to 1: `0.3` is 30%. |
| `once` | `none` | `player`: each player finds it once at most. `world`: only one player ever finds it. |
| `conditions` | none | Checked for the player who opens the chest or kills the mob. |

A chest rolls its loot once, when it is first opened, so the document is in it or not from then on.

### Books on a lectern

![A book on a lectern, and the book as a 3D item in the hand](images/lectern.png)

A player can put a `book` document on an empty lectern with a right-click, the same way as a vanilla written book.
Scrolls, notes and letters can't be put on a lectern. Right-click reads the book, and sneak and right-click, or the
Take Book button, takes it back, if the player is allowed to build there.

### Styles

Document styles live in resource packs, in `assets/<namespace>/storybound/styles/<name>.json` (schema
`document_style.schema.json`). A style sets the texture and its size, the padding around the text, the font, the text
colour, the line height, and the sounds for opening the document and turning a page.

## The Journal

The Journal tab keeps everything the player has read, sorted by category. It also holds notes written by the
`journal_entry` action. Writing a note with the same id again replaces it. Each player has their own Journal, even in
a party.

When a player reads a signed book, their own or someone else's, from their hand or from a lectern, a copy is kept in
their Journal under "Your books". A book and quill that hasn't been signed is not kept.

## The Codex

The Codex is a bestiary and an encyclopedia whose entries open bit by bit. See a creature and you get its
description, kill it and you learn its weaknesses, read a treatise about it and you learn its history.

```json
// config/storybound/my_story/codex/mypack/drowner.json
{
  "category": "monsters",
  "entity": "mypack:drowner",
  "title": "mypack.codex.drowner.title",
  "sections": [
    { "id": "base",     "unlock": { "on": ["seen", "killed"] } },
    { "id": "weakness", "title": "mypack.codex.drowner.weakness", "unlock": { "on": ["killed"], "count": 5 } },
    { "id": "lore",     "title": "mypack.codex.drowner.lore", "unlock": { "on": ["read:mypack:bestiary_vol1"] } }
  ]
}
```

| Field | Default | What it does |
| --- | --- | --- |
| `category` | `monsters` | `monsters`, `animals`, `characters`, `companions`, `structures`, `biomes`, `pois`, `places`, `lore` or one of your own. A category of your own takes its name from the key `<namespace>.codex.category.<name>`. |
| `entity` | none | Which creatures `seen`, `killed` and `observed` refer to: an id, a `#tag` or a list. A single id also gives the entry its portrait. |
| `place` | none | Which place `visited` refers to. See [Places and photos](#places-and-photos). |
| `image` | none | A picture in a frame at the top of the entry: a story image, `config/storybound/images/<namespace>/<name>.png`, or a texture path. A player's own photo takes its place. |
| `photo` | on with `place` | Whether the player can take their own photo for the entry. |
| `title` | required | The entry's title. |
| `sections` | required | The sections, in order. Each has an `id`, an optional `title`, an optional `text` and an `unlock` rule. Without `text`, the section's text is `<namespace>:codex/<entry>/<section>`. |
| `notify` | `true` | Shows a toast when the entry or a section opens. |
| `show_kills` | `true` | Shows "Killed: N" in the entry. |

### Unlock rules

`on` lists what opens a section: `seen`, `killed`, `observed:<seconds>` (the player has looked straight at the creature
that long, for a section about its habits), `visited` (the player has been in the entry's place), `read:<document>`,
or `manual`, which means only actions, commands and scripts can open it. As soon as any of them reaches `count`, the section opens, provided its `conditions` hold at
that moment. Kills by party members nearby count too. A section that is still closed shows "??? Not yet discovered".

A player has "seen" a creature after looking at it for a second, from within 24 blocks, with nothing in between. You
can change this in the common config with `detection.seenRadius`, `seenAngle` and `seenTicks`.

### Places and photos

![A Codex entry about a village with the player's own photo at the top](images/features/codex-photo.webp)

An entry can be about a place instead of a creature. `place` says where it is, and every part you give has to match
at once:

```json
// config/storybound/my_story/codex/mypack/old_village.json
{
  "category": "structures",
  "place": { "structure": "#minecraft:village", "dimension": "minecraft:overworld" },
  "title": "mypack.codex.old_village.title",
  "sections": [ { "id": "base", "unlock": { "on": ["visited"] } } ]
}
```

| `place` field | What it matches |
| --- | --- |
| `structure`, `biome` | Inside any of them: an id, a `#tag` or a list. |
| `poi`, `radius` | Within `radius` blocks (12 by default, at most 128) of a point of interest, such as a village bell (`minecraft:meeting`). |
| `dimension` | In this dimension. |
| `area` | Inside an area of the world. |

When a place opens for the first time, a small card at the bottom of the screen offers a photo for 15 seconds. H opens
a viewfinder: click or press Enter to take the shot, Esc to skip. Backspace, or just playing on, lets the card go. The
photo stands in a frame at the top of the entry, and "Retake photo" in the entry takes a new one. Photos stay on the
player's own computer, in `storybound/photos/` of the game folder, so on a server each player sees their own.
Until there is a photo, the frame shows `image`, or nothing. `"photo": false` turns photos off for an entry, and
`"photo": true` turns them on for one without a place.

## Bosses

A boss entry records a player's fights with a particular mob: when they first met it, whether they beat it, how many
times, and their fastest fight.

```json
// config/storybound/my_story/bosses/mypack/drowned_king.json
{
  "entity": { "type": "mypack:drowner", "tag": "drowned_king" },
  "title": "mypack.boss.drowned_king.title",
  "lore": {},
  "tactics": { "unlock": { "on": ["killed", "read:mypack:bestiary_vol1"] } },
  "rewards": { "items": [ "minecraft:trident", "minecraft:prismarine_shard" ] },
  "on_first_kill": { "type": "unlock_codex", "entry": "mypack:drowner", "target": "party" },
  "on_kill": { "type": "give_item", "item": "minecraft:prismarine_shard", "count": 8 },
  "participation": 0.05
}
```

`entity` picks the boss the same way an NPC binding picks an NPC, by `type`, `tag`, `name` or `uuid`. So a named mob
spawned by a command or a script can be a boss.

A boss entry has three sections. `lore` opens when the player sees the boss, and `tactics` and `rewards` open when
they beat it, unless you set other unlock rules. `lore` and `tactics` are texts, `<namespace>:bosses/<boss>/lore` and
`.../tactics`. `rewards` is only a list of items to show in the entry. The real rewards come from the `on_kill`
actions.

Everyone who dealt at least `participation` of the boss's health shares the victory, along with the player who killed
it and their party members nearby. `on_first_kill` runs on each player's first victory, and `on_kill` on every
victory.

A boss is an ordinary mob that the boss's `entity` selector matches. To fight one right away, summon a mob that
matches. For a boss that selects a zombie tagged `my_reaper`:

```
/summon minecraft:zombie ~ ~ ~ {Tags:["my_reaper"],CustomName:'"Pumpkin Reaper"',ArmorItems:[{},{},{},{id:"minecraft:jack_o_lantern",count:1}],attributes:[{id:"minecraft:generic.max_health",base:60}],Health:60f}
```
