package app.valet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

import com.ecarx.xui.adaptapi.car.Car;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import app.valet.car.CarLink;
import app.valet.core.Setup;
import app.valet.core.Sig;
import app.valet.core.Target;

/** The Android side on the head unit's Android version, with a pretend car interface. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 31, qualifiers = "w1280dp-h720dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class AppTest {
    @Test
    public void carLinkReadsListensAndWritesOnlyWhatIsAllowed() {
        CarLink car = CarLink.get();
        assertTrue(car.status(), car.connect(RuntimeEnvironment.getApplication()));
        assertTrue(car.rearClimateFound());
        Car.VALUES.put("s" + Sig.GEAR.id, Sig.GEAR_P);
        Car.VALUES.put(Sig.REAR_LEFT_DOOR.id + "/16", 1);
        assertEquals(Sig.GEAR_P, car.read(Sig.GEAR));
        assertEquals(1, car.read(Sig.REAR_LEFT_DOOR));
        assertNull(Sig.REGEN.decode(car.read(Sig.REGEN)));

        List<String> heard = new ArrayList<>();
        car.deliverTo(new Handler(Looper.getMainLooper()), (sig, raw) -> heard.add(sig + "=" + raw));
        Car.watcher.onFunctionValueChanged(Sig.TRUNK.id, Sig.TRUNK.zone, 1);
        Car.sensors.onSensorEventChanged(Sig.GEAR.id, Sig.GEAR_D);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(heard.toString(), heard.contains("TRUNK=1") && heard.contains("GEAR=" + Sig.GEAR_D) && heard.size() == 2);

        assertTrue(car.write(Target.REAR_CLIMATE, 1));
        assertEquals(1, Car.VALUES.get(0x10010100 + "/" + 0x80));
        assertFalse(car.write(Target.SENTRY, 4));
        assertFalse(Car.VALUES.containsKey(Sig.SENTRY.id + "/0"));
        assertTrue(car.snapshot().toString(), car.snapshot().isEmpty() || !car.snapshot().containsKey(null));
    }

    @Test
    public void everyPageDraws() throws Exception {
        pages("day");
    }

    @Test
    @Config(sdk = 31, qualifiers = "w1280dp-h720dp-land-night-mdpi")
    public void everyPageDrawsAtNight() throws Exception {
        pages("night");
    }

    @Test
    public void theButtonDrawsLikeVeils() throws Exception {
        org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(true);
        android.content.Context c = new android.view.ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_Valet);
        FloatingButton b = new FloatingButton(c, slot -> { }, () -> { });
        List<String> names = Arrays.asList("Daily", "Highway");
        b.update(true, names, 0, 0, false, false, false);
        save(b.view, "button-default");
        assertEquals("the circle alone on the default", 56, b.view.getMeasuredWidth());
        b.update(true, names, 1, 0, false, false, false);
        save(b.view, "button-chosen");
        assertTrue("the name shows after a change", b.view.getMeasuredWidth() > 100);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2));
        save(b.view, "button-chosen-later");
        assertEquals(56, b.view.getMeasuredWidth());
        b.update(false, names, 1, 0, false, false, false);
        assertNull(b.view);
    }

    private static void save(View v, String name) throws Exception {
        v.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        v.layout(0, 0, v.getMeasuredWidth(), v.getMeasuredHeight());
        Bitmap b = Bitmap.createBitmap(200, 80, Bitmap.Config.ARGB_8888);
        b.eraseColor(0xFFB9BEC6);
        Canvas canvas = new Canvas(b);
        canvas.translate(12, 12);
        v.draw(canvas);
        File out = new File("build/screens/" + name + ".png");
        assertTrue(out.getParentFile().isDirectory() || out.getParentFile().mkdirs());
        try (FileOutputStream s = new FileOutputStream(out)) {
            b.compress(Bitmap.CompressFormat.PNG, 100, s);
        }
    }

    private void pages(String mode) throws Exception {
        Robolectric.buildService(ValetService.class).create().startCommand(0, 1);
        ValetService service = ValetService.get();
        assertNotNull(service);
        ActivityController<MainActivity> a = Robolectric.buildActivity(MainActivity.class).setup();
        for (MainActivity.Page p : MainActivity.Page.values()) {
            a.get().show(p);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            View root = a.get().getWindow().getDecorView();
            root.measure(View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, 1280, 720);
            Bitmap b = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888);
            root.draw(new Canvas(b));
            File out = new File("build/screens/" + mode + "-" + p + ".png");
            assertTrue(out.getParentFile().isDirectory() || out.getParentFile().mkdirs());
            try (FileOutputStream s = new FileOutputStream(out)) {
                b.compress(Bitmap.CompressFormat.PNG, 100, s);
            }
        }
        service.setup().saveHome(12.345678, 98.765432);
        String report = service.report();
        assertTrue(report, report.contains("home saved: yes"));
        assertFalse("the report must not say where home is", report.contains("12.345") || report.contains("98.765"));
        for (Setup.Feature f : Setup.Feature.values()) {
            assertFalse(service.setup().active(f));
        }
        a.pause().destroy();
        service.onDestroy();
    }
}
