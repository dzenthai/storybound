package dev.dzenthai.storybound.core.logic.action;

import dev.dzenthai.storybound.Storybound;
import dev.dzenthai.storybound.core.logic.ActionType;
import dev.dzenthai.storybound.core.logic.LogicRegistries;
import net.minecraftforge.registries.RegistryObject;
import net.minecraftforge.registries.DeferredRegister;

public final class BuiltinActions {
    public static final DeferredRegister<ActionType<?>> REGISTER = DeferredRegister.create(LogicRegistries.ACTION_TYPE_KEY, Storybound.MOD_ID);

    public static final RegistryObject<ActionType<StateActions.SetFlag>> SET_FLAG =
            REGISTER.register("set_flag", () -> new ActionType<>(StateActions.SetFlag.CODEC));
    public static final RegistryObject<ActionType<StateActions.ClearFlag>> CLEAR_FLAG =
            REGISTER.register("clear_flag", () -> new ActionType<>(StateActions.ClearFlag.CODEC));
    public static final RegistryObject<ActionType<StateActions.SetVar>> SET_VAR =
            REGISTER.register("set_var", () -> new ActionType<>(StateActions.SetVar.CODEC));
    public static final RegistryObject<ActionType<StateActions.AddVar>> ADD_VAR =
            REGISTER.register("add_var", () -> new ActionType<>(StateActions.AddVar.CODEC));

    public static final RegistryObject<ActionType<WorldActions.GiveItem>> GIVE_ITEM =
            REGISTER.register("give_item", () -> new ActionType<>(WorldActions.GiveItem.CODEC));
    public static final RegistryObject<ActionType<WorldActions.TakeItem>> TAKE_ITEM =
            REGISTER.register("take_item", () -> new ActionType<>(WorldActions.TakeItem.CODEC));
    public static final RegistryObject<ActionType<WorldActions.PlaySound>> PLAY_SOUND =
            REGISTER.register("play_sound", () -> new ActionType<>(WorldActions.PlaySound.CODEC));
    public static final RegistryObject<ActionType<WorldActions.RunCommand>> RUN_COMMAND =
            REGISTER.register("run_command", () -> new ActionType<>(WorldActions.RunCommand.CODEC));
    public static final RegistryObject<ActionType<SceneActions.RunScript>> RUN_SCRIPT =
            REGISTER.register("run_script", () -> new ActionType<>(SceneActions.RunScript.CODEC));
    public static final RegistryObject<ActionType<WorldActions.Script>> KUBEJS =
            REGISTER.register("kubejs", () -> new ActionType<>(WorldActions.Script.CODEC));
    public static final RegistryObject<ActionType<WorldActions.Notify>> NOTIFY =
            REGISTER.register("notify", () -> new ActionType<>(WorldActions.Notify.CODEC));
    public static final RegistryObject<ActionType<WorldActions.ShowTip>> SHOW_TIP =
            REGISTER.register("show_tip", () -> new ActionType<>(WorldActions.ShowTip.CODEC));

    public static final RegistryObject<ActionType<SceneActions.SpawnEntity>> SPAWN_ENTITY =
            REGISTER.register("spawn_entity", () -> new ActionType<>(SceneActions.SpawnEntity.CODEC));
    public static final RegistryObject<ActionType<SceneActions.Teleport>> TELEPORT =
            REGISTER.register("teleport", () -> new ActionType<>(SceneActions.Teleport.CODEC));
    public static final RegistryObject<ActionType<SceneActions.Effect>> EFFECT =
            REGISTER.register("effect", () -> new ActionType<>(SceneActions.Effect.CODEC));
    public static final RegistryObject<ActionType<SceneActions.Title>> TITLE =
            REGISTER.register("title", () -> new ActionType<>(SceneActions.Title.CODEC));
    public static final RegistryObject<ActionType<SceneActions.Fade>> FADE =
            REGISTER.register("fade", () -> new ActionType<>(SceneActions.Fade.CODEC));
    public static final RegistryObject<ActionType<SceneActions.SoundAt>> SOUND_AT =
            REGISTER.register("sound_at", () -> new ActionType<>(SceneActions.SoundAt.CODEC));
    public static final RegistryObject<ActionType<FlowActions.Wait>> WAIT =
            REGISTER.register("wait", () -> new ActionType<>(FlowActions.Wait.CODEC));
    public static final RegistryObject<ActionType<FlowActions.Schedule>> SCHEDULE =
            REGISTER.register("schedule", () -> new ActionType<>(FlowActions.Schedule.CODEC));

    private BuiltinActions() {}
}
