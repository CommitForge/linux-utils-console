package io.linuxutils.dashboard.api;

import java.util.List;
import java.util.Objects;

/**
 * A bounded, ordered sample window retained by the host. The ring buffer drops the
 * oldest sample when full; it never repeats a value to fill a gap and never converts
 * an unavailable reading into zero.
 */
public final class RingBuffer {
    private RingBuffer() {}

    /** Immutable bounded window. */
    public static final class Window {
        private final Object[] data;
        private final int capacity;
        private int size;
        private int head;

        public Window(int capacity) {
            if (capacity <= 0) {
                throw new IllegalArgumentException("Positive capacity required");
            }
            this.capacity = capacity;
            this.data = new Object[capacity];
        }

        /** Adds one sample, evicting the oldest when full. Null values are rejected. */
        public synchronized void add(Object sample) {
            Objects.requireNonNull(sample);
            data[(head + size) % capacity] = sample;
            if (size < capacity) {
                size++;
            } else {
                head = (head + 1) % capacity;
            }
        }

        /** Oldest-to-newest view; never contains holes. */
        public synchronized List<Object> snapshot() {
            List<Object> result = new java.util.ArrayList<>(size);
            for (int i = 0; i < size; i++) {
                result.add(data[(head + i) % capacity]);
            }
            return List.copyOf(result);
        }

        public synchronized int size() {
            return size;
        }

        public int capacity() {
            return capacity;
        }

        public synchronized boolean isFull() {
            return size == capacity;
        }
    }
}