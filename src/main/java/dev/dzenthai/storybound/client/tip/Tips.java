package dev.dzenthai.storybound.client.tip;

import com.mojang.blaze3d.platform.InputConstants;
import dev.dzenthai.storybound.client.HudChrome;
import dev.dzenthai.storybound.client.ScreenFadeOverlay;
import dev.dzenthai.storybound.client.StoryboundClient;
import dev.dzenthai.storybound.client.StoryboundClientConfig;
import dev.dzenthai.storybound.client.UiPalette;
import dev.dzenthai.storybound.client.codex.CodexPhotoPrompt;
import dev.dzenthai.storybound.client.dev.DevFrameCapture;
import dev.dzenthai.storybound.client.dialogue.ClientDialogue;
import dev.dzenthai.storybound.client.dialogue.DialogueHud;
import dev.dzenthai.storybound.client.menu.AdventureMenu;
import dev.dzenthai.storybound.client.menu.AdventureMenuScreen;
import dev.dzenthai.storybound.client.menu.MenuTheme;
import dev.dzenthai.storybound.client.menu.MenuThemes;
import dev.dzenthai.storybound.client.scene.ClientScene;
import dev.dzenthai.storybound.core.logic.action.TipStage;
import dev.dzenthai.storybound.core.state.QuestProgress;
import dev.dzenthai.storybound.module.dialogue.DialogueDefinition.Presentation;
import dev.dzenthai.storybound.module.quest.QuestDefinition;
import dev.dzenthai.storybound.module.quest.QuestHints;
import dev.dzenthai.storybound.module.quest.QuestRegistries;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.Util;
import dev.dzenthai.storybound.platform.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraftforge.client.event.InputEvent;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * Tip cards over the hotbar, one at a time ({@link TipQueue}): the mod's own, which teach the keys of the Adventure
 * Menu ({@link Own}), the story's ({@code show_tip}), and quest hints as they come up. A card waits while a dialogue
 * in its window, a scene, the Codex photo prompt or a screen is up, and stands over a talk's subtitles rather than
 * waiting for it to end. It goes once the player does what it says: presses its key, or
 * opens the tab it is about. While a card about a tab is in sight, the Adventure Menu's key opens that tab.
 */
public final class Tips {
    /** The mod's own tips: each teaches the key to a part of the Adventure Menu, the first times it gets something new. */
    enum Own {
        MENU("menu", null, null, "storybound.tip.menu"),
        JOURNAL("journal", AdventureMenu.JOURNAL, StoryboundClient.OPEN_JOURNAL, "storybound.tip.journal"),
        CODEX("codex", AdventureMenu.CODEX, StoryboundClient.OPEN_CODEX, "storybound.tip.codex"),
        BOSSES("bosses", AdventureMenu.BOSSES, StoryboundClient.OPEN_BOSSES, "storybound.tip.bosses");

        final String id;
        final @Nullable ResourceLocation tab;
        final @Nullable KeyMapping key;
        final String text;

        Own(String id, @Nullable ResourceLocation tab, @Nullable KeyMapping key, String text) {
            this.id = id;
            this.tab = tab;
            this.key = key;
            this.text = text;
        }

        /** The tab's own key when the player has bound one, else the Adventure Menu's. */
        KeyMapping keyShown() {
            return key != null && !key.isUnbound() ? key : StoryboundClient.OPEN_MENU;
        }
    }

    /** How many times one of the mod's own tips shows before it counts as learned anyway. */
    static final int SHOWS = 3;
    private static final int TEXT_W = 200;
    private static final int MAX_LINES = 3;
    private static final int PAD = 7;
    private static final int LINE = 10;
    /** The card's bottom over the hotbar, the hearts, the armour and the line above them (the action bar). */
    private static final int BOTTOM = 76;
    /** Room between a talk's subtitles and the card over them. */
    private static final int GAP = 6;
    /** The highest the card goes, on a small screen with tall subtitles. */
    private static final int TOP = 4;

    /**
     * A card: an optional heading (a hint's quest), the words, the key it is about ({@code keyName}, a key mapping's
     * name), the tab the Adventure Menu's key opens while it is in sight, the own tip it is, if one, and the quest or
     * stage it belongs to, if one: it goes once that is over.
     */
    record Tip(@Nullable Component heading, Component text, @Nullable String keyName, @Nullable ResourceLocation tab,
               @Nullable Own own, @Nullable TipStage stage) {}

    private static final TipQueue<Tip> QUEUE = new TipQueue<>();
    /** The own tips put in line this session: each at most once a session, so a new item does not nag every time. */
    private static final Set<Own> OFFERED = new HashSet<>();
    /** The hints that came up as a card this session: each once. */
    private static final Set<String> HINTS_SHOWN = new HashSet<>();
    private static Set<String> hints = Set.of();
    private static boolean hintsSynced;
    private static int journalItems = -1;
    private static int bossPages = -1;

    private Tips() {}

    // --- What puts cards in line --------------------------------------------------------------------------------------

    /** A tip the story shows ({@code show_tip}), belonging to the quest or stage whose start showed it, if any. */
    public static void story(Component text, Optional<String> key, Optional<TipStage> stage) {
        if (!enabled()) {
            return;
        }
        String keyName = key.orElse(null);
        QUEUE.offer("story:" + keyName + ":" + text.getString(), new Tip(null, text, keyName, tabOf(keyName), null, stage.orElse(null)));
    }

    /**
     * The quests were synced: a card whose quest or stage is over goes, waiting or shown (a stage entered and left while
     * a dialogue or a scene held the card). Checked on each sync rather than when the card comes, since the sync of the
     * stage's start and the card may come in either order.
     */
    public static void stagesChanged(Map<ResourceLocation, QuestProgress> quests) {
        QUEUE.removeIf(tip -> tip.stage() != null && !tip.stage().holds(quests.get(tip.stage().quest())));
    }

    /** Some quest is active (the quests were synced): the Adventure Menu's tip, until the player has opened it. */
    public static void questsChanged(boolean anyActive) {
        if (anyActive) {
            own(Own.MENU);
        }
    }

    /** The journal was synced: a document, a note or a book more than before is new to the player. */
    public static void journalChanged(int items) {
        if (journalItems >= 0 && items > journalItems) {
            own(Own.JOURNAL);
        }
        journalItems = items;
    }

    /** A Codex entry was unlocked after the first sync. */
    public static void codexUnlocked() {
        own(Own.CODEX);
    }

    /** The boss pages were synced: one more than before is new. */
    public static void bossesChanged(int pages) {
        if (bossPages >= 0 && pages > bossPages) {
            own(Own.BOSSES);
        }
        bossPages = pages;
    }

    /**
     * The objective hints that show now (keys of {@link QuestHints#key}): one that came up for a pinned quest becomes
     * a card, once a session; one that went takes its card away. The first list after joining is how things stand,
     * not news: it makes no card.
     */
    public static void hintsChanged(Set<String> shown, List<ResourceLocation> pinned) {
        Set<String> before = hints;
        hints = Set.copyOf(shown);
        for (String key : before) {
            if (!shown.contains(key)) {
                QUEUE.remove("hint:" + key);
            }
        }
        if (!hintsSynced) {
            hintsSynced = true;
            return;
        }
        if (!enabled()) {
            return;
        }
        // On the quests' tab the hint is in sight already.
        boolean seen = onTab(AdventureMenu.QUESTS);
        for (ResourceLocation quest : pinned) {
            QuestDefinition definition = QuestRegistries.QUESTS.clientStore().getOrNull(quest);
            if (definition == null) {
                continue;
            }
            for (QuestDefinition.Stage stage : definition.stages()) {
                for (int o = 0; o < stage.objectives().size(); o++) {
                    List<QuestDefinition.Hint> list = stage.objectives().get(o).hints();
                    for (int h = 0; h < list.size(); h++) {
                        String key = QuestHints.key(quest, stage.id(), stage.objectiveId(o), h);
                        if (!shown.contains(key) || before.contains(key) || HINTS_SHOWN.contains(key)) {
                            continue;
                        }
                        // A hint the full line has no room for may come up the next time it shows.
                        if (seen || QUEUE.offer("hint:" + key, new Tip(definition.title().asComponent(),
                                list.get(h).text().asComponent(), null, AdventureMenu.QUESTS, null, null))) {
                            HINTS_SHOWN.add(key);
                        }
                    }
                }
            }
        }
    }

    private static void own(Own own) {
        if (!enabled() || learned(own) || OFFERED.contains(own)) {
            return;
        }
        // The player is looking at that tab right now: nothing to teach.
        if (own.tab != null && onTab(own.tab)) {
            learn(own);
            return;
        }
        if (QUEUE.offer("own:" + own.id, new Tip(null, Component.translatable(own.text), null, own.tab, own, null))) {
            OFFERED.add(own);
        }
    }

    // --- What takes them away -----------------------------------------------------------------------------------------

    /** The Adventure Menu was opened: its tip is learned. */
    public static void menuOpened() {
        QUEUE.removeIf(tip -> tip.own() == Own.MENU);
    }

    /** A tab of the Adventure Menu came up: its own tip is learned, and the quests' tab takes the hints' cards away. */
    public static void tabOpened(ResourceLocation tab) {
        for (Own own : Own.values()) {
            if (tab.equals(own.tab)) {
                learn(own);
                QUEUE.removeIf(tip -> tip.own() == own);
            }
        }
        if (tab.equals(AdventureMenu.QUESTS)) {
            QUEUE.removeIf(tip -> tip.heading() != null);
        }
    }

    /** A key pressed in the world: a story tip about that key goes, whether in sight or still waiting. */
    public static void onKey(InputEvent.Key event) {
        if (event.getAction() == GLFW.GLFW_PRESS && Minecraft.getInstance().screen == null) {
            InputConstants.Key pressed = InputConstants.getKey(event.getKey(), event.getScanCode());
            QUEUE.removeIf(tip -> {
                KeyMapping mapping = mapping(tip.keyName());
                return mapping != null && mapping.isActiveAndMatches(pressed);
            });
        }
    }

    /** A mouse button pressed in the world: as {@link #onKey}. */
    public static void onMouse(InputEvent.MouseButton.Pre event) {
        if (event.getAction() == GLFW.GLFW_PRESS && Minecraft.getInstance().screen == null) {
            InputConstants.Key pressed = InputConstants.Type.MOUSE.getOrCreate(event.getButton());
            QUEUE.removeIf(tip -> {
                KeyMapping mapping = mapping(tip.keyName());
                return mapping != null && mapping.isActiveAndMatches(pressed);
            });
        }
    }

    // --- Time and sight -----------------------------------------------------------------------------------------------

    public static void tick() {
        if (!enabled()) {
            QUEUE.clear();
            return;
        }
        QUEUE.update(Util.getMillis(), free(), entry -> {
            if (entry.tip().own() != null) {
                shown(entry.tip().own());
            }
        });
    }

    /** The tab the Adventure Menu's key opens now: the one the card in sight is about, or null for the last used. */
    public static @Nullable ResourceLocation menuTab() {
        TipQueue.Entry<Tip> current = QUEUE.current();
        return current != null && free() ? current.tip().tab() : null;
    }

    /**
     * Whether a card may be in sight: nothing else holds the screen. A talk in subtitles does not: the player plays on
     * through it, and the card stands over the subtitles ({@link #bottom}).
     */
    private static boolean free() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && mc.level != null && mc.player.isAlive() && mc.screen == null && !mc.options.hideGui
                && !(ClientDialogue.isActive() && ClientDialogue.presentation() == Presentation.SCREEN)
                && !ClientScene.playing() && !ScreenFadeOverlay.isActive()
                && !CodexPhotoPrompt.isActive() && !DevFrameCapture.isActive();
    }

    /** How far above the screen's bottom the card's bottom stands: over the hotbar, or over a talk's subtitles. */
    private static int bottom() {
        int rise = DialogueHud.talkRise();
        return rise > 0 ? Math.max(BOTTOM, rise + GAP) : BOTTOM;
    }

    public static void render(GuiGraphics graphics, DeltaTracker deltaTracker) {
        TipQueue.Entry<Tip> current = QUEUE.current();
        float alpha = QUEUE.alpha();
        if (current == null || alpha < 0.05f || !free()) {
            return;
        }
        Tip tip = current.tip();
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        MenuTheme theme = MenuThemes.INSTANCE.theme();

        KeyMapping mapping = tip.own() != null ? tip.own().keyShown() : mapping(tip.keyName());
        Component key = mapping == null || mapping.isUnbound() ? null : mapping.getTranslatedKeyMessage();
        // A key the player has not bound: a line saying where to bind it, instead of a key.
        Component unbound = mapping != null && mapping.isUnbound()
                ? Component.translatable("storybound.tip.unbound", Component.translatable(mapping.getName())) : null;

        int keyW = key == null ? 0 : font.width(key) + 7;
        int textX = keyW == 0 ? 0 : keyW + 6;
        List<FormattedCharSequence> lines = cut(font, font.split(tip.text(), TEXT_W), MAX_LINES);
        List<FormattedCharSequence> notes = unbound == null ? List.of() : font.split(unbound, TEXT_W);
        int textW = 0;
        for (FormattedCharSequence line : lines) {
            textW = Math.max(textW, font.width(line));
        }
        for (FormattedCharSequence line : notes) {
            textW = Math.max(textW, font.width(line));
        }
        int headingW = tip.heading() == null ? 0 : Math.min(font.width(tip.heading()), TEXT_W + textX);
        int boxW = Math.max(headingW, textX + textW) + 2 * PAD;
        int headingH = tip.heading() == null ? 0 : LINE + 2;
        int bodyH = Math.max(lines.size() * LINE, key == null ? 0 : 11) + notes.size() * LINE;
        int boxH = PAD + headingH + bodyH + PAD - 1;
        int x = (graphics.guiWidth() - boxW) / 2;
        int y = Math.max(TOP, graphics.guiHeight() - bottom() - boxH);

        int title = HudChrome.faded(theme.hudTitle(), alpha);
        int text = HudChrome.faded(theme.hudText(), alpha);
        graphics.fill(x, y, x + boxW, y + boxH, HudChrome.faded(theme.hudBackground(), alpha));
        HudChrome.goldFrame(graphics, x, y, boxW, boxH, alpha);
        int cy = y + PAD;
        if (tip.heading() != null) {
            String heading = font.plainSubstrByWidth(tip.heading().getString(), boxW - 2 * PAD);
            graphics.drawString(font, heading, x + PAD, cy, title, true);
            cy += headingH;
        }
        if (key != null) {
            HudChrome.goldKeycap(graphics, font, key, x + PAD, cy - 2, keyW, 11, 0xCC000000, alpha);
        }
        for (FormattedCharSequence line : lines) {
            graphics.drawString(font, line, x + PAD + textX, cy, text, true);
            cy += LINE;
        }
        for (FormattedCharSequence line : notes) {
            graphics.drawString(font, line, x + PAD + textX, cy, HudChrome.rgb(UiPalette.IRON, alpha), true);
            cy += LINE;
        }
        HudChrome.goldBar(graphics, x + 1, y + boxH - 2, boxW - 2, 1, QUEUE.left(), alpha);
    }

    /** At most {@code max} lines, the last ending in "…" when there were more. */
    private static List<FormattedCharSequence> cut(Font font, List<FormattedCharSequence> lines, int max) {
        if (lines.size() <= max) {
            return lines;
        }
        List<FormattedCharSequence> kept = new ArrayList<>(lines.subList(0, max - 1));
        StringBuilder last = new StringBuilder();
        lines.get(max - 1).accept((index, style, codePoint) -> {
            last.appendCodePoint(codePoint);
            return true;
        });
        String fitted = font.plainSubstrByWidth(last.toString(), TEXT_W - font.width("…"));
        kept.add(Component.literal(fitted + "…").getVisualOrderText());
        return kept;
    }

    // --- Remembering --------------------------------------------------------------------------------------------------

    private static boolean enabled() {
        return StoryboundClientConfig.INSTANCE.tips.get();
    }

    private static boolean learned(Own own) {
        return own == Own.MENU ? StoryboundClientConfig.INSTANCE.menuOpened.get()
                : StoryboundClientConfig.INSTANCE.tipsLearned.get().contains(own.id);
    }

    private static void learn(Own own) {
        if (own == Own.MENU || learned(own)) {
            return;
        }
        StoryboundClientConfig config = StoryboundClientConfig.INSTANCE;
        List<String> learned = new ArrayList<>(config.tipsLearned.get());
        learned.add(own.id);
        config.tipsLearned.set(learned);
        List<String> shown = new ArrayList<>(config.tipsShown.get());
        shown.removeIf(own.id::equals);
        config.tipsShown.set(shown);
        config.tipsLearned.save();
    }

    /** One of the mod's own tips came into sight: counted, and learned after {@link #SHOWS} times. */
    private static void shown(Own own) {
        StoryboundClientConfig config = StoryboundClientConfig.INSTANCE;
        List<String> shown = new ArrayList<>(config.tipsShown.get());
        shown.add(own.id);
        if (shown.stream().filter(own.id::equals).count() < SHOWS) {
            config.tipsShown.set(shown);
            config.tipsShown.save();
        } else if (own == Own.MENU) {
            shown.removeIf(own.id::equals);
            config.tipsShown.set(shown);
            config.menuOpened.set(true);
            config.menuOpened.save();
        } else {
            learn(own);
        }
    }

    /** Forgets every tip learned or shown, so the mod's own come again ({@code /storybound_client tips reset}). */
    public static void reset() {
        StoryboundClientConfig config = StoryboundClientConfig.INSTANCE;
        config.tipsLearned.set(List.of());
        config.tipsShown.set(List.of());
        config.menuOpened.set(false);
        config.tipsLearned.save();
        OFFERED.clear();
        HINTS_SHOWN.clear();
    }

    /** Called on logout: the line and this session's memory go. */
    public static void clear() {
        QUEUE.clear();
        OFFERED.clear();
        HINTS_SHOWN.clear();
        hints = Set.of();
        hintsSynced = false;
        journalItems = -1;
        bossPages = -1;
    }

    /** Whether the Adventure Menu is open on {@code tab}. */
    private static boolean onTab(ResourceLocation tab) {
        return Minecraft.getInstance().screen instanceof AdventureMenuScreen screen && tab.equals(screen.currentTab());
    }

    private static @Nullable KeyMapping mapping(@Nullable String name) {
        if (name == null) {
            return null;
        }
        for (KeyMapping mapping : Minecraft.getInstance().options.keyMappings) {
            if (mapping.getName().equals(name)) {
                return mapping;
            }
        }
        return null;
    }

    /** The Adventure Menu tab a key of the mod opens, if it is one. */
    private static @Nullable ResourceLocation tabOf(@Nullable String keyName) {
        for (Own own : Own.values()) {
            if (own.key != null && own.key.getName().equals(keyName)) {
                return own.tab;
            }
        }
        return null;
    }
}
