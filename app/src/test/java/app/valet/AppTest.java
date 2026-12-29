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
        Car.VALUES.put(Sig.DRIVER_WINDOW.id + "/16", 42f);
        assertEquals(Sig.GEAR_P, car.read(Sig.GEAR));
        assertEquals(42f, car.read(Sig.DRIVER_WINDOW));
        assertNull(Sig.LOCK.decode(car.read(Sig.LOCK)));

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
