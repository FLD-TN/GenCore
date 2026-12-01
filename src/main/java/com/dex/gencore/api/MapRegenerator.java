package com.dex.gencore.api;

/**
 * Makes the base map of a new week in place (GenMap): the weekly reset then needs no template world and no restart.
 * Registered with {@link GenMenuApi#setMapRegenerator}.
 */
public interface MapRegenerator {

    /** Whether a map can be made now (a library of cube pieces is learned). */
    boolean ready();

    /**
     * Rebuilds the base world for {@code week}. Runs over many ticks; {@code done} runs on the main thread when it is
     * finished, also when it failed (the map then stays as it was).
     */
    void regenerate(int week, Runnable done);

    /** Whether the last {@link #regenerate} made the new map (false: it failed, the map stayed as it was). */
    default boolean lastOk() {
        return true;
    }
}
