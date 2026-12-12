# Storybound guide for modpack authors

Storybound lets you add a story to a modpack: quests, NPCs who talk, letters and books the player can read, a Codex
of creatures, bosses and waypoints. You write the story as JSON files or build it in the in-game editor. The server
runs the story, and players follow it in the Adventure Menu (the J key), on the HUD and in dialogue screens.

![Talking to the elder: the camera switches between the speakers](images/dialogue.webp)

Install the mod on the server and on every client.

| Page | What it covers |
| --- | --- |
| [Logic](logic.md) | Flags and variables, parties, and the "when, if, then" rules behind everything: triggers, conditions, actions, story events |
| [Quests](quests.md) | Stages, objectives, rewards, difficulty, time limits, hints |
| [Dialogues](dialogues.md) | Conversations, which mobs are NPCs, the camera, speech bubbles |
| [Documents, Codex and bosses](documents-codex.md) | Books and letters, the Journal, Codex entries, boss records |
| [Waypoints](waypoints.md) | Waypoints for quests and places, map mods, markers in the world |
| [Scenes](scenes.md) | Cutscenes placed against the world, and the camera view that sets them |
| [World rules](world-rules.md) | Items, mobs and places locked until the story allows them, and changes to loot |
| [Texts and languages](languages.md) | Translation keys, language files, long texts |
| [Tools](tools.md) | The editor, commands, finding out why something did not happen, checking a story without playing, settings |
| [Integrations](integrations.md) | KubeJS, JEI, Cutscene API, map and camera mods, Easy NPC |
| [Resource packs](resource-packs.md) | Changing how the Adventure Menu, documents and waypoint markers look |

## Getting started

1. Install Storybound (NeoForge 1.21.1, or Forge 1.20.1: see [below](#minecraft-1201-forge)) and start the game once. This creates the story folder,
   `config/storybound/`, with an empty story and four blank documents.
2. Try a scenario first (see below). Play it, then open it in the editor to see how it is made: press J, then click
   Dev Mode.
3. Write your own files in the story folder and run `/reload`. If something is wrong, `/storybound debug validate`
   lists the problems. They are also written to the log and to `logs/storybound-validation.txt`.

## The story that comes with the mod

Storybound comes with a story of its own for vanilla Minecraft. When you create a world, the Game tab has
**Story: Yes / No** under "Allow Commands" (Yes by default). With Yes, the world plays the mod's story, and the
player starts 150–200 blocks from a village. If there is no village nearby, or it is all water around it, the player
starts where Minecraft puts them. You can turn the story on or off later with
`/gamerule storyboundStory true|false`; the starting point only changes for a new world. Worlds made before, and
dedicated servers, start with it off.

The story is made for one player. On a server where several people play it, the characters it brings into the world
(Brann, the guests of the feast) appear once for the whole world, so only the first player to reach them gets the
scene; the others' quests wait for a character who is already busy with someone else.

When a world with the story starts, the story is copied into your story folder (`config/storybound/vanilla/`), so you
can open it in the editor and change it; the world plays your copy. A copy already there is never replaced. In a
world without the story, the stories list has **⬇ Install**, or run `/storybound story install vanilla`.

## Trying a scenario

A new story folder is empty, so nothing happens in the game until you write something. To see how a feature works, an
operator can install a small ready-made story, called a scenario:

```
/storybound debug scenario <name>     install a scenario, reload and start it next to you
/storybound debug scenario clear      remove all scenarios
```

Once a scenario starts, the chat tells you what to do. Its files go into your story folder under the namespace
`scenario` (for example `dialogues/scenario/campfire/`). Open them, read them and copy what you need into your own
story. `clear` removes only the scenario files and leaves yours alone.

Play the fights in survival mode. In creative, hostile mobs ignore you.

| Scenario | What you will see |
| --- | --- |
| `tips` | A tip over the hotbar asks you to sneak and goes when you do. A voice then talks in subtitles, and the card stands above them. The quest's hints come up as cards too, and while one is on the screen, J opens the quests' tab. Run `/storybound_client tips reset` first to see Storybound's own tips again. |
| `campfire` | Brann the golem tells you a story in subtitles. When monsters attack, he stops to fight and then picks the story up again ("So. Where was I..."). He comments on your kills, and if a fight starts while you are choosing an answer, he asks the question again afterwards. |
| `dimensions` | Reach a Nether fortress and come back. The pinned quest has waypoints in the Overworld, the Nether and the End. Each one shows only in its own dimension, and the quest tracker names the dimensions where the others are. |
| `duel` | Ataman Grom comes for you and taunts you in subtitles all through the fight, and you answer him. Your hits don't stop the talk, and when he falls he has last words. |
| `places` | A waypoint leads you to the nearest village. When you walk in, the village opens in the Codex and a card offers a photo: press H, frame the shot and click, and it stands at the top of the village's entry. Then a diary waits in one of the village's chests. |
| `raid` | On the next night three raiders come with a "!" marker, and a quest asks you to drive them all off. Raids come back, but not more often than every two minutes of play: the story event has a cooldown. The quest counts only the raiders the event spawned, and only when none of them is left nearby. |
| `council` | Captain Rowan holds a council with two more NPCs. Each speaker turns to the one they speak to, the camera films the two, and a wide shot shows everyone. Remove the Iron Guard (`/kill @e[tag=scenario_council_golem]`) and talk again: his lines are skipped. |
| `rules` | You get a golden sword, but a world rule seals it: you can't swing or use it, and its tooltip says why. Kill a zombie without it and the seal is gone. Play it in survival: creative passes every lock. |
| `scene` | A scene of three shots plays at once: the camera circles you with black bars and a chapter title, comes close for a line, then glides up and away. You can't move or skip it, and nothing can hurt you meanwhile. The quest waits for its end. |
| `reputation` | Hilda the baker remembers how you treat her. Praise raises her opinion of you and rudeness lowers it. Help her fight off the husks within a minute and it goes up even more; fail and it drops. You see it change as stars and skulls on the HUD. |
| `village` | A waypoint leads you to the nearest village. There every villager becomes an NPC with a name from a list. Smiths chat about their work, about three in ten grown-ups become guards, and the mod picks one villager as Elder Miron, whom the waypoint then follows. His conversation has choices that give quests (zombies at night, bread to hand in, a lamb in a search area, a dragon hunt across three stages) and an old map that costs 5 emeralds. You also start with a letter, a reward to claim in the Journal, Codex entries for eight mobs and pages for four bosses. |

## Where files go

A story is a folder inside `config/storybound/` with a `project.json` file in it. Everything that belongs to the
story lives in that folder, and you can keep several stories side by side.

Each part of a story (a quest, a dialogue, an NPC) is one JSON file. The folder it is in tells Storybound what kind
of thing it is, and its path becomes its id:

```
config/storybound/
  README.txt
  my_story/
    project.json                                 the story's settings
    quests/mypack/wolf_hunt.json                 the quest mypack:wolf_hunt
    quests/wolf_hunt.json                        the quest storybound:wolf_hunt
    dialogues/  npc_bindings/  phrases/  documents/  codex/  bosses/  waypoints/
    events/  flags/  migrations/  scripts/  scenes/  music/  world_rules/
    chapters/  dialogue_layouts/  kubejs/        written by the editor
    lang/en_us.json  lang/ru_ru.json             short texts
    texts/en_us/mypack/elder_letter.sbt          long texts, such as letters
  scenarios/                                     installed scenarios
```

A file outside a namespace folder, like `quests/wolf_hunt.json`, gets the namespace `storybound`. The `kubejs/` folder
only appears when KubeJS is installed.

Only enabled stories are loaded. Put `"enabled": false` in `project.json` to keep a story out of the game. Two loaded
stories can't use the same id.

You can also ship the same files in a datapack, under `data/<namespace>/storybound/<kind>/`, and the texts in a
resource pack, under `assets/<namespace>/lang/` and `assets/<namespace>/storybound/texts/<language>/`. When a file in
the story folder has the same id as one in a datapack, the one in the story folder is used.

On a dedicated server the story folder is on the server. In singleplayer it is in your own game folder.

Ids use lowercase letters, digits and `_ . - /`. When you write a logic type without a namespace, Storybound assumes
its own: `"type": "flag"` means `"type": "storybound:flag"`. Types added by other mods need their namespace.

## Schemas for your editor

The `schemas/` folder of the repository has a JSON schema for every kind of file. In VS Code, copy
`schemas/vscode-settings.example.json` into your workspace settings, and you get completion, descriptions and error
marks as you type. The in-game editor builds its forms from the same schemas.

## project.json

```json
{
  "title": "Wolves of the North",
  "source_language": "en_us",
  "languages": ["en_us", "ru_ru"],
  "difficulty": { "style": "stars" },
  "track_given_quests": true
}
```

| Key | What it does |
| --- | --- |
| `title` | The story's name, shown in the editor's list of stories. |
| `enabled` | Whether the story is loaded. On unless set to `false`. |
| `source_language` | The language you write the story in. The editor shows it under texts that are not translated yet. |
| `languages` | The languages you can edit in the editor. |
| `namespace` | The namespace the editor gives new nodes. It is `storybound` until you set it. |
| `difficulty` | How quests show their difficulty. See [Quests](quests.md#difficulty). |
| `track_given_quests` | Pins every new quest to the HUD when the player gets it, unless five quests are pinned already. On unless set to `false`. See [Quests](quests.md#pinned-quests). |
| `spawn` | Where a new world's player starts: `{ "structure": "#minecraft:village", "distance": 175 }` puts them `distance` blocks from the nearest such structure, give or take a seventh of it (150–200 here), on dry land, facing it. `search_radius` (chunks, 100 by default) is how far to look. Without one, or with no structure found, the player starts where Minecraft puts them. Only a new world, only the main story's or the first loaded story's. |

In the editor, the languages and the namespace are on the top bar. The other settings are under ⚙ Settings next to
them.

## Turning parts of the mod off

You can switch off any part of the mod in `config/storybound-common.toml`: `modules.quests`, `journal`, `codex`,
`bosses`, `waypoints` and `dialogues`. A part that is switched off does nothing in the game, and its tab disappears
from the Adventure Menu. Its files are still loaded, so the validator keeps checking them. Other settings are listed
in [Tools](tools.md#settings).

## Minecraft 1.20.1 (Forge)

The Forge 1.20.1 version has the same features and reads the same story files. Where the two games differ:

- Items in 1.20.1 keep their extra data in an NBT tag, not in data components. In a story file, an item's
  `"components"` (in `give_item`, quest rewards, world rules and bosses) is that tag written as JSON, the same data
  that `/give` takes in braces on 1.20.1:

  ```json
  { "item": "minecraft:iron_sword", "components": { "display": { "Name": "{\"text\":\"Brann's sword\"}" }, "Damage": 10 } }
  ```

  In the editor, "Copy from main hand" writes it for you. Items with components in a story written for 1.21 have to
  be rewritten this way.
- A document item outside the story's own files carries its id in the same tag. In a loot table it is the
  `set_nbt` function with `{StoryboundDocument:"mypack:x"}`; in KubeJS it is
  `Item.of('storybound:document', '{StoryboundDocument:"mypack:x"}')`.
- Wolves have no variants. The trial spawner and the music discs `creator` and `precipice` do not exist yet.
- Some tags came after 1.20.1: the entity tags `#minecraft:zombies`, `#minecraft:illager` and `#minecraft:undead`,
  and the item tag `#minecraft:chest_armor`. `#minecraft:raiders` and `#minecraft:skeletons` are there.
- The mod's settings have no screen in the game. Edit `config/storybound-common.toml` and
  `config/storybound-client.toml` instead (see [Settings](tools.md#settings)).
- KubeJS is version 6 (2001.6 or newer, with Architectury API). Scripts use the same `StoryboundEvents` as in
  [Integrations](integrations.md#kubejs).

## Credits

The villages in the clips and screenshots of this guide are from
[Epic Structures: Villages](https://modrinth.com/datapack/epic-structures-villages) by ATi.
