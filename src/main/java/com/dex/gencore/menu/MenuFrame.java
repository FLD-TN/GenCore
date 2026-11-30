package com.dex.gencore.menu;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.config.Cfg;
import com.dex.gencore.gui.Gui;
import com.dex.gencore.gui.Icons;
import com.dex.gencore.util.Text;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;

/**
 * The main menu (6 rows, slots 0-53). Column 0: tabs of the open group, column 1: separators (the selected row
 * lit), columns 2-8 of rows 0-4: content, 49: previous page, 51: next page, footer slots 47, 48, 50, 52
 * (50 = the information item), 53: switch group (left = next, right = previous). Changing tab, page or group
 * redraws the same inventory and only retitles it.
 */
public final class MenuFrame extends Gui {

    /** Default frame: T = tabs (6), | = separators (6), O = content (5 x 7 = 35), F = footer (4), < > = pages, G = group. */
    static final java.util.List<String> DEFAULT_FRAME = java.util.List.of(
            "T|OOOOOOO", "T|OOOOOOO", "T|OOOOOOO", "T|OOOOOOO", "T|OOOOOOO", "T|FF<F>FG");
    static int[] TAB_SLOTS = {0, 9, 18, 27, 36, 45};
    static int[] SEPARATORS = {1, 10, 19, 28, 37, 46};
    static int[] FOOTER = {47, 48, 50, 52};
    static int PREV = 49;
    static int NEXT = 51;
    static int SWITCH = 53;
    private static int[] CONTENT_SLOTS = defaultContent();

    private static int[] defaultContent() {
        int[] out = new int[35];
        for (int i = 0; i < 35; i++) out[i] = (i / 7) * 9 + 2 + i % 7;
        return out;
    }

    /**
     * {@code frame.layout} of menu.yml: where the tabs, separators, content area, footer, page arrows and group
     * button go. The content area must stay 35 slots (5 x 7) so every tab's layout fits; a wrong frame is reported
     * and the default one is used.
     */
    static void loadFrame(Cfg menu, java.util.logging.Logger log) {
        java.util.List<String> lines = menu.list("frame.layout");
        if (lines.isEmpty()) lines = DEFAULT_FRAME;
        com.dex.gencore.gui.Layout l = com.dex.gencore.gui.Layout.of(lines, 9, 6);
        if (l.count('T') != 6 || l.count('|') != 6 || l.count('O') != 35 || l.count('F') != 4 || l.count('<') != 1
                || l.count('>') != 1 || l.count('G') != 1 || lines.size() != 6) {
            log.warning("[menu.yml] frame.layout needs 6 lines with 6 T, 6 |, 35 O, 4 F, one < > G: default frame used");
            l = com.dex.gencore.gui.Layout.of(DEFAULT_FRAME, 9, 6);
        }
        TAB_SLOTS = l.all('T');
        SEPARATORS = l.all('|');
        CONTENT_SLOTS = l.all('O');
        FOOTER = l.all('F');
        PREV = l.slot('<');
        NEXT = l.slot('>');
        SWITCH = l.slot('G');
    }

    private final GenCorePlugin plugin;
    private final List<MenuRegistry.Group> groups;
    private int group;
    private int tab;
    private int page;
    /** The tab drawn last time (told when the viewer leaves it). */
    private MenuTab drawn;
    /** A confirm prompt is open on top: closing the menu for it is not leaving the tab. */
    private boolean suspended;

    public MenuFrame(GenCorePlugin plugin, Player viewer, List<MenuRegistry.Group> groups, int group, int tab) {
        super(viewer);
        this.plugin = plugin;
        this.groups = groups;
        this.group = Math.max(0, Math.min(group, groups.size() - 1));
        this.tab = Math.max(0, tab);
    }

    /** Whether a slot is one of the tab buttons (column of tabs) or the group switch button: navigation, not content. */
    public static boolean navigationSlot(int slot) {
        if (slot == SWITCH) return true;
        for (int s : TAB_SLOTS) if (s == slot) return true;
        return false;
    }

    /** Slot of content index 0-34 (frame.layout of menu.yml), -1 outside. */
    public static int contentSlot(int index) {
        return index < 0 || index >= CONTENT_SLOTS.length ? -1 : CONTENT_SLOTS[index];
    }

    /**
     * A slot number of the default frame (what older tabs and menu.yml use: content columns 2-8 of rows 0-4,
     * footer 46-52) moved to where the configured frame has it.
     */
    static int frameSlot(int slot) {
        int row = slot / 9;
        int col = slot % 9;
        if (slot >= 0 && slot < 45 && col >= 2) return contentSlot(row * 7 + col - 2);
        return switch (slot) {
            case 46 -> SEPARATORS[5];
            case 47 -> FOOTER[0];
            case 48 -> FOOTER[1];
            case 49 -> PREV;
            case 50 -> FOOTER[2];
            case 51 -> NEXT;
            case 52 -> FOOTER[3];
            default -> -1;
        };
    }

    private Cfg gui() {
        return plugin.gui();
    }

    private MenuRegistry.Group currentGroup() {
        return groups.get(group);
    }

    private MenuTab currentTab() {
        List<MenuTab> tabs = currentGroup().tabs();
        if (tabs.isEmpty()) return null;
        tab = Math.max(0, Math.min(tab, tabs.size() - 1));
        return tabs.get(tab);
    }

    public String currentTabId() {
        MenuTab t = currentTab();
        return t == null ? "" : t.id();
    }

    public String currentGroupId() {
        return currentGroup().id();
    }

    @Override
    protected int rows() {
        return 6;
    }

    @Override
    protected String title() {
        MenuTab t = currentTab();
        String over = t == null ? null : t.overrideTitle(viewer);
        String base = t == null ? currentGroup().name() : over != null ? over
                : plugin.menuCfg().str("tab-icons." + key(t.id()) + ".title", t.title(viewer));
        int pages = t == null ? 1 : Math.max(1, t.pages(viewer));
        if (pages > 1) base += Text.fill(gui().str("menu.page-suffix", " (%page%/%pages%)"),
                "page", page + 1, "pages", pages);
        return base;
    }

    @Override
    protected void closed() {
        if (suspended) return;
        if (drawn != null) drawn.left(viewer);
        drawn = null;
    }

    @Override
    protected void draw() {
        MenuTab current = currentTab();
        if (drawn != null && drawn != current) drawn.left(viewer);
        drawn = current;
        List<MenuTab> tabs = currentGroup().tabs();
        ItemStack sep = Icons.filler(Icons.material(gui().str("menu.separator", "GRAY_STAINED_GLASS_PANE"),
                Material.GRAY_STAINED_GLASS_PANE));
        ItemStack lit = Icons.filler(Icons.material(gui().str("menu.separator-selected", "LIME_STAINED_GLASS_PANE"),
                Material.LIME_STAINED_GLASS_PANE));
        for (int i = 0; i < TAB_SLOTS.length; i++) {
            set(SEPARATORS[i], i == tab && current != null ? lit : sep, null);
            if (i >= tabs.size()) continue;
            MenuTab t = tabs.get(i);
            final int index = i;
            set(TAB_SLOTS[i], selected(icon(t), i == tab), click -> {
                Runnable direct = t.direct(viewer);
                if (direct != null) {
                    viewer.closeInventory();
                    direct.run();
                    return;
                }
                if (index == tab) return;
                tab = index;
                page = 0;
                plugin.sounds().click(viewer);
                redraw();
            });
        }
        if (current != null) {
            int pages = Math.max(1, current.pages(viewer));
            page = Math.max(0, Math.min(page, pages - 1));
            Cfg info = plugin.menuCfg().section("tab-info." + key(current.id()));
            if (info != null) {
                set(FOOTER[Math.max(0, Math.min(3, info.integer("footer", 2)))],
                        Icons.of(plugin.menuCfg(), "tab-info." + key(current.id()), Material.BOOK), null);
            }
            Cfg extras = plugin.menuCfg().section("tab-extras." + key(current.id()));
            if (extras != null) {
                for (String s : extras.keys()) {
                    int slot;
                    try {
                        slot = Integer.parseInt(s.trim());
                    } catch (NumberFormatException ex) {
                        continue;
                    }
                    String open = extras.str(s + ".open-tab", "");
                    set(frameSlot(slot), Icons.of(extras, s, Material.BOOK), open.isBlank() ? null : click -> pane().openTab(open));
                }
            }
            current.render(viewer, page, pane());
            if (pages > 1 && current.framePaging(viewer)) {
                if (page > 0) set(PREV, Icons.of(gui(), "menu.prev", Material.ARROW), click -> {
                    page--;
                    redraw();
                });
                if (page + 1 < pages) set(NEXT, Icons.of(gui(), "menu.next", Material.ARROW), click -> {
                    page++;
                    redraw();
                });
            }
        }
        set(SWITCH, switchIcon(), click -> {
            if (groups.size() <= 1) return;
            group = click.isRightClick() ? (group - 1 + groups.size()) % groups.size() : (group + 1) % groups.size();
            tab = 0;
            page = 0;
            plugin.menus().remember(viewer, currentGroupId());
            plugin.sounds().click(viewer);
            redraw();
        });
    }

    /** Tab ids as yaml keys ("shop:generators" -> "shop-generators"). */
    public static String key(String tabId) {
        return tabId.replace(':', '-').replace('+', '-').replace('.', '-');
    }

    /** The tab's own icon, or {@code tab-icons.<id>} of menu.yml (Pika-like tooltips for any tab). */
    private ItemStack icon(MenuTab t) {
        String path = "tab-icons." + key(t.id());
        ItemStack own = t.icon(viewer);
        if (!plugin.menuCfg().has(path + ".name")) return own;
        return Icons.of(plugin.menuCfg(), path, own.getType());
    }

    private ItemStack selected(ItemStack icon, boolean on) {
        if (!on) return icon;
        ItemStack copy = icon.clone();
        ItemMeta meta = copy.getItemMeta();
        if (meta != null) {
            meta.setEnchantmentGlintOverride(true);
            copy.setItemMeta(meta);
        }
        return copy;
    }

    private ItemStack switchIcon() {
        List<String> lore = new ArrayList<>(gui().list("menu.switch.lore-top"));
        for (int i = 0; i < groups.size(); i++) {
            lore.add(Text.fill(gui().str(i == group ? "menu.switch.line-selected" : "menu.switch.line",
                    i == group ? "&a✔ &f%name%" : "&7- %name%"), "name", groups.get(i).name()));
        }
        lore.addAll(gui().list("menu.switch.lore-bottom"));
        return Icons.of(Icons.material(gui().str("menu.switch.material", "CLOCK"), Material.CLOCK),
                gui().str("menu.switch.name", "&#FFD166Đổi nhóm menu"), lore);
    }

    /** Redraws and retitles the open inventory. */
    void redraw() {
        refresh();
        if (viewer.getOpenInventory().getTopInventory() == inventory) {
            viewer.getOpenInventory().setTitle(Text.legacy(title()));
        }
    }

    private MenuTab.Pane pane() {
        return new MenuTab.Pane() {
            @Override
            public void content(int index, ItemStack item, Handler handler) {
                if (index < 0 || index >= MenuTab.CONTENT) return;
                set(contentSlot(index), item, handler);
            }

            @Override
            public void footer(int index, ItemStack item, Handler handler) {
                if (index < 0 || index >= FOOTER.length) return;
                set(FOOTER[index], item, handler);
            }

            @Override
            public void slot(int slot, ItemStack item, Handler handler) {
                // slot numbers of the default frame (content columns 2-8 of rows 0-4, footer 46-52) go where the
                // configured frame has them; 49 / 51 are taken back by the page arrows when a tab has several pages
                int real = frameSlot(slot);
                if (real >= 0) set(real, item, handler);
            }

            @Override
            public void confirm(String type, String itemName, String cost, Runnable action) {
                suspended = true;
                boolean asked = com.dex.gencore.gui.ConfirmMenu.ask(plugin, viewer, type, itemName, cost, action, () -> {
                    suspended = false;
                    MenuFrame.this.open();
                }, () -> {
                    suspended = false;
                    if (drawn != null) drawn.left(viewer);
                    drawn = null;
                });
                if (!asked) suspended = false;
            }

            @Override
            public void redraw() {
                MenuFrame.this.redraw();
            }

            @Override
            public MenuTab.SubMenus sub() {
                return new MenuTab.SubMenus() {
                    @Override
                    public void open(com.dex.gencore.gui.Gui gui) {
                        suspended = true;
                        gui.open();
                    }

                    @Override
                    public void back() {
                        MenuFrame.this.open();
                        suspended = false;
                    }

                    @Override
                    public void abandoned() {
                        suspended = false;
                        if (drawn != null) drawn.left(viewer);
                        drawn = null;
                    }
                };
            }

            @Override
            public void page(int p) {
                page = Math.max(0, p);
                MenuFrame.this.redraw();
            }

            @Override
            public void openTab(String tabId) {
                for (int g = 0; g < groups.size(); g++) {
                    List<MenuTab> tabs = groups.get(g).tabs();
                    for (int t = 0; t < tabs.size(); t++) {
                        if (tabs.get(t).id().equals(tabId)) {
                            group = g;
                            tab = t;
                            page = 0;
                            MenuFrame.this.redraw();
                            return;
                        }
                    }
                }
                // a tab of another (hidden) group: open the menu there
                plugin.menus().openTab(viewer, tabId);
            }
        };
    }

    @Override
    protected void clickBottom(int slot, ItemStack item, ClickType click) {
        MenuTab t = currentTab();
        if (t != null) t.clickInventory(viewer, slot, item, click, pane());
    }
}
