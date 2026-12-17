package at.esoren.vystormsnapshot.command;

import at.esoren.vystormsnapshot.Feature;
import at.esoren.vystormsnapshot.SnapshotPlugin;
import at.esoren.vystormsnapshot.ui.CollectionsMenu;

import Vystorm.vystorm_core.commands.Arg;
import Vystorm.vystorm_core.commands.CommandSpec;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/** Builds the localized snapshot command tree. Server thread only. Internal, not API. */
public final class SnapshotCommand {
    private SnapshotCommand() {}

    private static Arg<String> captureCoordinate(String key, java.util.function.Function<Location, Number> coordinate) {
        return Arg.word(key).suggests((ctx, prefix) -> List.of(ctx.sender() instanceof Player p
                ? coordinate.apply(p.getEyeLocation()).toString() : "0"));
    }

    /**
     * {@code /snapshot} as a Vystorm Core command tree: names, aliases, usage and help come from
     * {@code commands.snapshot.*} in the language files ({@code /schnappschuss galerie}, {@code /相机 相册}); English
     * always works. {@code p} may be {@code null} in tests that only inspect names and help.
     * Internal, not API.
     */
    public static CommandSpec commandSpec(SnapshotPlugin p) {
        return CommandSpec.command("snapshot").aliases("vsnapshot")
                .permission("vystormsnapshot.use")
                .executes(ctx -> { if (ctx.sender() instanceof org.bukkit.entity.Player player) p.openAlbum(player, 0); else ctx.sender().sendMessage("/snapshot help"); })
                .sub("albums", s -> gate(s, p, Feature.COLLECTIONS).playerOnly().arg(Arg.greedy("action").optional().suggests((ctx, prefix) -> CollectionsMenu.suggestActions(prefix)))
                        .executes(ctx -> { if (!p.off(ctx.player(), Feature.COLLECTIONS)) p.collections().command(ctx.player(), ctx.get("action")); }))
                // listed while caption search is on, so that with the album off it can say which switch it needs
                .sub("search", s -> gate(s, p, Feature.SEARCH).playerOnly().arg(Arg.greedy("text"))
                        .executes(ctx -> p.openAlbum(ctx.player(), 0, null, ctx.get("text"))))
                .sub("album", s -> gate(s, p, Feature.ALBUM).playerOnly().arg(Arg.word("world").optional().suggests((ctx, prefix) -> p.albumWorlds(ctx.player())))
                        .executes(ctx -> {
                            String world = ctx.get("world");
                            if (world == null) p.openAlbum(ctx.player(), 0);
                            else p.openAlbum(ctx.player(), 0, world);
                        }))
                .sub("camera", s -> gate(s, p, Feature.CAMERA_MENU).playerOnly().arg(Arg.word("option").optional().suggests((ctx, prefix) -> List.of("swap-menu", "sneak-selfie", "selfie-mode", "like-alerts", "contest-news", "location", "pickup")))
                        .executes(ctx -> { if (ctx.get("option") == null) p.openCameraMenu(ctx.player()); else p.cameraOption(ctx.player(), ctx.get("option")); }))
                .sub("contest", s -> gate(s, p, Feature.CONTEST).executes(ctx -> { if (ctx.sender() instanceof Player viewer) p.openContest(viewer); else p.language().send(ctx.sender(), "contest.start-usage"); })
                        .sub("start", c -> c.permission("vystormsnapshot.admin").arg(Arg.word("hours")).arg(Arg.greedy("theme"))
                                .executes(ctx -> p.contestAdmin(ctx.sender(), "start", ctx.get("hours"), ctx.get("theme"))))
                        .sub("end", c -> c.permission("vystormsnapshot.admin").arg(Arg.word("confirm").optional().suggests((ctx, prefix) -> List.of("confirm")))
                                .executes(ctx -> p.contestAdmin(ctx.sender(), "end", ctx.get("confirm"), null))))
                .sub("gallery", s -> gate(s, p, Feature.GALLERY).playerOnly().arg(Arg.playerName("player").optional())
                        .executes(ctx -> p.gallery(ctx.player(), ctx.get("player")))
                        .sub("release", c -> c.permission("vystormsnapshot.gallery.moderate").arg(Arg.word("map")).executes(ctx -> {
                            try {
                                int map = Integer.parseInt(ctx.get("map"));
                                p.language().send(ctx.sender(), p.gallery().release(map) ? "gallery-released" : "storage-error");
                            } catch (NumberFormatException invalid) { p.language().send(ctx.sender(), "postcard.no-photo"); }
                        })))
                .sub("format", s -> gate(s, p, Feature.BIG_PHOTOS).playerOnly().arg(Arg.word("format").optional().suggests((ctx, prefix) -> p.formats(ctx.player())))
                        .executes(ctx -> {
                            String format = ctx.get("format");
                            p.setFormat(ctx.player(), format == null ? new String[]{"format"} : new String[]{"format", format});
                        }))
                .sub("postcard", s -> gate(s, p, Feature.POSTCARDS).permission("vystormsnapshot.postcard").playerOnly().arg(Arg.playerName("player")).arg(Arg.greedy("text").optional())
                        .executes(ctx -> p.postcard(ctx.player(), ctx.get("player"), ctx.get("text"))))
                .sub("postcards", s -> gate(s, p, Feature.POSTCARDS).permission("vystormsnapshot.postcard").playerOnly().arg(Arg.word("mode").optional().suggests((ctx, prefix) -> List.of("auto", "inbox", "block", "unblock"))).arg(Arg.playerName("sender").optional())
                        .executes(ctx -> { if (ctx.get("mode") == null) p.collectPostcards(ctx.player(), true); else p.postcardMode(ctx.player(), ctx.get("mode"), ctx.get("sender")); }))
                .sub("caption", s -> gate(s, p, Feature.CAPTIONS).playerOnly().arg(Arg.greedy("text").optional())
                        .executes(ctx -> p.caption(ctx.player(), ctx.get("text"))))
                .sub("give", s -> gate(s, p, Feature.ADMIN_PHOTOS).permission("vystormsnapshot.admin").arg(Arg.playerName("player").optional())
                        .executes(ctx -> p.give(ctx.sender(), ctx.get("player"))))
                .sub("capture-form", s -> gate(s, p, Feature.ADMIN_PHOTOS).permission("vystormsnapshot.admin").playerOnly()
                        .executes(ctx -> p.captureForm(ctx.player())))
                .sub("capture", s -> gate(s, p, Feature.ADMIN_PHOTOS).permission("vystormsnapshot.admin")
                        .arg(Arg.word("world").suggests((ctx, prefix) -> p.worldNames()))
                        .arg(captureCoordinate("x", Location::getX)).arg(captureCoordinate("y", Location::getY)).arg(captureCoordinate("z", Location::getZ))
                        .arg(captureCoordinate("yaw", Location::getYaw)).arg(captureCoordinate("pitch", Location::getPitch))
                        .arg(Arg.word("format").optional().suggests((ctx, prefix) -> p.formats()))
                        .arg(Arg.word("quality").optional().suggests((ctx, prefix) -> p.qualities().stream().map(q -> q.id).toList()))
                        .arg(Arg.playerName("recipient").optional())
                        .executes(ctx -> {
                            List<String> args = new ArrayList<>(List.of("capture", ctx.get("world"), ctx.get("x"), ctx.get("y"), ctx.get("z"), ctx.get("yaw"), ctx.get("pitch")));
                            if (ctx.get("format") != null) args.add(ctx.get("format"));
                            if (ctx.get("format") != null && ctx.get("quality") != null) args.add(ctx.get("quality"));
                            if (ctx.get("recipient") != null) args.add(ctx.get("recipient"));
                            p.capture(ctx.sender(), args.toArray(String[]::new));
                        }))
                .sub("textures", s -> gate(s, p, Feature.TEXTURES).permission("vystormsnapshot.admin")
                        .arg(Arg.word("source").optional().suggests((ctx, prefix) -> List.of("mojang", "own")))
                        .arg(Arg.word("confirm").optional().suggests((ctx, prefix) -> List.of("confirm")))
                        .executes(ctx -> p.textures(ctx.sender(), ctx.get("source"), ctx.get("confirm"))))
                .sub("status", s -> s.permission("vystormsnapshot.admin")
                        .arg(Arg.word("detail").optional().suggests((ctx, prefix) -> List.of("storage")))
                        .arg(Arg.word("map").optional())
                        .arg(Arg.word("action").optional().suggests((ctx, prefix) -> List.of("archive")))
                        .executes(ctx -> {
                            if (ctx.get("detail") == null) p.status(ctx.sender());
                            else if ("storage".equals(ctx.get("detail"))) p.storage(ctx.sender(), ctx.get("map"), ctx.get("action"));
                            else ctx.sender().sendMessage("/snapshot status storage [ID] [archive]");
                        }))
                .sub("reload", s -> s.permission("vystormsnapshot.admin")
                        .arg(Arg.word("store").optional().suggests((ctx, prefix) -> List.of("album", "gallery", "map")))
                        .arg(Arg.word("id").optional())
                        .executes(ctx -> {
                            if (ctx.get("store") == null) p.reload(ctx.sender());
                            else p.repair(ctx.sender(), ctx.get("store"), ctx.get("id"));
                        }))
                .build();
    }

    /**
     * Keeps a subcommand out of help and tab completion while its switch (or camera.enabled) is off, asked at every
     * completion so a switch applies at once; it still answers the off message.
     */
    static CommandSpec.Builder gate(CommandSpec.Builder sub, SnapshotPlugin p, Feature feature) {
        return p == null ? sub : sub.visibleWhen(() -> SnapshotPlugin.enabled(p, feature));
    }
}
