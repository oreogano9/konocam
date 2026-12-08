package com.konocam.app;

import java.util.ArrayDeque;
import java.util.Iterator;

/**
 * Speed "Buffer" engine: the newest few camera frames, keyed by sensor timestamp, so a shutter tap can take the
 * frame exposed at the moment of the press instead of asking the camera for a new one. Pure (no Android types)
 * so the pick and eviction rules are unit-tested; the engine stores Images or copied buffers in it.
 */
final class KonoBufferRing<T> {
    interface Closer<T> { void close(T item); }

    static final class Frame<T> {
        final long timestampNs;
        final T item;
        Frame(long timestampNs, T item) { this.timestampNs = timestampNs; this.item = item; }
    }

    private final int capacity;
    private final Closer<T> closer;
    private final ArrayDeque<Frame<T>> frames = new ArrayDeque<>();

    KonoBufferRing(int capacity, Closer<T> closer) {
        if (capacity < 1) throw new IllegalArgumentException("capacity");
        this.capacity = capacity;
        this.closer = closer;
    }

    /** Adds the newest frame; the oldest is closed once the ring is full. */
    synchronized void add(long timestampNs, T item) {
        while (frames.size() >= capacity) closer.close(frames.removeFirst().item);
        frames.addLast(new Frame<>(timestampNs, item));
    }

    synchronized int size() { return frames.size(); }

    synchronized long oldestTimestamp() { return frames.isEmpty() ? Long.MIN_VALUE : frames.peekFirst().timestampNs; }

    synchronized long newestTimestamp() { return frames.isEmpty() ? Long.MIN_VALUE : frames.peekLast().timestampNs; }

    /**
     * Removes and returns the frame closest to targetNs among frames at or after notBeforeNs (the arm time: a frame
     * from before the shutter was armed belongs to an earlier moment). The caller owns and closes the result.
     */
    synchronized Frame<T> takeClosest(long targetNs, long notBeforeNs) {
        Frame<T> best = null;
        for (Frame<T> frame : frames) {
            if (frame.timestampNs < notBeforeNs) continue;
            if (best == null || Math.abs(frame.timestampNs - targetNs) < Math.abs(best.timestampNs - targetNs)) best = frame;
        }
        if (best != null) frames.remove(best);
        return best;
    }

    /** Removes and returns the frame with exactly this timestamp (the RAW twin of a picked YUV frame). */
    synchronized Frame<T> takeExact(long timestampNs) {
        for (Iterator<Frame<T>> it = frames.iterator(); it.hasNext(); ) {
            Frame<T> frame = it.next();
            if (frame.timestampNs == timestampNs) { it.remove(); return frame; }
        }
        return null;
    }

    synchronized void clear() {
        while (!frames.isEmpty()) closer.close(frames.removeFirst().item);
    }

    /** True once a frame at or after targetNs has arrived, so the closest one around the press is known. */
    synchronized boolean hasFrameAtOrAfter(long targetNs) {
        return !frames.isEmpty() && frames.peekLast().timestampNs >= targetNs;
    }

    /** Press wall time to the sensor clock, given the sensor clock "now" and the wall clock "now". */
    static long pressToSensorNs(long pressWallMs, long nowWallMs, long nowSensorNs) {
        return nowSensorNs - Math.max(0, nowWallMs - pressWallMs) * 1_000_000L;
    }
}
