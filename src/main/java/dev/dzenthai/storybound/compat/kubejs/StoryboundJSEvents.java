package dev.dzenthai.storybound.compat.kubejs;

import dev.latvian.mods.kubejs.event.EventGroup;
import dev.latvian.mods.kubejs.event.EventHandler;
import dev.latvian.mods.kubejs.event.Extra;

/** The {@code StoryboundEvents} group available to server scripts. */
public interface StoryboundJSEvents {
    EventGroup GROUP = EventGroup.of("StoryboundEvents");

    /** {@code StoryboundEvents.flagChanged('mypack:met_elder', e => ...)}; the id is optional. */
    EventHandler FLAG_CHANGED = GROUP.server("flagChanged", () -> FlagChangedKubeEvent.class)
            .extra(Extra.ID);

    /** {@code StoryboundEvents.customTrigger('mypack:bell_rung', e => ...)}. */
    EventHandler CUSTOM_TRIGGER = GROUP.server("customTrigger", () -> CustomTriggerKubeEvent.class)
            .extra(Extra.ID);

    /** {@code StoryboundEvents.questStateChanged('mypack:wolf_hunt', e => e.newState === 'completed' && ...)}. */
    EventHandler QUEST_STATE_CHANGED = GROUP.server("questStateChanged", () -> QuestChangedKubeEvent.class)
            .extra(Extra.ID);

    /** {@code StoryboundEvents.questStageChanged('mypack:wolf_hunt', e => e.newStage ...)}. */
    EventHandler QUEST_STAGE_CHANGED = GROUP.server("questStageChanged", () -> QuestChangedKubeEvent.class)
            .extra(Extra.ID);

    /** {@code StoryboundEvents.dialogueStarted('mypack:elder', e => ...)}; the id is optional. */
    EventHandler DIALOGUE_STARTED = GROUP.server("dialogueStarted", () -> DialogueKubeEvent.class)
            .extra(Extra.ID);

    /** {@code StoryboundEvents.dialogueEnded('mypack:elder', e => e.aborted ? ... : ...)}, also for interrupted dialogues. */
    EventHandler DIALOGUE_ENDED = GROUP.server("dialogueEnded", () -> DialogueKubeEvent.class)
            .extra(Extra.ID);

    /** {@code StoryboundEvents.npcInteract('mypack:elder', e => Storybound.dialogues(e.player).start('mypack:elder_night', e.entity))}; the binding id is optional. */
    EventHandler NPC_INTERACT = GROUP.server("npcInteract", () -> NpcInteractKubeEvent.class)
            .extra(Extra.ID);

    /** {@code StoryboundEvents.codexUnlocked('mypack:drowner', e => e.section ...)}; once per opened section; the id is optional. */
    EventHandler CODEX_UNLOCKED = GROUP.server("codexUnlocked", () -> CodexKubeEvent.class)
            .extra(Extra.ID);

    /** {@code StoryboundEvents.bossDefeated('mypack:drowned_king', e => e.first && ...)}; once per credited player; the id is optional. */
    EventHandler BOSS_DEFEATED = GROUP.server("bossDefeated", () -> BossKubeEvent.class)
            .extra(Extra.ID);

    EventHandler PARTY_JOINED = GROUP.server("partyJoined", () -> PartyKubeEvent.class);
    EventHandler PARTY_LEFT = GROUP.server("partyLeft", () -> PartyKubeEvent.class);

    /** Posted after server scripts load: {@code e.add('mypack:is_night', ctx => ctx.level.isNight())}. */
    EventHandler REGISTER_CONDITIONS = GROUP.server("registerConditions", () -> RegisterConditionsKubeEvent.class);

    /** Posted after server scripts load: {@code e.add('mypack:pay_bribe', ctx => ...)}. */
    EventHandler REGISTER_ACTIONS = GROUP.server("registerActions", () -> RegisterActionsKubeEvent.class);
}
