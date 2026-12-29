package app.valet.core;

import java.util.List;

/** What the rules can do besides changing a car setting. */
public interface Out {
    /** Inside the car, by voice. */
    void speak(List<Say> lines);

    /** Outside the car, a chime and never words. */
    void chimeOutside();

    /** Keep the head unit awake for a moment so a pending chime can still play. */
    void stayAwake(long ms);

    /** One line for the on-device log. Never pass a position or a distance. */
    void log(String line);
}
