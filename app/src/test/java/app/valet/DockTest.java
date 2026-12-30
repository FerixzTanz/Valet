package app.valet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The snap-to-side maths for the floating button. */
public class DockTest {
    @Test
    public void snapsToTheNearerSide() {
        assertEquals("left", 12, Dock.snapX(100, 80, 1000, 12));
        assertEquals("right", 1000 - 80 - 12, Dock.snapX(900, 80, 1000, 12));
        assertEquals("just past the middle goes right", 1000 - 80 - 12, Dock.snapX(501, 80, 1000, 12));
    }

    @Test
    public void staysOnScreen() {
        assertEquals(0, Dock.clamp(-50, 0, 640));
        assertEquals(640, Dock.clamp(900, 0, 640));
        assertEquals(0, Dock.snapX(0, 80, 60, 12));
    }

    @Test
    public void onRightUsesTheButtonCentre() {
        assertTrue(Dock.onRight(600, 80, 1000));
        assertFalse(Dock.onRight(100, 80, 1000));
    }
}
