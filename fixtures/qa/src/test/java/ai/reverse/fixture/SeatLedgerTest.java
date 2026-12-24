package ai.reverse.fixture;

import static org.junit.jupiter.api.Assertions.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;

class SeatLedgerTest {
    @Test void invalidQuantitiesCannotChangeAvailability() {
        var ledger = new SeatLedger();
        for (int quantity : new int[]{0,-1,Integer.MIN_VALUE}) {
            assertEquals(400,ledger.reserve(quantity)); assertEquals(10,ledger.available());
        }
    }
    @Test void exactCapacityAndExcessHaveDistinctOutcomes() {
        var ledger = new SeatLedger();
        assertEquals(409,ledger.reserve(Integer.MAX_VALUE)); assertEquals(10,ledger.available());
        assertEquals(200,ledger.reserve(10)); assertEquals(0,ledger.available());
        assertEquals(409,ledger.reserve(1)); assertEquals(0,ledger.available());
    }
    @Test void partialReservationsPreserveRemainingCapacity() {
        var ledger = new SeatLedger();
        assertEquals(200,ledger.reserve(3)); assertEquals(7,ledger.available());
        assertEquals(409,ledger.reserve(8)); assertEquals(7,ledger.available());
        assertEquals(200,ledger.reserve(7)); assertEquals(0,ledger.available());
    }
    @Test void concurrentReservationsCannotOversell() throws Exception {
        var ledger = new SeatLedger();
        try(var workers=Executors.newFixedThreadPool(4)) {
            var tasks=new java.util.ArrayList<Future<Integer>>();
            for(int index=0;index<20;index++)tasks.add(workers.submit(()->ledger.reserve(1)));
            int accepted=0,rejected=0;
            for(var task:tasks){int status=task.get(5,TimeUnit.SECONDS);if(status==200)accepted++;else if(status==409)rejected++;else fail("Unexpected status");}
            assertEquals(10,accepted);assertEquals(10,rejected);assertEquals(0,ledger.available());
        }
    }
}
