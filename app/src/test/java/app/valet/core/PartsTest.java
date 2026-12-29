package app.valet.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class PartsTest {
    @Test
    public void placeholdersAreUnknown() {
        for (Sig s : Sig.values()) {
            for (int bad : new int[] {255, 254, 253, -1, -65535, 1016}) {
                if (s == Sig.STEERING && bad == -1) {
                    continue; // one radian to the right is a real angle
                }
                assertNull(s + " " + bad, s.decode(s.isFloat() ? (Object) (float) bad : (Object) bad));
            }
            assertNull(s.decode(null));
        }
        assertNull(Sig.TRUNK.decode(2));
        assertNull("noise means no data", Sig.DRIVER_WINDOW.decode(1e-40f));
        assertEquals(0f, Sig.DRIVER_WINDOW.decode(0f));
        assertEquals("regen None is a real answer", 0, Sig.REGEN.decode(0));
    }

    @Test
    public void onlyListedValuesMayBeSent() {
        assertFalse(Target.DRIVE_MODE.allows(0x22010104));
        assertFalse(Target.SENTRY.allows(2));
        assertFalse(Target.REAR_CLIMATE.allows(2));
        assertTrue(Target.REGEN.allows(0));
        assertEquals(4, Target.values().length);
    }

    @Test(expected = IllegalArgumentException.class)
    public void aJobRefusesAnythingElse() {
        new WriteJob("x", Gate.PARKED, 1).step(Target.REGEN, 7);
    }

    @Test
    public void parkedFixesDoNotMoveTheCar() {
        PositionTrack t = new PositionTrack();
        t.fix(1.3, 103.8, 5, false);
        t.fix(1.31, 103.8, 5, true);
        assertEquals(PositionTrack.Place.HOME, t.place(1.3, 103.8, 300));
        t.fix(1.31, 103.8, 5, false);
        assertEquals("a jump the car did not drive", PositionTrack.Place.HOME, t.place(1.3, 103.8, 300));
        for (int i = 0; i < 10; i++) {
            t.fix(1.31, 103.8, 5, false);
        }
        assertEquals("believed when it keeps saying so", PositionTrack.Place.AWAY, t.place(1.3, 103.8, 300));
        PositionTrack poor = new PositionTrack();
        poor.fix(1.3, 103.8, 200, false);
        assertEquals(PositionTrack.Place.UNCLEAR, poor.place(1.3, 103.8, 300));
    }

    @Test
    public void steeringIsTheSettingThatFollowedAllFourSteps() {
        int[][] shots = {{1, 5, 0, 7}, {2, 5, 1, 8}, {3, 5, 0, 9}, {1, 5, 0, 9}};
        List<Map<String, Integer>> list = new ArrayList<>();
        for (int[] s : shots) {
            Map<String, Integer> m = new HashMap<>();
            m.put("steer", s[0]);
            m.put("still", s[1]);
            m.put("blip", s[2]);
            m.put("clock", s[3]);
            list.add(m);
        }
        assertEquals(Collections.singletonList("steer: 1, 2, 3"), SnapshotDiff.candidates(list, true));
        assertEquals(1, SnapshotDiff.candidates(list, false).size());
    }

    @Test
    public void chimeNeverClips() {
        for (int level = 1; level <= 3; level++) {
            float max = 0;
            for (float v : Chime.samples(level)) {
                max = Math.max(max, Math.abs(v));
            }
            assertTrue(max > Chime.peak(level) * 0.9f && max <= Chime.peak(level) + 1e-4f);
        }
    }

    @Test
    public void everyLineHasAClip() throws Exception {
        for (Say s : Say.values()) {
            Path p = Paths.get("src/main/res/raw", s.name().toLowerCase(Locale.US) + ".wav");
            assertTrue(p.toString(), Wav.parse(Files.readAllBytes(p)).length > Chime.RATE / 2);
        }
    }

    @Test
    public void manifestAsksForNothingNew() throws Exception {
        String m = new String(Files.readAllBytes(Paths.get("src/main/AndroidManifest.xml")), "UTF-8");
        assertTrue(m.contains("android.permission.INTERNET\" tools:node=\"remove\""));
        assertEquals("a new permission needs a decision, and this number with it", 9, m.split("<uses-permission").length - 1);
        for (String no : new String[] {"CAMERA", "RECORD_AUDIO", "BLUETOOTH", "CONTACTS", "BACKGROUND_LOCATION"}) {
            assertFalse(no, m.contains(no));
        }
    }
}
