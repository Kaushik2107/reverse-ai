package ai.reverse.fixture;

import java.util.concurrent.atomic.AtomicInteger;

/** Owned synthetic business contract: positive quantities; no overbooking; fresh capacity ten. */
final class SeatLedger {
    private final AtomicInteger available = new AtomicInteger(10);
    int available() { return available.get(); }
    int reserve(int quantity) {
        if (quantity <= 0) return 400;
        while (true) {
            int current = available.get();
            if (quantity > current) return 409;
            if (available.compareAndSet(current, current - quantity)) return 200;
        }
    }
}
