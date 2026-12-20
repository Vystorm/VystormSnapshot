package at.esoren.vystormsnapshot.ui;

import Vystorm.vystorm_core.panel.*;
import java.util.List;
import org.bukkit.Material;
import org.bukkit.entity.Player;

/** Pure, shared layout for Snapshot screens. Services and viewer state live in SnapshotPanels. Server thread only. */
final class SnapshotPanel {
    /** Describes a panel action and its confirmation policy. Server thread only. */
    record Button(String id, String label, Material icon, String value, boolean danger, boolean confirm, boolean leave,
                  boolean main, String confirmText) {
        Button(String id, String label, Material icon, String value, boolean danger, boolean confirm, boolean leave) {
            this(id, label, icon, value, danger, confirm, leave, false, "");
        }
        /** The screen's main action (1.27.0): drawn as the primary button. */
        Button asMain() { return new Button(id, label, icon, value, danger, confirm, leave, true, confirmText); }
        /** The question of the confirmation instead of the default one (1.27.0). */
        Button asking(String text) { return new Button(id, label, icon, value, danger, confirm, leave, main, text); }
    }
    /** Groups a photo or setting with its available actions. Server thread only. */
    record Row(String id, String title, String subtitle, Material icon, List<Stat> stats, List<Button> buttons, List<Field> fields) {
        Row(String id, String title, String subtitle, Material icon, List<Stat> stats, List<Button> buttons) { this(id, title, subtitle, icon, stats, buttons, List.of()); }
    }
    /** A text field in the detail of the selected row (1.22.0); a change runs {@code action} with the typed text. Server thread only. */
    record Field(String id, String label, String value, int maxLength, String hint, String action) {}
    /** Pairs a statistic with its display label. Server thread only. */
    record Stat(String label, String value) {}
    /** Identifies one selectable camera option. Server thread only. */
    record Option(String id, String label) {}
    /** One camera setting; {@code description} is the line under its name in the settings list. Server thread only. */
    record Choice(String id, String label, String selected, List<Option> options, String description) {
        Choice(String id, String label, String selected, List<Option> options) { this(id, label, selected, options, ""); }
    }
    /** Selects the album tools or photos tab. Server thread only. */
    record AlbumNavigation(boolean tools) {}
    /** Describes a page of panel content. Server thread only. */
    record View(String title, String subtitle, Material icon, List<Row> rows, String selected,
                int page, int pages, String search, List<Choice> choices, List<Button> footer, AlbumNavigation album) {
        View(String title, String subtitle, Material icon, List<Row> rows, String selected, int page, int pages,
             String search, List<Choice> choices, List<Button> footer) {
            this(title, subtitle, icon, rows, selected, page, pages, search, choices, footer, null);
        }
    }
    /** Dispatches actions from the current panel. Server thread only. */
    interface Actions {
        Result run(Player player, String action, String value);
        /** Buttons that hand the player over (picker, prompt) get the panel action itself (1.22.0). */
        default Result run(PanelAction a, String action, String value) { return run(a.player(), action, value); }
    }
    /** Buttons whose handler hands the player over to something else: no refresh after the click. */
    static final java.util.Set<String> HAND_OVER = java.util.Set.of("postcard");

    static Panel render(PanelContext ctx, View view, Actions actions) {
        Panel panel = Panel.page(view.title()).icon(Ui.item(view.icon()))
                .size(view.choices().isEmpty() ? Panel.Size.LARGE : Panel.Size.MEDIUM);
        if (view.subtitle() != null && !view.subtitle().isBlank()) panel.subtitle(view.subtitle());
        if (view.album() != null) {
            AlbumNavigation nav = view.album();
            panel.child(Ui.tabs("album-navigation").lazyTab("photos", ctx.text("panel.photos"))
                    .lazyTab("tools", ctx.text("qol.tools")).lazyTab("hub", ctx.text("qol.hub"))
                    .select(nav.tools() ? "tools" : "photos").onTab((a, tab) -> {
                        if (tab.equals("hub")) {
                            a.closeAndThen(p -> actions.run(p, "hub", ""));
                            return Result.ok();
                        }
                        return change(a, actions, "album-tab", tab);
                    }));
            if (nav.tools()) {
                for (Button button : view.footer()) panel.child(button(ctx, button, actions));
                return panel;
            }
        }
        if (view.search() != null) panel.child(Ui.input("search", ctx.text("panel.search")).value(view.search()).maxLength(200)
                .search((a, value) -> change(a, actions, "search", value)));
        if (!view.choices().isEmpty()) {
            // camera settings: one row each on Vystorm Screens (Core 0.66.0 list layout)
            Ui.Section settings = Ui.section(ctx.text("panel.camera-settings")).list().id("settings");
            for (Choice choice : view.choices()) {
                Ui.Select select = Ui.select(choice.id(), choice.label()).value(choice.selected())
                        .onChange((a, value) -> change(a, actions, choice.id(), value));
                for (Option option : choice.options()) select.option(option.id(), option.label());
                if (!choice.description().isBlank()) select.tooltip(choice.description());
                settings.child(select);
            }
            panel.child(settings);
        } else if (view.rows().isEmpty()) panel.child(Ui.text(ctx.text("panel.empty")).id("empty"));
        else {
            Row chosen = view.rows().stream().filter(r -> r.id().equals(view.selected())).findFirst().orElse(view.rows().getFirst());
            Ui.ListView list = Ui.list("entries").items(view.rows(), row -> Ui.listItem(row.id(), row.title())
                            .subtitle(row.subtitle()).icon(Ui.item(row.icon())))
                    .selected(chosen.id()).grow(2).onSelect((a, value) -> change(a, actions, "select", value));
            Ui.Box detail = Ui.col().gap(8).grow(3).child(Ui.heading(chosen.title()).level(2));
            Ui.Kv stats = Ui.kv().id("details");
            // 1.27.0: rows without a value (a location the photographer keeps private) are left out
            for (Stat stat : chosen.stats()) if (stat.value() != null && !stat.value().isBlank()) stats.row(stat.label(), stat.value());
            detail.child(stats);
            for (Field field : chosen.fields()) detail.child(Ui.input(field.id(), field.label()).value(field.value()).maxLength(field.maxLength())
                    .placeholder(field.hint()).tooltip(field.hint()).onChange((a, value) -> change(a, actions, field.action(), value)));
            // 1.27.0: only the first action of a photo is the primary button, the others stay quiet
            boolean first = true;
            for (Button button : chosen.buttons()) {
                boolean main = first && !button.danger();
                if (!button.danger()) first = false;
                detail.child(button(ctx, main ? button.asMain() : button, actions));
            }
            panel.child(Ui.row().gap(8).children(list, detail));
        }
        if (view.pages() > 1) {
            panel.child(Ui.badge(ctx.text("panel.page", "page", view.page() + 1, "pages", view.pages())).id("page"));
            panel.footer(Ui.button("previous").label(ctx.text("collections.previous")).icon(Ui.item(Material.ARROW)).ghost()
                    .disabled(view.page() == 0).onClick(a -> change(a, actions, "page", Integer.toString(view.page() - 1))),
                    Ui.button("next").label(ctx.text("collections.next")).icon(Ui.item(Material.ARROW)).ghost()
                    .disabled(view.page() + 1 >= view.pages()).onClick(a -> change(a, actions, "page", Integer.toString(view.page() + 1))));
        }
        if (view.album() == null) for (Button button : view.footer()) panel.footer(button(ctx, button, actions));
        return panel;
    }

    private static Ui.Button button(PanelContext ctx, Button spec, Actions actions) {
        Ui.Button button = Ui.button(spec.id()).label(spec.label()).icon(Ui.item(spec.icon()));
        // 1.27.0: primary only for the screen's main action; other actions plain, ways to other screens ghost
        if (spec.danger()) button.danger(); else if (spec.main()) button.primary(); else if (spec.leave()) button.ghost();
        if (spec.confirm()) button.confirm(spec.label(), !spec.confirmText().isBlank() ? spec.confirmText()
                : ctx.text(spec.id().equals("delete") ? "collections.delete-confirm"
                : spec.id().startsWith("print") ? "panel.print-confirm" : "panel.confirm"));
        return button.onClick(a -> {
            if (HAND_OVER.contains(spec.id())) return actions.run(a, spec.id(), spec.value());
            if (spec.leave()) { a.closeAndThen(p -> actions.run(p, spec.id(), spec.value())); return Result.ok(); }
            return change(a, actions, spec.id(), spec.value());
        });
    }

    private static Result change(PanelAction a, Actions actions, String key, String value) {
        Result result = actions.run(a.player(), key, value);
        a.refresh();
        return result;
    }
}
