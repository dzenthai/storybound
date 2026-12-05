# Tools

## The in-game editor

Operators (permission level 2) see a Dev Mode button in the Adventure Menu. It opens an editor that works like the
edit mode of FTB Quests and writes the files in the story folder for you.

Every list in the editor scrolls with the wheel, and each one that runs longer than its window has a thin bar at its
right edge. Without a wheel, drag the bar's thumb, or click its track to jump there.

### The map

![A chapter map of quests and story events with arrows and badges](images/chapters.png)

The map is a quest book: each quest is an icon, placed where you drag it, and a line goes from a quest to the quests
it leads to. Hover over an icon to see its name. Everything else, such as the NPC who gives a quest, its dialogues,
its waypoints and the story events that happen during it, belongs inside the quest and is not on the map; find it
in the 📚 library, where a right click offers what can be made from it (an NPC's dialogue, the quest after a scene). A red ring marks a problem in the quest or in something that belongs to it.

Click a quest to open its page, a window in the middle of the map as in a quest book, as wide and as tall as its
lines need. The page tells the quest the way the player plays it, and the form on the right shows what you click:

- **How the player gets it**: who gives it, what starts it, and which quests come before it;
- **What the player does**: each stage, and under it the story events, dialogues, scenes and markers on that stage.
  Under a story event, one step further in, is what it runs: the scene it plays, the dialogue it starts, the document
  it gives;
- **When it is done**: the reward, what runs after it, and the quest that comes next.

![A quest's page over the map: who gives it, its stages with their events, talks and markers, and the quest after it; the quest's form on the right](images/quest-page.png)

Click any line and the right side shows what you can change in it. Clicking the quest's name opens its own settings,
a stage opens that stage, and "Reward" opens the reward. A dialogue, an event or a marker opens its own form, and
another quest opens its page. The line you clicked stays lit, so you can see what the right side is showing. The
right side shows only what a newcomer changes first: the quest's title, description, type and difficulty, or a stage's
journal line, goals and what comes next. Everything else, the quest's id included, is under **More settings ▸**. Where
something is missing, a line says what to add: "+ How does the player get this quest?", "+ Add a stage",
"+ Add a reward". The **+** at a stage puts something on that stage. It can be a new or an existing story event, which
then waits for the stage, a dialogue or a scene, which then runs when the stage starts, or a marker.
"+ How does the player get this quest?" offers three ways: an NPC gives it in a dialogue (pick one, or make a new NPC;
the dialogue is made for you), it starts on its own (its trigger), or it follows another quest.

A double click on a dialogue or a scene opens its own editor: the dialogue's graph, the scene's camera. A right click
on a line opens a menu: open the dialogue or the scene, watch the scene, take a node off the stage, or remove the link
to a quest before or after this one when that link is written in one of the two quests. When the quest or something
on it has a problem, the first two problems are lines at the top of the page; a click shows the node they are in.
Esc, ✕ or a click on the map closes the page; the quest stays selected, its form on the right, and a second Esc
takes that off too. The stage map of a quest is still in its right-click menu on the map, under "Inside the
quest".

Hover over a quest to highlight its lines and dim everything else. To make the quest after one:

- on its page, click **+ Quest after this one** at the end of "When it is done": a new quest (it opens next) or an
  existing one;
- double-click an empty place of the map: a new quest there, following the selected quest if one is selected;
- drag the quest's ● port onto another quest to make that one follow, or onto an empty place for a new quest there.

An empty chapter shows a faded quest with a **+** in the middle of the map, where the axes cross: click it for the
first quest. A right-click on the
canvas makes a quest that follows nothing.

### Chapters

The strip on the left lists the chapters, as in FTB Quests: ★ is all quests, then each chapter by its number, ◌
the quests in no chapter, and + makes a new chapter. Hover over the strip to see the names. The open chapter's number
and name are in the top bar.

### The top bar

The top bar uses small icons, and hovering over one shows what it does:

- ← goes back, and ↶ ↷ undo and redo;
- 🌐 is the language you are writing in. "Add a language…" in its menu lists the story's languages first, in green,
  and the rest of Minecraft's under them, with a search; ✕ removes a language of the story that has no texts yet;
- ⚙ opens the story's settings, languages and namespace;
- in the middle, one button switches between the quest map and the library: it says **📚 Library** on the map and
  **📜 Story** in the library (Ctrl+F opens the library at its search);
- on the map, 👤 shows a player's progress (quests they don't know yet are dimmed, the others are marked as done,
  at a stage or failed);
- on the right, 🔒 opens the restrictions and 📦 the loot rules (see [World rules](world-rules.md)), and ⚠ lists the
  problems.

Until you open your first quest, a line at the bottom of the map says how it works.

### Moving around and keys

- Drag an empty place of the map (or hold the middle button) to move it, and turn the wheel to zoom.
- When the map has moved far away, an arrow at its edge points back to the start; click it or press Home.
- Shift+click adds a quest to the selection, and Shift+drag on an empty place selects every quest in a box. Drag
  one of them to move them all.
- Delete or Backspace deletes what is selected. Ctrl+Z undoes, Ctrl+Y or Ctrl+Shift+Z redoes.
- Enter in a text field saves it. Esc takes off one thing at a time: the text field, then the selection or the open
  page, and last closes the editor.
- Ctrl+F opens the library at its search.

### Stories

The stories list shows every story in the story folder. You can create a story, rename it, turn it on or off, and
delete it. A deleted story is moved to `config/storybound/.deleted/`, so nothing is lost. The story that comes with
the mod shows as **⬇ Install** until it is in your story folder; its switch is the world's `storyboundStory` game rule.

### The library and problems

The library is a workspace of its own beside the map: shelves on the left, the shelf's list in the middle, and the
picked definition's form on the right, the same form as on the map. It keeps everything that is not a quest on the
map:

- **Characters**: NPCs and bosses, each with the dialogues and phrases it speaks listed under it;
- **Dialogues**: dialogues and phrases, with the names of the characters who speak them;
- **Events outside quests**: story events that no quest is linked with or waits for, such as milestones and
  reactions to the world;
- **Markers**, **Scenes**, **Codex**, **Documents** and **Scripts**;
- **Everything**: every definition, quests included.

The box at the top searches the open shelf by title or id. Lines that nothing uses are marked "unused". Click a line
and its form opens on the right; its links at the bottom of the form say where it is used and what it uses. A double
click opens its own editor: a dialogue its graph, a scene its camera, a world rule its page, a quest its page on the
map. Right-click a line for what can be made from it, "On the map" for a quest, duplicate and delete. **+ New** makes
a definition of the shelf's kind right there and opens its form; on a shelf with several kinds it asks which. Esc
takes off the selection, and then goes back to the map.

The problems list shows what the validator found. Click a problem to go to its node: in the library while it is open,
on the map for a quest.

### The inspector

The panel on the right is a form for the selected definition, built from the JSON schemas. It shows every field and
the "when, if, then" lists with every type, including types added by other mods. Pickers help you choose items, mobs,
structures, biomes, quests, dialogues and more.

Position fields have 📍 (where you are standing) and 🎯 (click a place in the world). Uuid fields have 🎯 (click an
entity).

Quick tests let you try a definition right away: start or complete a quest, start a dialogue, give yourself a
document, teleport to a waypoint, or run a script.

### Other parts of the editor

- Long texts, such as documents, Codex sections and boss lore and tactics, open in a text window with the markup at
  hand. A document can be previewed on its real reading screen before you save it.
- Relationships and schedules: "❤ Relationship scale" on an NPC creates a number for each player
  (`<namespace>:rep/<npc>`). After that, adding an action offers "+10 / -10", and adding a condition offers "at least
  20 / at most -20". Conditions also offer "by day / in the evening / at night" for an NPC's schedule.
- Double-click a quest to look inside it: what starts it, a column for each stage with its objectives and everything
  the stage touches (dialogues, documents, waypoints, scripts, NPC lines, story events), and what follows. Click
  anything to go to it.
- Dialogues open as graphs of their own: see [Dialogues in the editor](dialogues.md#in-the-editor).
- A quest that an NPC gives shows the NPC's dialogues before, during and after the quest, with "+ New" to write a
  missing one.
- Scripts of vanilla commands are nodes of their own (see [Scripts in the editor](logic.md#scripts-in-the-editor)).
  Where KubeJS is installed, every KubeJS handler your scripts register also shows as a block, with arrows to what
  runs it and what it leads to, and "New file" writes a script from a template.
- Texts are written in the language you are editing, with the source language shown next to them.

When you save, the definition is checked first. If it is invalid, the save is refused and you are told why. Otherwise
the file is written the way you wrote it: your field order and formatting are kept, and files you didn't touch are
left alone. You don't need to run `/reload`.

## Commands

All commands need permission level 2, except `party`.

```
/storybound flag get|clear <players> <key> [scope]
/storybound flag set <players> <key> <true|false> [scope]
/storybound var get|clear <players> <key> [scope]
/storybound var set <players> <key> <value> [scope]
/storybound var add <players> <key> <amount> [scope]
/storybound debug trigger fire <id> <players>
/storybound document give <players> <document> [count]
/storybound document open|mark_read <players> <document>
/storybound quest state <players> <quest> <unknown|active|completed|failed>
/storybound quest stage <players> <quest> <stage>
/storybound quest reset <players> <quest>
/storybound quest track <players> [quest]
/storybound quest list <player>
/storybound dialogue start <players> <dialogue> [speaker]
/storybound dialogue stop <players>
/storybound debug npc <entity> [unbind]
/storybound debug npc parts
/storybound debug npc part <npc> reset
/storybound codex unlock|lock <players> <entry> [section]
/storybound codex list <player>
/storybound boss unlock <players> <boss> <lore|tactics|rewards>
/storybound boss reset <players> <boss>
/storybound boss info <player> <boss>
/storybound waypoint add <id> <pos> <name> | remove <id> | list <player>
/storybound party create [name]|invite <player>|accept|decline|leave|kick <player>|disband|info
/storybound debug validate
/storybound debug trace on [players] | off | status
/storybound debug [player] | off
/storybound debug scenario <name> | clear
/storybound story install <id> [replace]
/storybound debug dump <player>
/storybound debug export
/storybound debug lang extract [language] | preview [language]
```

These commands also work from command blocks, datapack functions and the NPC actions of other mods, so a story
doesn't need scripts to drive it.

## Finding out why something did not happen

`/storybound debug trace on [players]` writes everything the story does to `logs/storybound-trace.log`, one JSON
object per line. It records which trigger fired, which condition failed and why ("flag mypack:gate is unset, wanted
true", "has 2, wanted 5"), which action ran or failed, changes to quests and objectives, dialogues starting and
ending, and why an NPC didn't talk. `/storybound debug trace off` stops it.

`/storybound debug [player]` shows a player's story live, in a panel on your screen: the dialogue and node they are at,
their active quests with stages and counts, and the last things the story did for them, such as which trigger fired,
which condition failed and why, and which action ran. `/storybound debug off` hides the panel.

Two commands write files you can read instead of watching the game:

- `/storybound debug dump <player>` writes `logs/storybound-dump-<player>.json`: the player's flags in every scope,
  their quests with stages and counters, pinned quests, Codex, bosses, Journal and the dialogue in progress.
- `/storybound debug export` writes `logs/storybound-export.json`: every name a story can use. That includes all
  condition, action and trigger types (also those added by other mods), the script handlers, every definition id,
  quests with their stages and objectives, dialogue nodes, Codex sections, and both declared and undeclared flags.

## Checking the story

Every time the data loads, Storybound checks the story. It reports files that don't parse, quests, stages, dialogues,
documents, Codex entries and bosses that are named somewhere but don't exist, problems in dialogue graphs (nodes that
can't be reached, links to missing nodes), problems in quest structure, undeclared flags, script handlers that nothing
registers, and more.

The report goes to the log and to `logs/storybound-validation.txt` and `logs/storybound-validation.json`, where each
problem comes with its file and, when known, the missing field. Operators get a line in chat when they join while
there are errors. `/storybound debug validate` runs the check again.

### In your language

`/storybound_client validate`, run on a client, lists every translation missing in the language the game is set to,
texts still written directly in the JSON, long texts that only exist in English, and document styles that no resource
pack provides. The list is written to `logs/storybound-client-validation.txt`.

### Without playing, for CI

Start the modpack's server with `-Dstorybound.validate`. It loads the story together with every mod of the pack,
writes `logs/storybound-validation.json` (or the file you name, as in `-Dstorybound.validate=report.json`) and stops.
The exit code is 1 when there are errors and 0 otherwise. `-Dstorybound.folder=<path>` checks a different story
folder, such as the one in your repository. The server folder needs an accepted `eula.txt`.

```
java -Dstorybound.validate -Dstorybound.folder=../story -jar server.jar nogui
```

## Renaming after release: migrations

Players' saves store ids. If you rename a quest, a stage, a flag or a dialogue after people have started playing, add
a migrations file, `migrations/<name>.json`. Progress is moved to the new ids when the server starts, after a
`/reload`, and when a player joins.

```json
// config/storybound/my_story/migrations/renames.json
{
  "quests": { "mypack:hunt": "mypack:wolf_hunt" },
  "stages": { "mypack:wolf_hunt": { "start": "find_tracks" } },
  "objectives": { "mypack:wolf_hunt": { "0": "wolves" } },
  "flags": { "mypack:met_elder": "mypack:elder_met" }
}
```

You can rename `flags`, `quests`, `events`, `dialogues`, `npc_bindings`, `documents` (including document items in
inventories), `notes`, `codex`, `bosses` and `waypoints`. `stages` and `objectives` are renamed inside a quest, and
`codex_sections` inside a Codex entry, which you name by its new id.

Running a migration again changes nothing. If the new id already has progress, that progress is kept. A rename whose
old id still exists is ignored, and the validator tells you. Keep the file for as long as old saves may be around.
Ids inside scheduled actions and inside other mods' items are not rewritten.

When you rename a node in the editor, it writes the migration for you.

## Settings

`config/storybound-common.toml`, on the server:

| Key | Default | What it does |
| --- | --- | --- |
| `modules.quests`, `journal`, `codex`, `bosses`, `waypoints`, `dialogues` | `true` | Turns parts of the mod on or off. |
| `party.copyStateOnLeave` | `true` | A player who leaves a party keeps a copy of the party's progress. |
| `actions.commandPermissionLevel` | `2` | The permission level that `run_command` and scripts run at. |
| `dialogues.maxDistance` | `8.0` | Walking farther than this from the NPC interrupts the dialogue. |
| `dialogues.interruptOnDamage` | `true` | Taking damage interrupts the dialogue. |
| `dialogues.rightClickTalks` | `false` | Right-click also talks to NPCs, not only the Talk key. |
| `camera.allowed` | `true` | Whether dialogues may move players' cameras. |
| `detection.seenRadius`, `seenAngle`, `seenTicks` | `24`, `45`, `20` | What "seen" means: the distance, half the field of view, and the time the creature has to stay in view. |
| `detection.killCreditRadius` | `48` | Party members this close share a kill. |

`config/storybound-client.toml`, for each player:

| Key | Default | What it does |
| --- | --- | --- |
| `hud.size` | `0` | The size of Storybound's HUD (the observation bar, the quest tracker, waypoint markers). `0` follows Minecraft's GUI scale, and each step from -3 to 3 makes it one screen pixel bigger or smaller. |
| `hud.questTracker`, `questTrackerCorner`, `questTrackerOffsetY` | `true`, `TOP_RIGHT`, `70` | The pinned quests on the HUD and where they are shown. The offset leaves room for a minimap. |
| `hud.reputationCorner` | `TOP_LEFT` | The corner where your standing with an NPC shows, as stars or skulls. |
| `hud.menuOpened` | `false` | Set by itself once the Adventure Menu has been opened. Until then, a tip says which key opens it. |
| `hud.tips` | `true` | Tip cards over the hotbar: Storybound's own tips, the story's, and quest hints. |
| `hud.tipsLearned`, `tipsShown` | empty | Set by themselves: which of Storybound's own tips you have learned, and how many times the others have shown. `/storybound_client tips reset` empties them. |
| `dialogue.textSpeed` | `45` | Characters per second. `0` shows the whole line at once. |
| `dialogue.thinkPause` | `1.0` | How long the NPC's thinking pause is, from 0 to 2 times the normal length. |
| `dialogue.speechBubbles` | `true` | Shows other players' dialogue lines over their heads. |
| `waypoints.untrackedQuestWaypoints` | `HIDE` | What to do with waypoints of quests that aren't pinned: `HIDE`, `DIM` or `SHOW`. |
| `waypoints.markers`, `markerScale`, `markerOpacity` | `true`, `1.0`, `1.0` | Markers in the world, their size and their opacity. |
| `waypoints.areaRings` | `true` | Draws the edge of search areas on the ground near you. Trails are drawn either way. |
| `waypoints.edgeArrows` | `TRACKED` | Which markers get an arrow at the edge of the screen while you look away: `TRACKED` (the tracked quest's), `ALL` or `NEVER`. |
| `camera.enabled`, `camera.disableWith` | `true`, `[]` | The dialogue camera, and the ids of mods that keep it off. |
| `camera.floating` | `true` | While a line plays, the mouse turns the dialogue camera a little and the cursor hides. |
