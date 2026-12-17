package at.esoren.vystormsnapshot.camera.internal;

/** Parses the five numeric arguments of an administrative capture. Any thread. Internal, not API. */
public record CapturePosition(double x, double y, double z, float yaw, float pitch) {
    /** Internal, not API. */
    public static CapturePosition parse(String[] args) {
        double x = Double.parseDouble(args[2]);
        double y = Double.parseDouble(args[3]);
        double z = Double.parseDouble(args[4]);
        float yaw = Float.parseFloat(args[5]);
        float pitch = Float.parseFloat(args[6]);
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                || !Float.isFinite(yaw) || !Float.isFinite(pitch))
            throw new NumberFormatException("Non-finite camera position");
        return new CapturePosition(x, y, z, yaw, pitch);
    }
}
