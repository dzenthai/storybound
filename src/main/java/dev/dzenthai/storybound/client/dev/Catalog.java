package dev.dzenthai.storybound.client.dev;

import dev.dzenthai.storybound.client.ScrollBar;
import dev.dzenthai.storybound.client.SmoothScroll;
import dev.dzenthai.storybound.client.sound.StorySoundFiles;
import dev.dzenthai.storybound.client.sound.StoryAssets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * The searchable picker of structures, biomes, points of interest, mobs, items (the held one first) and of lists the
 * caller makes (logic types, story nodes): popular tags first, then every registry entry. What is typed can also be
 * used as an id as it is ("+ As id"), for modded or unusual ids.
 */
final class Catalog {
    static final int WIDTH = 320;
    static final int HEIGHT = 224;
    private static final int ROW_H = 19;
    /** The list's height: from under the search box to the window's foot. */
    private static final int VIEW = HEIGHT - 44 - 6;

    /**
     * What is picked; {@code LIST} is a list given by the caller (types, story nodes, dialogue nodes). {@code MUSIC} is
     * the sound list with only the game's music: its streamed sounds named as music ({@link #music}).
     */
    enum Kind { STRUCTURE, BIOME, POI, MOB, ITEM, SOUND, MUSIC, ICON, IMAGE, LIST }

    /** A file of the sounds folder that is not a sound, shown with why: picking it says how to fix it. */
    static final String PROBLEM = "@problem:";
    /**
     * A row that is not picked: a section's heading ({@code @section:}), or a muted note under it ({@code @note:}), as
     * the sound list's "The story's sounds" and "Minecraft's and mods' sounds".
     */
    static final String SECTION = "@section:";
    static final String NOTE = "@note:";
    /** The first row while something is chosen: picking it takes the choice away ("No sound"). */
    static final String CLEAR = "@clear";

    private static boolean pickable(Entry entry) {
        return !entry.id().startsWith(SECTION) && !entry.id().startsWith(NOTE);
    }

    /** @param held the stack in the player's hand, components and all (the first entry of the item catalog) */
    record Entry(String id, String label, ItemStack icon, boolean held) {
        Entry(String id, String label, ItemStack icon) {
            this(id, label, icon, false);
        }
    }

    /** The screen the window opens over: the editor, or the scene's camera view. */
    interface Host {
        int hostWidth();

        int hostHeight();

        Font font();

        <T extends net.minecraft.client.gui.components.events.GuiEventListener & net.minecraft.client.gui.components.Renderable
                & net.minecraft.client.gui.narration.NarratableEntry> T add(T widget);

        void focus(EditBox box);

        void rebuild();

        void status(Component text, int color);
    }

    @FunctionalInterface
    interface Callback {
        void picked(Kind kind, Entry entry);
    }

    private boolean open;
    private Component title = Component.empty();
    private Kind kind = Kind.STRUCTURE;
    private String filter = "";
    /** The list's scroll, in pixels, gliding; its bar can be taken. */
    private final SmoothScroll glide = new SmoothScroll();
    private final ScrollBar bar = new ScrollBar();
    private List<Entry> entries = List.of();
    private @Nullable Callback callback;
    /** What the field holds now: marked in the list, and {@link #CLEAR} offered over it. */
    private @Nullable String selected;
    /** Entries already added/active (e.g. a story's languages): highlighted green with a check mark. */
    private Set<String> marked = Set.of();
    /** Subset of {@link #marked} entries that can be removed via an inline ✕ button on the row. */
    private Set<String> removable = Set.of();
    private @Nullable java.util.function.Consumer<Entry> onRemove;

    boolean isOpen() {
        return open;
    }

    void open(Component title, Kind kind, Callback callback) {
        open(title, kind, null, callback);
    }

    /**
     * With what is chosen now ({@code selected}, null or blank for nothing): it is lit and scrolled to, and a first
     * row {@link #CLEAR} takes it away; one not in the list (a sound the game does not know) is shown on top.
     */
    void open(Component title, Kind kind, @Nullable String selected, Callback callback) {
        show(title, kind, callback);
        this.selected = selected == null || selected.isBlank() ? null : selected.trim();
        this.entries = withSelection(entries(kind, Minecraft.getInstance().level));
        if (this.selected != null) {
            glide.setMax(entries.size() * ROW_H - VIEW);
            for (int i = 0; i < entries.size(); i++) {
                if (entries.get(i).id().equals(this.selected) && (i + 1) * ROW_H > VIEW) {
                    // Opened on it: there at once, in the middle.
                    glide.jump(i * ROW_H - (VIEW - ROW_H) / 2.0);
                    break;
                }
            }
        }
    }

    private List<Entry> withSelection(List<Entry> list) {
        if (selected == null) {
            return list;
        }
        List<Entry> out = new ArrayList<>();
        out.add(new Entry(CLEAR, DevUi.str("catalog.clear"), new ItemStack(Items.BARRIER)));
        if (list.stream().noneMatch(entry -> entry.id().equals(selected))) {
            out.add(new Entry(selected, selected, new ItemStack(Items.NOTE_BLOCK)));
        }
        out.addAll(list);
        return out;
    }

    /** A list made by the caller: logic types, story nodes, a dialogue's nodes. */
    void openList(Component title, List<Entry> list, Callback callback) {
        openList(title, list, Set.of(), callback);
    }

    /** A list made by the caller, with {@code marked} ids highlighted green as already chosen. */
    void openList(Component title, List<Entry> list, Set<String> marked, Callback callback) {
        openList(title, list, marked, Set.of(), callback, null);
    }

    /** A list with green {@code marked} ids and an inline ✕ button for {@code removable} ids (keeps the window open). */
    void openList(Component title, List<Entry> list, Set<String> marked, Set<String> removable,
                  Callback callback, @Nullable java.util.function.Consumer<Entry> onRemove) {
        show(title, Kind.LIST, callback);
        this.entries = List.copyOf(list);
        this.marked = Set.copyOf(marked);
        this.removable = Set.copyOf(removable);
        this.onRemove = onRemove;
    }

    /** Replaces the open list's rows and markers without resetting the search box or scroll. */
    void updateList(List<Entry> list, Set<String> marked, Set<String> removable) {
        this.entries = List.copyOf(list);
        this.marked = Set.copyOf(marked);
        this.removable = Set.copyOf(removable);
    }

    private void show(Component title, Kind kind, Callback callback) {
        this.open = true;
        this.title = title;
        this.filter = "";
        this.callback = callback;
        this.kind = kind;
        glide.reset();
        this.selected = null;
        this.marked = Set.of();
        this.removable = Set.of();
        this.onRemove = null;
    }

    void close() {
        open = false;
        DevSoundPreview.stop();
    }

    private int left(Host screen) {
        return (screen.hostWidth() - WIDTH) / 2;
    }

    private int top(Host screen) {
        return (screen.hostHeight() - HEIGHT) / 2;
    }

    private int listTop(Host screen) {
        return top(screen) + 44;
    }

    void addWidgets(Host screen) {
        int left = left(screen);
        int top = top(screen);
        screen.add(Button.builder(Component.literal("✕"), b -> {
            close();
            screen.rebuild();
        }).bounds(left + WIDTH - 22, top + 4, 18, 16).build());
        if (kind == Kind.SOUND || kind == Kind.MUSIC || kind == Kind.ICON || kind == Kind.IMAGE) {
            soundButtons(screen, left, top);
        }

        int searchY = top + 24;
        boolean allowCustom = kind != Kind.LIST;
        EditBox search = new EditBox(screen.font(), left + 8, searchY, allowCustom ? WIDTH - 84 : WIDTH - 16, 16, DevUi.text("catalog.search"));
        search.setMaxLength(128);
        search.setHint(DevUi.text("catalog.search_hint"));
        search.setValue(filter);
        search.setResponder(value -> {
            filter = value;
            glide.reset();
        });
        screen.add(search);
        screen.focus(search);

        if (allowCustom) {
            screen.add(Button.builder(DevUi.text("catalog.custom"), b -> {
                String raw = filter.trim();
                if (!raw.isEmpty()) {
                    // Registry ids default to minecraft:, as in commands.
                    String id = raw.contains(":") || raw.startsWith("#") ? raw : "minecraft:" + raw;
                    pick(screen, new Entry(id, id, new ItemStack(Items.NAME_TAG)));
                }
            }).bounds(left + WIDTH - 72, searchY - 1, 64, 18).build());
        }
    }

    /**
     * The sound list's own buttons, in its title bar: reloading the sounds keeps the window open and lists them again
     * once loaded; the folder opens in the system's file manager.
     */
    private void soundButtons(Host screen, int left, int top) {
        int folderW = 64;
        int reloadW = 76;
        screen.add(Button.builder(Component.literal("📂 ").append(DevUi.text("sound.folder")), b -> {
            java.nio.file.Path folder = kind == Kind.ICON ? StoryAssets.iconFolder()
                    : kind == Kind.IMAGE ? StoryAssets.imageFolder() : StoryAssets.folder();
            try {
                java.nio.file.Files.createDirectories(folder);
                net.minecraft.Util.getPlatform().openPath(folder);
            } catch (java.io.IOException e) {
                screen.status(Component.literal(e.getMessage()), DevUi.BAD);
            }
        }).tooltip(Tooltip.create(DevUi.text("sound.open_folder"))).bounds(left + WIDTH - 24 - folderW, top + 3, folderW, 16).build());
        screen.add(Button.builder(Component.literal("↻ ").append(DevUi.text("sound.refresh")), b -> {
            Kind reloadedKind = kind;
            DevSoundPreview.stop();
            screen.status(DevUi.text("sound.reloading"), DevUi.NEUTRAL);
            Minecraft minecraft = Minecraft.getInstance();
            minecraft.reloadResourcePacks().thenRun(() -> minecraft.execute(() -> {
                if (minecraft.screen != screen) {
                    return;
                }
                if (open && kind == reloadedKind && (reloadedKind == Kind.SOUND || reloadedKind == Kind.MUSIC || reloadedKind == Kind.ICON || reloadedKind == Kind.IMAGE)) {
                    entries = withSelection(entries(reloadedKind, minecraft.level));
                    glide.reset();
                }
                screen.status(reloadedKind == Kind.ICON ? DevUi.text("icon.reloaded", StoryAssets.icons().icons().size())
                        : reloadedKind == Kind.IMAGE ? DevUi.text("image.reloaded", StoryAssets.images().images().size())
                        : DevUi.text("sound.reloaded", StoryAssets.last().sounds().size()), DevUi.OK);
                screen.rebuild();
            }));
        }).tooltip(Tooltip.create(DevUi.text("sound.reload"))).bounds(left + WIDTH - 26 - folderW - reloadW, top + 3, reloadW, 16).build());
    }

    private void pick(Host screen, Entry entry) {
        Callback picked = callback;
        close();
        if (picked != null) {
            picked.picked(kind, entry);
        }
        screen.rebuild();
    }

    /** What the search matches; a section's heading stays over what it found there, and goes with nothing found. */
    private List<Entry> filtered() {
        String query = filter.trim().toLowerCase(Locale.ROOT);
        if (query.isEmpty()) {
            return entries;
        }
        List<Entry> out = new ArrayList<>();
        Entry heading = null;
        for (Entry entry : entries) {
            if (entry.id().equals(CLEAR)) {
                out.add(entry);
            } else if (entry.id().startsWith(SECTION)) {
                heading = entry;
            } else if (pickable(entry) && (entry.label().toLowerCase(Locale.ROOT).contains(query) || entry.id().toLowerCase(Locale.ROOT).contains(query))) {
                if (heading != null) {
                    out.add(heading);
                    heading = null;
                }
                out.add(entry);
            }
        }
        return out;
    }

    /** The window under the widgets; the screen draws the widgets on top. */
    void render(Host screen, GuiGraphics graphics, int mouseX, int mouseY) {
        Font font = screen.font();
        int left = left(screen);
        int top = top(screen);
        graphics.fill(0, 0, screen.hostWidth(), screen.hostHeight(), 0xAA0C0C0C);
        graphics.fill(left - 1, top - 1, left + WIDTH + 1, top + HEIGHT + 1, DevUi.ACCENT);
        graphics.fill(left, top, left + WIDTH, top + HEIGHT, DevUi.PANEL);
        graphics.fill(left, top, left + WIDTH, top + 20, DevUi.BAR);
        graphics.drawString(font, title, left + 8, top + 6, DevUi.ACCENT, false);

        int listTop = listTop(screen);
        List<Entry> shown = filtered();
        int listBottom = listTop + VIEW;
        bar.place(glide, left + WIDTH - 5, listTop, listBottom, VIEW, shown.size() * ROW_H);
        glide.tick();
        graphics.fill(left + 6, listTop - 1, left + WIDTH - 6, listBottom, DevUi.BACKGROUND);
        if (shown.isEmpty()) {
            graphics.drawString(font, DevUi.text(kind == Kind.LIST ? "catalog.empty_list" : "catalog.empty"), left + 14, listTop + 12, DevUi.MUTED, false);
            return;
        }
        // The rows move by the glide, a screen pixel at a time; cut at the list's edges.
        float offset = glide.onScreen();
        int whole = (int) Math.floor(offset);
        graphics.enableScissor(left + 6, listTop - 1, left + WIDTH - 6, listBottom);
        graphics.pose().pushPose();
        graphics.pose().translate(0, whole - offset, 0);
        if (mouseY < listTop || mouseY >= listBottom || ScrollBar.holding()) {
            // Nothing under the mouse is lit outside the list (a row cut by its edge reaches under the search box).
            mouseX = Integer.MIN_VALUE;
        }
        for (int i = whole / ROW_H; i < shown.size(); i++) {
            Entry entry = shown.get(i);
            int y = listTop + i * ROW_H - whole;
            if (y >= listBottom) {
                break;
            }
            if (entry.id().startsWith(SECTION)) {
                graphics.drawString(font, entry.label(), left + 12, y + 7, DevUi.ACCENT, false);
                graphics.fill(left + 12, y + ROW_H - 3, left + WIDTH - 12, y + ROW_H - 2, DevUi.CARD_EDGE);
                continue;
            }
            if (entry.id().startsWith(NOTE)) {
                graphics.drawString(font, font.plainSubstrByWidth(entry.label(), WIDTH - 40), left + 30, y + 5, DevUi.MUTED, false);
                continue;
            }
            boolean canPreview = (kind == Kind.SOUND || kind == Kind.MUSIC) && !entry.id().equals(CLEAR) && !entry.id().startsWith(PROBLEM);
            boolean canRemove = onRemove != null && removable.contains(entry.id());
            boolean hasAction = canPreview || canRemove;
            int actionX = left + WIDTH - 26;
            boolean hoverAction = hasAction && DevUi.inside(mouseX, mouseY, actionX, y, 18, ROW_H);
            boolean hover = DevUi.inside(mouseX, mouseY, left + 8, y, WIDTH - 16, ROW_H);
            boolean chosen = entry.id().equals(selected);
            boolean isMarked = marked.contains(entry.id());
            if (isMarked) {
                graphics.fill(left + 7, y, left + WIDTH - 7, y + ROW_H - 1, hover ? 0xFF2E4326 : 0xFF21301B);
                graphics.fill(left + 7, y, left + 9, y + ROW_H - 1, DevUi.GOOD);
            } else if (hover || chosen) {
                graphics.fill(left + 7, y, left + WIDTH - 7, y + ROW_H - 1, DevUi.ROW_SELECTED);
                if (chosen) {
                    graphics.fill(left + 7, y, left + 9, y + ROW_H - 1, DevUi.ACCENT);
                }
            }
            if (entry.icon().isEmpty()) {
                if (isMarked) {
                    graphics.drawString(font, "✔", left + 13, y + 5, DevUi.GOOD, false);
                }
            } else {
                graphics.pose().pushPose();
                // Keep modal item icons behind tooltips (renderItem adds +150 Z internally).
                graphics.pose().translate(0, 0, -140);
                graphics.renderItem(entry.icon(), left + 10, y + 1);
                graphics.pose().popPose();
            }
            String id = font.plainSubstrByWidth(entry.id(), hasAction ? 102 : 118);
            int idRight = hasAction ? actionX - 4 : left + WIDTH - 12;
            int maxLabelW = Math.max(120, idRight - font.width(id) - 8 - (left + 30));
            String label = font.plainSubstrByWidth(entry.label(), maxLabelW);
            int labelColor = (hover && !hoverAction) ? DevUi.WARN : isMarked ? DevUi.GOOD : chosen ? DevUi.ACCENT : entry.id().equals(CLEAR) ? DevUi.MUTED : DevUi.TEXT;
            graphics.drawString(font, label, left + 30, y + 5, labelColor, false);
            graphics.drawString(font, id, idRight - font.width(id), y + 5, isMarked ? DevUi.GOOD : DevUi.MUTED, false);
            if (canPreview) {
                boolean active = DevSoundPreview.isPlaying(entry.id());
                graphics.fill(actionX, y + 1, actionX + 16, y + ROW_H - 2, hoverAction ? DevUi.ROW_HOVER : DevUi.CARD);
                DevUi.frame(graphics, actionX, y + 1, 16, ROW_H - 3, hoverAction || active ? DevUi.ACCENT : DevUi.CARD_EDGE);
                DevIcons.draw(graphics, active ? "stop" : "play", actionX + 3, y + (ROW_H - DevIcons.SIZE) / 2,
                        active ? DevUi.ACCENT : hoverAction ? DevUi.WARN : DevUi.LABEL);
            } else if (canRemove) {
                graphics.fill(actionX, y + 1, actionX + 16, y + ROW_H - 2, hoverAction ? 0xFF4A2018 : DevUi.CARD);
                DevUi.frame(graphics, actionX, y + 1, 16, ROW_H - 3, hoverAction ? DevUi.BAD : DevUi.CARD_EDGE);
                graphics.drawString(font, "✕", actionX + 5, y + 5, hoverAction ? DevUi.BAD : DevUi.MUTED, false);
            }
        }
        graphics.pose().popPose();
        graphics.disableScissor();
        DevUi.scrollBar(graphics, bar);
    }

    /** Called after the widgets had their chance; a click outside the window closes it. */
    boolean mouseClicked(Host screen, double mouseX, double mouseY) {
        int left = left(screen);
        int top = top(screen);
        if (!DevUi.inside(mouseX, mouseY, left, top, WIDTH, HEIGHT)) {
            close();
            screen.rebuild();
            return true;
        }
        List<Entry> shown = filtered();
        int listTop = listTop(screen);
        int index = (int) Math.floor((mouseY - listTop + glide.shown()) / ROW_H);
        if (mouseY >= listTop && mouseY < listTop + VIEW && index >= 0 && index < shown.size()) {
            int rowY = listTop + index * ROW_H - glide.pixels();
            if (DevUi.inside(mouseX, mouseY, left + 8, rowY, WIDTH - 16, ROW_H)) {
                Entry entry = shown.get(index);
                boolean canPreview = (kind == Kind.SOUND || kind == Kind.MUSIC) && pickable(entry)
                        && !entry.id().equals(CLEAR) && !entry.id().startsWith(PROBLEM);
                if (canPreview && DevUi.inside(mouseX, mouseY, left + WIDTH - 26, rowY, 18, ROW_H)) {
                    DevSoundPreview.toggle(entry.id());
                    return true;
                }
                boolean canRemove = onRemove != null && removable.contains(entry.id());
                if (canRemove && DevUi.inside(mouseX, mouseY, left + WIDTH - 26, rowY, 18, ROW_H)) {
                    onRemove.accept(entry);
                    return true;
                }
                if (pickable(entry)) {
                    pick(screen, entry);
                }
                return true;
            }
        }
        return true;
    }

    /** ESC closes, Enter picks the first match; other keys go to the search box. */
    boolean keyPressed(Host screen, int keyCode) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            close();
            screen.rebuild();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            Entry first = filtered().stream().filter(entry -> pickable(entry) && !entry.id().equals(CLEAR)).findFirst().orElse(null);
            if (first != null) {
                pick(screen, first);
                return true;
            }
        }
        return false;
    }

    /**
     * A sound of the game that is music: streamed, as long tracks are (read while they play rather than loaded whole),
     * and named so ({@code music} or {@code disc} in its id: vanilla's {@code music.*} and {@code music_disc.*}, a mod's
     * {@code music.boss}); a mod's streamed ambience loops are left out. One named otherwise is still taken as an id.
     */
    private static boolean music(ResourceLocation id) {
        return (id.getPath().contains("music") || id.getPath().contains("disc")) && streamed(id);
    }

    /** A sound whose file is streamed: read while it plays rather than loaded whole. */
    private static boolean streamed(ResourceLocation id) {
        net.minecraft.client.sounds.WeighedSoundEvents events = Minecraft.getInstance().getSoundManager().getSoundEvent(id);
        return events != null && events.getSound(net.minecraft.util.RandomSource.create()).shouldStream();
    }

    /** The wheel: three rows a notch, gliding. */
    void scroll(double amount) {
        glide.by(-amount * 3 * ROW_H);
    }

    /**
     * The structures that appear in a dimension, for a waypoint's structure after its dimension.
     */
    static List<Entry> structuresIn(ResourceLocation dimension) {
        return entries(Kind.STRUCTURE, Minecraft.getInstance().level).stream().filter(entry -> structureIn(entry.id(), dimension)).toList();
    }

    /**
     * Whether a structure (or any of a #tag) appears in the dimension. In a world of one's own (the dev mode's usual
     * case) exactly: one of its biomes is one the dimension makes, mods' structures and dimensions too. Else (a server
     * elsewhere: its worldgen is not sent) by vanilla's: the fortress, the bastion and the Nether fossil in the Nether,
     * the End city in the End, the rest above; a mod's not known there is kept everywhere.
     */
    static boolean structureIn(String id, ResourceLocation dimension) {
        // From the world's map the server sent: a mod's structure in a mod's dimension alike.
        return WorldMap.structureFits(id, dimension.toString(), null);
    }

    /**
     * The biomes that can be where a place's parts say: those its dimension makes, and, for a structure, those it
     * stands in; a biome entry a #tag of which any can. Everything when nothing is chosen.
     */
    static List<Entry> biomesFitting(@Nullable String dimension, List<String> structures) {
        return entries(Kind.BIOME, Minecraft.getInstance().level).stream()
                .filter(entry -> WorldMap.biomeFits(entry.id(), dimension))
                .filter(entry -> structures.isEmpty() || structures.stream().anyMatch(structure -> {
                    java.util.Set<String> its = WorldMap.structureIn(structure);
                    return its == null || WorldMap.biomesOf(entry.id()).stream().anyMatch(its::contains);
                }))
                .toList();
    }

    /** The structures that can be in the dimension and in any of the biome entries (each optional). */
    static List<Entry> structuresFitting(@Nullable String dimension, List<String> biomes) {
        return entries(Kind.STRUCTURE, Minecraft.getInstance().level).stream()
                .filter(entry -> WorldMap.structureFits(entry.id(), dimension, biomes)).toList();
    }

    /** How the list names an entry ("Raiders" for #minecraft:raiders); null when the list has no such entry. */
    static @Nullable String label(Kind kind, String id) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) {
            return null;
        }
        for (Entry entry : entries(kind, minecraft.level)) {
            if (entry.id().equals(id)) {
                return entry.label();
            }
        }
        return null;
    }

    /** The world's dimensions, by their names. */
    static List<Entry> dimensions() {
        List<Entry> list = new ArrayList<>();
        List<String> known = WorldMap.dimensions();
        List<String> ids = known.isEmpty() && Minecraft.getInstance().getConnection() != null
                ? Minecraft.getInstance().getConnection().levels().stream().map(key -> key.location().toString()).sorted().toList() : known;
        for (String id : ids) {
            ResourceLocation key = ResourceLocation.tryParse(id);
            String name = key == null ? id : dev.dzenthai.storybound.client.quest.QuestHud.dimensionName(key);
            list.add(new Entry(id, name, new ItemStack(Items.ENDER_EYE)));
        }
        return list;
    }

    private static List<Entry> entries(Kind kind, @Nullable ClientLevel level) {
        List<Entry> list = new ArrayList<>();
        switch (kind) {
            case STRUCTURE -> {
                popular(list, "#minecraft:village", "village", Items.BELL);
                popular(list, "#minecraft:mineshaft", "mineshaft", Items.RAIL);
                popular(list, "#minecraft:ruined_portal", "ruined_portal", Items.OBSIDIAN);
                popular(list, "#minecraft:shipwreck", "shipwreck", Items.OAK_BOAT);
                popular(list, "#minecraft:ocean_ruin", "ocean_ruin", Items.PRISMARINE);
                popular(list, "#minecraft:eye_of_ender_located", "stronghold", Items.ENDER_EYE);
                popular(list, "minecraft:pillager_outpost", "pillager_outpost", Items.CROSSBOW);
                popular(list, "minecraft:ancient_city", "ancient_city", Items.SCULK_SHRIEKER);
                popular(list, "minecraft:trial_chambers", "trial_chambers", Items.TRIAL_KEY);
                popular(list, "minecraft:mansion", "mansion", Items.TOTEM_OF_UNDYING);
                popular(list, "minecraft:monument", "monument", Items.SEA_LANTERN);
                popular(list, "minecraft:fortress", "fortress", Items.BLAZE_ROD);
                popular(list, "minecraft:bastion_remnant", "bastion_remnant", Items.GILDED_BLACKSTONE);
                popular(list, "minecraft:end_city", "end_city", Items.PURPUR_BLOCK);
                popular(list, "minecraft:desert_pyramid", "desert_pyramid", Items.CHISELED_SANDSTONE);
                popular(list, "minecraft:jungle_pyramid", "jungle_pyramid", Items.MOSSY_COBBLESTONE);
                popular(list, "minecraft:swamp_hut", "swamp_hut", Items.CAULDRON);
                popular(list, "minecraft:igloo", "igloo", Items.SNOW_BLOCK);
                popular(list, "minecraft:trail_ruins", "trail_ruins", Items.BRUSH);
                if (WorldMap.known()) {
                    // The server's own structures and tags (a client is not sent them): mods' too; a shortcut above
                    // the server does not have goes.
                    Set<String> known = new java.util.HashSet<>(WorldMap.structures());
                    known.addAll(WorldMap.structureTags().keySet());
                    list.removeIf(entry -> !known.contains(entry.id()));
                    Set<String> listed = new LinkedHashSet<>(list.stream().map(Entry::id).toList());
                    WorldMap.structures().forEach(id -> {
                        if (listed.add(id)) {
                            ResourceLocation key = ResourceLocation.tryParse(id);
                            list.add(new Entry(id, DevUi.humanize(key != null ? key.getPath() : id), new ItemStack(Items.FILLED_MAP)));
                        }
                    });
                } else if (level != null) {
                    Set<String> listed = new LinkedHashSet<>(list.stream().map(Entry::id).toList());
                    level.registryAccess().registry(Registries.STRUCTURE).ifPresent(registry -> sortedIds(registry.keySet()).forEach(id -> {
                        if (listed.add(id.toString())) {
                            list.add(new Entry(id.toString(), DevUi.humanize(id.getPath()), new ItemStack(Items.FILLED_MAP)));
                        }
                    }));
                }
            }
            case BIOME -> {
                popular(list, "#minecraft:is_forest", "forest", Items.OAK_SAPLING);
                popular(list, "#minecraft:is_taiga", "taiga", Items.SPRUCE_SAPLING);
                popular(list, "#minecraft:is_mountain", "mountain", Items.GOAT_HORN);
                popular(list, "#minecraft:is_jungle", "jungle", Items.JUNGLE_SAPLING);
                popular(list, "#minecraft:is_ocean", "ocean", Items.KELP);
                popular(list, "#minecraft:is_badlands", "badlands", Items.TERRACOTTA);
                popular(list, "#minecraft:is_nether", "nether", Items.NETHERRACK);
                if (level != null) {
                    level.registryAccess().registry(Registries.BIOME).ifPresent(registry -> sortedIds(registry.keySet()).forEach(id -> {
                        String key = "biome." + id.getNamespace() + "." + id.getPath();
                        String label = Language.getInstance().has(key) ? Component.translatable(key).getString() : DevUi.humanize(id.getPath());
                        list.add(new Entry(id.toString(), label, new ItemStack(Items.GRASS_BLOCK)));
                    }));
                }
            }
            case POI -> {
                popular(list, "#minecraft:village", "poi_village", Items.BELL);
                popular(list, "#minecraft:acquirable_job_site", "poi_job_site", Items.CRAFTING_TABLE);
                popular(list, "#minecraft:bee_home", "poi_bee_home", Items.BEEHIVE);
                sortedIds(BuiltInRegistries.POINT_OF_INTEREST_TYPE.keySet()).forEach(id -> {
                    // Vanilla points of interest are named with the block that makes them; others by their id.
                    String key = "storybound.dev.catalog.poi." + id.getPath();
                    String label = id.getNamespace().equals("minecraft") && Language.getInstance().has(key)
                            ? Component.translatable(key).getString() : DevUi.humanize(id.getPath());
                    list.add(new Entry(id.toString(), label, new ItemStack(Items.COMPASS)));
                });
            }
            case MOB -> {
                popular(list, "#minecraft:raiders", "raiders", Items.CROSSBOW);
                popular(list, "#minecraft:skeletons", "skeletons", Items.BONE);
                popular(list, "#minecraft:zombies", "zombies", Items.ROTTEN_FLESH);
                popular(list, "#minecraft:illager", "illagers", Items.EMERALD);
                BuiltInRegistries.ENTITY_TYPE.entrySet().stream()
                        .filter(entry -> entry.getValue().getCategory() != MobCategory.MISC || isNpc(entry.getValue()))
                        .sorted(Comparator.comparing(entry -> entry.getKey().location().toString()))
                        .forEach(entry -> list.add(new Entry(entry.getKey().location().toString(),
                                entry.getValue().getDescription().getString(), new ItemStack(Items.SPAWNER))));
            }
            case ITEM -> {
                Player player = Minecraft.getInstance().player;
                ItemStack held = player != null ? player.getMainHandItem() : ItemStack.EMPTY;
                if (!held.isEmpty()) {
                    list.add(new Entry(BuiltInRegistries.ITEM.getKey(held.getItem()).toString(),
                            "✋ " + DevUi.str("catalog.held", held.getHoverName().getString(), held.getCount()), held.copy(), true));
                }
                BuiltInRegistries.ITEM.entrySet().stream()
                        .filter(entry -> entry.getValue() != Items.AIR)
                        .sorted(Comparator.comparing(entry -> entry.getKey().location().toString()))
                        .forEach(entry -> list.add(new Entry(entry.getKey().location().toString(),
                                entry.getValue().getDescription().getString(), new ItemStack(entry.getValue()))));
            }
            case SOUND, MUSIC -> {
                // The story's own sounds first (config/storybound/sounds), then every sound the game knows; for music
                // only its music (Minecraft's music and discs, a mod's music).
                boolean music = kind == Kind.MUSIC;
                // The files that did not make it, and why, so a file dropped in is never just missing.
                for (StorySoundFiles.Problem problem : StoryAssets.last().problems()) {
                    if (!problem.kind().equals("stereo")) {
                        list.add(new Entry(PROBLEM + problem.kind(), "⚠ " + problem.file() + " — " + DevUi.str("sound.short." + problem.kind()),
                                new ItemStack(Items.BARRIER)));
                    }
                }
                Set<String> listed = new LinkedHashSet<>();
                list.add(new Entry(SECTION + "story", DevUi.str(music ? "music.section.story" : "sound.section.story"), ItemStack.EMPTY));
                for (StorySoundFiles.Sound sound : StoryAssets.last().sounds()) {
                    if (listed.add(sound.id())) {
                        list.add(new Entry(sound.id(), sound.label(), new ItemStack(Items.NOTE_BLOCK)));
                    }
                }
                if (listed.isEmpty()) {
                    list.add(new Entry(NOTE + "story", DevUi.str("sound.section.story_empty"), ItemStack.EMPTY));
                }
                list.add(new Entry(SECTION + "game", DevUi.str(music ? "music.section.game" : "sound.section.game"), ItemStack.EMPTY));
                sortedIds(new java.util.HashSet<>(Minecraft.getInstance().getSoundManager().getAvailableSounds())).forEach(id -> {
                    if ((!music || music(id)) && listed.add(id.toString())) {
                        list.add(new Entry(id.toString(), id.getPath(), new ItemStack(Items.JUKEBOX)));
                    }
                });
            }
            case ICON -> {
                // The story's icons, shown as the document's item will show them.
                for (dev.dzenthai.storybound.client.sound.StoryIconFiles.Problem problem : StoryAssets.icons().problems()) {
                    if (!problem.kind().equals("not_16")) {
                        list.add(new Entry(PROBLEM + problem.kind(), "⚠ " + problem.file() + " — " + DevUi.str("icon.short." + problem.kind()),
                                new ItemStack(Items.BARRIER)));
                    }
                }
                list.add(new Entry(SECTION + "icons", DevUi.str("icon.section"), ItemStack.EMPTY));
                Item document = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("storybound", "document"));
                for (dev.dzenthai.storybound.client.sound.StoryIconFiles.Icon icon : StoryAssets.icons().icons()) {
                    ItemStack shown = new ItemStack(document);
                    shown.set(net.minecraft.core.component.DataComponents.CUSTOM_MODEL_DATA, new net.minecraft.world.item.component.CustomModelData(icon.number()));
                    list.add(new Entry(icon.id(), icon.name(), shown));
                }
                if (StoryAssets.icons().icons().isEmpty()) {
                    list.add(new Entry(NOTE + "icons", DevUi.str("icon.section_empty"), ItemStack.EMPTY));
                }
            }
            case IMAGE -> {
                StoryAssets.rescanImages();
                for (dev.dzenthai.storybound.client.sound.StoryImageFiles.Problem problem : StoryAssets.images().problems()) {
                    list.add(new Entry(PROBLEM + problem.kind(), "⚠ " + problem.file() + " — " + DevUi.str("image.short." + problem.kind()),
                            new ItemStack(Items.BARRIER)));
                }
                list.add(new Entry(SECTION + "images", DevUi.str("image.section"), ItemStack.EMPTY));
                for (dev.dzenthai.storybound.client.sound.StoryImageFiles.Image image : StoryAssets.images().images()) {
                    list.add(new Entry(image.id(), image.name() + " (" + image.width() + "×" + image.height() + ")", new ItemStack(Items.PAINTING)));
                }
                if (StoryAssets.images().images().isEmpty()) {
                    list.add(new Entry(NOTE + "images", DevUi.str("image.section_empty"), ItemStack.EMPTY));
                }
            }
            case LIST -> {}
        }
        return list;
    }

    /** Villagers, traders and golems are MISC, but stories talk to them. */
    private static boolean isNpc(EntityType<?> type) {
        return type == EntityType.VILLAGER || type == EntityType.WANDERING_TRADER || type == EntityType.IRON_GOLEM || type == EntityType.SNOW_GOLEM;
    }

    private static void popular(List<Entry> list, String id, String name, Item icon) {
        list.add(new Entry(id, DevUi.str("catalog.popular." + name), new ItemStack(icon)));
    }

    private static List<ResourceLocation> sortedIds(Set<ResourceLocation> ids) {
        return ids.stream().sorted(Comparator.comparing(ResourceLocation::toString)).toList();
    }
}
