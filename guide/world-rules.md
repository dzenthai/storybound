# World rules

World rules change the world itself until the story allows otherwise: an item that can't be used yet, monsters that
don't come yet, a place nobody can enter yet, a chest with something of the story in it. Each rule is one file in
`world_rules/`, and each has a `type`: `item`, `mob`, `place` or `loot`.

![World Setup: the rules on the left, the picked rule's form on the right](images/world-setup.png)

In the editor, 🔒 on the top bar opens the restrictions (items, mobs, places) and 📦 the loot rules. Pick a category,
then a rule in the list, or make one with **New rule**. Every rule has an **Active** switch, so you can turn it off
for a while without deleting it, and **Duplicate**. `title` is the rule's name in that list; players never see it.

Most rules hold while their `unlock` conditions don't. With no `unlock` at all, a rule always holds. Item and
place locks never hold for a player in creative or spectator mode, so you can build freely; test them in survival. The conditions are
the same as everywhere else (see [Conditions](logic.md#conditions)), so a rule can end with a quest, a flag or a stage:

```json
"unlock": [ { "type": "quest", "quest": "mypack:the_smith", "state": "completed" } ]
```

## Items

```json
// config/storybound/my_story/world_rules/mypack/no_diamond_swords.json
{
  "type": "item",
  "title": "No diamond swords before the smith",
  "items": ["minecraft:diamond_sword", "minecraft:netherite_sword"],
  "unlock": [ { "type": "quest", "quest": "mypack:the_smith", "state": "completed" } ],
  "block_craft": true,
  "message": "mypack.rule.sword_locked"
}
```

| Field | Default | What it does |
| --- | --- | --- |
| `items` | required | An item id, a `#tag` or a list. |
| `block_use` | `true` | The player can't use the item or mine with it. |
| `block_attack` | `true` | The player can't hit anything while holding it. |
| `block_equip` | `true` | The player can't wear it or hold it in the off hand. |
| `block_craft` | `false` | The player can't take it out of a crafting result. |
| `block_pickup` | `false` | The player can't pick it up from the ground. |
| `hide_in_jei` | `false` | JEI doesn't show it to the player while it is locked. |
| `message` | a default line | Shown in the item's tooltip and over the hotbar when the player tries. |

Each player is checked on their own, so one player may already use the sword while another can't.

## Mobs

```json
{
  "type": "mob",
  "title": "No creepers until the walls stand",
  "entities": "minecraft:creeper",
  "biome": "#minecraft:is_forest",
  "unlock": [ { "type": "flag", "key": "mypack:walls_built" } ],
  "replace_with": "minecraft:zombie"
}
```

| Field | Default | What it does |
| --- | --- | --- |
| `entities` | required | An entity id, a `#tag` or a list. |
| `dimension`, `biome`, `structure` | anywhere | Only there. |
| `despawn_existing` | `true` | Also removes such mobs that are already in the world, now and when their chunks load. |
| `block_spawners` | `false` | Also stops monster spawners and trial spawners. |
| `replace_with` | none | A mob that spawns instead. |

A mob lock stops natural spawns, patrols, structure mobs and reinforcements while no player within 128 blocks meets
`unlock`. It never removes a mob that has a name, is tamed, on a lead or ridden by a player, Storybound's NPCs and
bosses, or a mob the story spawned itself with `spawn_entity`, so a lock on pillagers doesn't stop your own raid.

## Places

```json
{
  "type": "place",
  "title": "The Nether waits for the portal quest",
  "dimension": "minecraft:the_nether",
  "unlock": [ { "type": "quest", "quest": "mypack:portal", "state": "completed" } ],
  "message": "mypack.rule.nether_locked"
}
```

| Field | Default | What it does |
| --- | --- | --- |
| `dimension`, `biome`, `structure` | at least one | The place. With `dimension` and a biome or a structure, only that biome or structure in that dimension. |
| `mode` | `barrier` | `barrier`: the player can't travel to the dimension and is pushed back out of the biome or the structure. `hazard`: the player can go in, but pays for it. |
| `effects` | none | In `hazard` mode, effects while inside: `{ "effect": "minecraft:wither", "amplifier": 0, "duration": 3 }`. |
| `damage` | `0` | In `hazard` mode, damage every second while inside (2 is one heart). |
| `message` | a default line | Shown over the hotbar when the player is stopped or warned. |

![A village behind a place lock: the player walks up the road and is pushed back with the rule's message](images/features/locked-structure.webp){ loading=lazy }

## Loot

A loot rule changes what chests, loot tables and mobs give:

```json
{
  "type": "loot",
  "title": "A map in every shipwreck",
  "operation": "add",
  "structure": "#minecraft:shipwreck",
  "item": "minecraft:map",
  "chance": 0.5,
  "once": "player"
}
```

| Field | Default | What it does |
| --- | --- | --- |
| `operation` | `add` | `add` puts `item` in. `replace` swaps the items in `target` for `item`. `remove` takes the items in `target` out. |
| `tables` | any chest | Loot tables (`minecraft:chests/simple_dungeon`). Without `tables` and `entities`, any chest. |
| `entities` | none | Mobs whose drops change: an id, a `#tag` or a list. |
| `dimension`, `biome`, `structure` | anywhere | Only where the chest or the mob is. |
| `item`, `min_count`, `max_count` | none, `1`, `1` | For `add` and `replace`: the item and how many. |
| `components` | none | The item's data: enchantments, a name and so on. In the editor, "Copy from main hand" takes it from the item you hold. |
| `target` | none | For `replace` and `remove`: the items to match. |
| `chance` | `1` | From 0 to 1. |
| `once` | `none` | `player`: once per player at most. `world`: once in the whole world. |
| `conditions` | none | Checked for the player who opens the chest or kills the mob. |

To put one of your documents in chests, give the document its own `loot` instead (see
[Documents in chests](documents-codex.md#documents-in-chests)).
