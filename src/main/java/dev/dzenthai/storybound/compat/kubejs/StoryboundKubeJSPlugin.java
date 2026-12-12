package dev.dzenthai.storybound.compat.kubejs;

import dev.dzenthai.storybound.core.logic.ScriptHooks;
import dev.latvian.mods.kubejs.KubeJSPlugin;
import dev.latvian.mods.kubejs.script.BindingsEvent;
import dev.latvian.mods.kubejs.script.ScriptType;

/**
 * Entry point listed in {@code kubejs.plugins.txt}. KubeJS loads it only when installed,
 * so nothing outside this package ever touches KubeJS classes.
 */
public class StoryboundKubeJSPlugin extends KubeJSPlugin {
    @Override
    public void init() {
        StoryboundKubeBridge.register();
    }

    @Override
    public void registerEvents() {
        StoryboundJSEvents.GROUP.register();
    }

    @Override
    public void registerBindings(BindingsEvent event) {
        if (event.getType().isServer()) {
            event.add("Storybound", new StoryboundBinding());
        }
    }

    /**
     * After server scripts load: script hooks live as long as those scripts, so the old ones go and the scripts add
     * theirs again.
     */
    @Override
    public void onServerReload() {
        ScriptHooks.clear();
        StoryboundJSEvents.REGISTER_CONDITIONS.post(ScriptType.SERVER, new RegisterConditionsKubeEvent());
        StoryboundJSEvents.REGISTER_ACTIONS.post(ScriptType.SERVER, new RegisterActionsKubeEvent());
    }
}
