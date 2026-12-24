package ai.reverse.fixture;

import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@SpringBootApplication
public class QaApplication {
    public static void main(String[] args) throws Exception {
        Thread watchdog=new Thread(()->{try{Thread.sleep(120000);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();}System.exit(3);},"qa-hard-deadline");
        watchdog.setDaemon(true);watchdog.start();
        if(args.length==1 && args[0].equals("probe")){QaProbe.run();System.exit(0);}
        if(args.length==1 && args[0].equals("report")){QaProbe.report();System.exit(0);}
        SpringApplication.run(QaApplication.class,args);
    }
    @RestController static class Booking {
        private final SeatLedger ledger=new SeatLedger();
        record Reservation(int quantity) {}
        @GetMapping("/state") Map<String,Integer> state(){return Map.of("available",ledger.available());}
        @PostMapping("/reservations") ResponseEntity<Map<String,Integer>> reserve(@RequestBody Reservation request){return ResponseEntity.status(ledger.reserve(request.quantity())).body(state());}
    }
}
