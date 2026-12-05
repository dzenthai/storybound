# Features

What Storybound can do, shown in the game. The newest features come first. Each one links to the part of the guide
that explains how to use it.

## New in 0.3.0

### The story that comes with the mod

Storybound now comes with a story of its own for vanilla Minecraft, the prologue "Iron Heart". A new world asks
"Story: Yes / No"; with Yes, the player starts 150–200 blocks from a village, and the story begins. It is made with the
editor like any other story: open it in Dev Mode to see how it is built, or change it.

See [The story that comes with the mod](README.md#the-story-that-comes-with-the-mod).

### Tips over the hotbar

A small card over the hotbar tells the player what they need right now, with the key they have bound for it, and goes
as soon as they press it. The story shows its own with `show_tip`; Storybound's own say which key opens the journal,
the Codex or the boss pages the first times there is something new; a tracked quest's hints come up as cards too. A
card waits for a dialogue window or a scene to end, and stands above subtitles rather than waiting for them.

![A tip card over the hotbar: the sneak key and what sneaking is for](images/tips.png){ loading=lazy }

See [Tips](logic.md#tips).

### Talks with several NPCs

A dialogue can have more NPCs than the one the player talks to: others standing nearby join in. Each speaker turns to
the one they speak to, the camera films the two, and a wide shot shows everyone. When one of them is not there, their
lines are skipped.

![A council of three NPCs: the speaker turns to another, then a wide shot of all of them](images/features/council.webp){ loading=lazy }

See [Several NPCs](dialogues.md#several-npcs).

### Places in the Codex

The Codex has entries for places: villages, biomes, ruins, the Nether. When the player comes to one for the first
time, they can take its photo, and their own shot stands in a frame at the top of the entry.

![The player takes a photo of a village, and it appears at the top of the village's Codex entry](images/features/codex-photo.webp){ loading=lazy }

See [Places and photos](documents-codex.md#places-and-photos).

### World rules

The world follows the story: a sword that can't be used before the smith's quest, creepers that don't come before the
walls stand, a Nether that stays shut until the portal quest, a letter waiting in a shipwreck's chest.

![A locked diamond sword: the player drops it and can't pick it up again, and its tooltip says why](images/features/locked-item.webp){ loading=lazy }

See [World rules](world-rules.md).

### The map as a quest book

The editor's map shows quests the way a quest book does, and a quest's page tells it the way the player plays it: who
gives it, what happens at each stage, and what comes after. New quests grow from the map: from a quest's page, by a
double click on an empty place, or by dragging a quest's port. Everything else is in the library, a workspace of its
own.

![A chapter map of quests and story events with arrows and badges](images/chapters.png){ loading=lazy }

See [The in-game editor](tools.md#the-in-game-editor).

## New in 0.2.0

### Cutscenes

Storybound has its own cutscene engine (`scenes/`): multi-shot camera flights with smooth curves, custom FOV, letterbox
bars, chapter titles, captions, lines with voice-over, sounds, music, fades and actions. A shot can also pause the
camera for a dialogue and continue once the talk is over, while keeping the player invulnerable and nearby mobs calm.

![A multi-shot nighttime cutscene flying over a village with black bars and a chapter title](images/features/cutscene.webp){ loading=lazy }

See [Scenes](scenes.md).

### Cutscenes: anchored to the world

Cutscenes never rely on fixed coordinates. Every shot is placed relative to an anchor — the player, an NPC, an entity,
a waypoint or a structure such as `#minecraft:village` — so the same fly-by works in any generated world, wherever the
structure happens to spawn.

![A daytime cutscene anchored to a village structure, flying smoothly over it with a title](images/features/cutscene-village.webp){ loading=lazy }

See [Scenes](scenes.md#shots).

### Cutscene 3D editor

Build cutscenes directly inside the world without editing coordinates by hand. **3D editor** turns the editor into a
side panel over the live scene: fly the camera directly or adjust `Start`, spline `Via` points and `End` with sliders
or 3D camera handles, tune FOV, roll, easing and transitions, place titles, captions, lines, sounds, music, fades and
camera shake on the timeline, and play back a single shot or the whole scene at once.

![The in-game cutscene camera view playing a scene with the side panel and timeline](images/features/cutscene-editor.webp){ loading=lazy }

See [Scenes in the editor](scenes.md#in-the-editor).

### Event marker

A waypoint with `"marker": "event"` shows three "!" that hop one after another, the middle one first. Use it where
something is happening: a fight, a meeting, a call for help.

![Three hopping "!" over a building, with the waypoint's name and distance](images/features/event-marker.webp){ loading=lazy }

See [Waypoints](waypoints.md).

### Question marker

A waypoint with `"marker": "question"` shows a "?" that shakes and hops now and then. Use it where something is not
known yet: a rumour, a riddle, a place to look into.

![A "?" over a building, shaking now and then](images/features/question-marker.webp){ loading=lazy }

See [Waypoints](waypoints.md).

### Trails: tracks

A trail has no icon. The player finds it on the ground and follows it. Glowing sparks rise from the steps, and only
near the player, so the trail is never seen whole. A trail can be recorded in the editor by walking it, or follow a
creature's real tracks, which show only on soft ground and break off on stone.

![Glowing sparks rising from the steps along a wooden path at night](images/features/tracks.webp){ loading=lazy }

See [Trails](waypoints.md#trails).

### Trails: scent

With `"marker": "scent"`, a trail shows its scent instead of its tracks: wisps of coloured smoke and thin glowing
strands drift along it at chest height, the way it leads, over any ground.

![Wisps and strands drifting along a path through a village](images/features/scent.webp){ loading=lazy }

See [Trails](waypoints.md#trails).

## Since 0.1.0

### Dialogues

NPCs talk with a cinematic camera, subtitles and answers to choose from. What they say can depend on quests, items,
reputation and anything else the story keeps track of.

![A dialogue with a village elder](images/dialogue.webp){ loading=lazy }

See [Dialogues and NPCs](dialogues.md).

### Journal

Quests, documents and the Codex live in the Adventure Menu, styled as a book.

![The journal with a quest open](images/journal.webp){ loading=lazy }

See [Quests](quests.md) and [Documents, Codex and bosses](documents-codex.md).

### NPCs

Any mob can become an NPC, with a name, a dialogue and lines it says when players come near.

![Villagers in a hall, each with chatter of its own over its head](images/npcs.webp){ loading=lazy }

See [Dialogues and NPCs](dialogues.md).

### Search areas

A waypoint with a radius is an area to search, as in The Witcher, with its edge drawn near the player.

![A search area with its edge drawn on the ground](images/waypoints.webp){ loading=lazy }

See [Waypoints](waypoints.md).

## Credits

The villages in these clips and screenshots are from
[Epic Structures: Villages](https://modrinth.com/datapack/epic-structures-villages) by ATi.
