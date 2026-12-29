package app.valet;

import android.content.Context;

import java.util.List;

import app.valet.car.CarLink;
import app.valet.core.OpenItem;
import app.valet.core.Setup;
import app.valet.core.Sig;

/** The setup report. It says whether a position and a home exist, never where. */
final class Report {
    private Report() {
    }

    static String build(Context context, Setup setup, ValetService.View view, CarLink car, boolean outside,
            boolean permission, String scan, List<String> log) {
        StringBuilder s = new StringBuilder();
        s.append("Valet ").append(BuildConfig.VERSION_NAME).append('\n');
        s.append("Car software: ").append(setup.carVersion()).append(setup.versionChanged() ? " (changed since setup)" : "").append('\n');
        s.append("Car: ").append(car.status()).append('\n');
        s.append("Rear climate setting found: ").append(yes(car.rearClimateFound())).append('\n');
        s.append("Outside speaker found: ").append(yes(outside)).append('\n');
        s.append("Location allowed: ").append(yes(permission)).append(", position good: ").append(yes(view.position))
                .append(", home saved: ").append(yes(setup.hasHome())).append("\n\n");
        s.append("Recorded\n");
        for (Setup.Code c : Setup.Code.values()) {
            s.append("  ").append(Setup.label(c)).append(": ").append(hex(setup.code(c))).append('\n');
        }
        s.append("  Steering through: ").append(setup.steering()).append("\n\nRear climate recording\n  ").append(scan.replace("\n", "\n  ")).append("\n\nChecks\n");
        for (Setup.Check c : Setup.Check.values()) {
            s.append("  ").append(c).append(": ").append(setup.passed(c) ? "passed" : "not passed").append('\n');
        }
        s.append("  Driver door seen open and closed: ").append(yes(setup.proven(Setup.DOOR))).append('\n');
        s.append("  Back seats seen taken and empty: ").append(yes(setup.proven(Setup.REAR))).append('\n');
        for (OpenItem item : OpenItem.values()) {
            s.append("  ").append(item).append(" seen open: ").append(yes(setup.saw(item.name(), true)))
                    .append(", closed: ").append(yes(setup.saw(item.name(), false))).append('\n');
        }
        s.append("\nFeatures\n");
        for (Setup.Feature f : Setup.Feature.values()) {
            s.append("  ").append(f).append(": ").append(setup.active(f) ? "on" : setup.ready(f) ? "ready, off" : "not ready").append('\n');
        }
        s.append("\nReadings now\n");
        for (Sig sig : Sig.values()) {
            Object v = sig.isFloat() ? view.state.f(sig) : hex(view.state.i(sig));
            s.append("  ").append(sig).append(": ").append(v == null ? "nothing" : v).append('\n');
        }
        s.append("\nLog\n");
        for (String line : log) {
            s.append("  ").append(line).append('\n');
        }
        return s.toString();
    }

    private static String hex(Integer v) {
        return v == null ? "nothing" : "0x" + Integer.toHexString(v);
    }

    private static String yes(boolean b) {
        return b ? "yes" : "no";
    }
}
