package app.valet;

import android.content.Context;

import java.util.List;

import app.valet.car.CarLink;
import app.valet.core.OpenItem;
import app.valet.core.Profile;
import app.valet.core.Profiles;
import app.valet.core.Setup;
import app.valet.core.Sig;

/** The report. It says whether a position and a home exist, never where. */
final class Report {
    private Report() {
    }

    static String build(Context context, Setup setup, ValetService.View view, CarLink car, boolean outside,
            boolean permission, Profiles profiles, List<String> log) {
        StringBuilder s = new StringBuilder();
        s.append("Valet ").append(BuildConfig.VERSION_NAME).append('\n');
        s.append("Car software: ").append(setup.carVersion())
                .append(setup.codesTrusted() ? "" : " (changed from " + setup.trustedVersion() + ")").append('\n');
        s.append("Car: ").append(car.status()).append('\n');
        s.append("Rear climate setting found: ").append(yes(car.rearClimateFound())).append('\n');
        s.append("Outside speaker found: ").append(yes(outside)).append('\n');
        s.append("Location allowed: ").append(yes(permission)).append(", position good: ").append(yes(view.position))
                .append(", home saved: ").append(yes(setup.hasHome())).append("\n\n");
        s.append("Profiles (default: ").append(profiles.byDefault().name).append(")\n");
        for (Profile p : profiles.list()) {
            s.append("  ").append(p.name).append(": ").append(p.summary()).append('\n');
        }
        s.append("\nFeatures\n");
        for (Setup.Feature f : Setup.Feature.values()) {
            s.append("  ").append(f).append(": ").append(setup.active(f) ? "on" : setup.wanted(f) ? "on, not ready" : "off").append('\n');
        }
        s.append("  adaptive thresholds: Highway above ").append(setup.adaptiveUp())
                .append(" km/h, Daily below ").append(setup.adaptiveDown()).append(" km/h\n");
        s.append("\nReadings now\n");
        for (Sig sig : Sig.values()) {
            Object v = sig.isFloat() ? view.state.f(sig) : hex(view.state.i(sig));
            s.append("  ").append(sig).append(": ").append(v == null ? "nothing" : v).append('\n');
        }
        s.append("\nDoors and trunk seen open: ");
        for (OpenItem item : OpenItem.values()) {
            Boolean open = item.open(view.state);
            s.append(item).append('=').append(open == null ? "?" : open ? "open" : "closed").append(' ');
        }
        s.append("\n\nLog\n");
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
