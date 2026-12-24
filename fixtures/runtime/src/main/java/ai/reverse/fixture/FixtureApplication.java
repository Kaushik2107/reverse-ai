package ai.reverse.fixture;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.ResponseEntity;

@SpringBootApplication
public class FixtureApplication {
    public static void main(String[] arguments) throws Exception {
        Thread watchdog=new Thread(()->{try{Thread.sleep(90000);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();}System.exit(3);},"fixture-hard-deadline");
        watchdog.setDaemon(true);watchdog.start();
        if(arguments.length>0 && arguments[0].equals("probe")){Probe.run();System.exit(0);}
        SpringApplication.run(FixtureApplication.class,arguments);
    }
    @RestController static class Booking {
        private final AtomicInteger available=new AtomicInteger(10);
        private final boolean validate;
        Booking(@Value("${fixture.validation.enabled:false}") boolean validate){this.validate=validate;}
        record Reservation(int quantity) {}
        @GetMapping("/state") Map<String,Integer> state(){return Map.of("available",available.get());}
        @PostMapping("/reservations") ResponseEntity<Map<String,Integer>> reserve(@RequestBody Reservation request) {
            if(validate && request.quantity()<=0)return ResponseEntity.badRequest().body(state());
            while(true){
                int current=available.get();if(request.quantity()>current)return ResponseEntity.status(409).body(state());
                if(available.compareAndSet(current,current-request.quantity()))return ResponseEntity.ok(state());
            }
        }
    }
}
