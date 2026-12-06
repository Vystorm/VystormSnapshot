package at.esoren.vystormsnapshot;

import java.util.regex.Pattern;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

public final class SnapshotEntry extends JavaPlugin {
    private static final Pattern VERSION = Pattern.compile("(\\d+)\\.(\\d+)(?:\\.\\d+)?(?:[-+][\\w.-]+)?");
    private Object delegate;
    private Runnable stop;

    static boolean supported(String version) {
        if (version == null) return false;
        var match = VERSION.matcher(version);
        if (!match.matches()) return false;
        return new java.math.BigInteger(match.group(1)).signum() > 0
                || new java.math.BigInteger(match.group(2)).compareTo(java.math.BigInteger.valueOf(66)) >= 0;
    }

    /** Returns the Core-backed implementation, or null in Lite mode or after shutdown. */
    public Object fullPlugin() {
        return delegate;
    }

    @Override public void onEnable() {
        Plugin core = getServer().getPluginManager().getPlugin("vystorm_core");
        if (core != null && core.isEnabled() && supported(core.getDescription().getVersion())) {
            SnapshotPlugin full = new SnapshotPlugin(this);
            delegate = full;
            stop = full::onDisable;
            full.onEnable();
        } else {
            LiteMode lite = new LiteMode(this);
            stop = lite::disable;
            lite.enable();
        }
    }

    @Override public void onDisable() {
        delegate = null;
        if (stop != null) stop.run();
        stop = null;
    }
}
