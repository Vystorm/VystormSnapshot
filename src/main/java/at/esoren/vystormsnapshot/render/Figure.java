package at.esoren.vystormsnapshot.render;

import org.bukkit.util.Vector;

/** Something in a photo drawn from its own model instead of its box: a player with a skin, or a mob (1.26.0). Server thread only. */
interface Figure {
    /** The nearest visible point along the ray closer than {@code max}, or null. {@code direction} is a unit vector. */
    PlayerFigure.Hit hit(Vector origin, Vector direction, double max);
}
