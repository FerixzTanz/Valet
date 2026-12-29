package app.valet.core;

/** The car as the rules see it. Called on one thread only. */
public interface CarPort {
    /** One direct reading, undecoded; null if the car did not answer. */
    Object read(Sig sig);

    /** Sends one value. True only means the car took the request, not that anything changed. */
    boolean write(Target target, int value);
}
