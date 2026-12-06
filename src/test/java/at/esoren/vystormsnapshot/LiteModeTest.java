package at.esoren.vystormsnapshot;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LiteModeTest {
    @Test void selectsFullOnlyForSupportedVersions() {
        assertFalse(SnapshotEntry.supported(null));
        assertFalse(SnapshotEntry.supported("0.65.99"));
        assertFalse(SnapshotEntry.supported("unknown"));
        assertTrue(SnapshotEntry.supported("0.66.0"));
        assertTrue(SnapshotEntry.supported("0.100.0"));
        assertTrue(SnapshotEntry.supported("1.0"));
    }
}
