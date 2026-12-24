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
        if(arguments.length>0 && arguments[0].equals("schema")){Probe.schema();System.exit(0);}
        SpringApplication.run(FixtureApplication.class,arguments);
    }
    @RestController static class Booking {
        private final AtomicInteger available=new AtomicInteger(10);
        private final boolean validate;
        Booking(@Value("${fixture.validation.enabled:false}") boolean validate){this.validate=validate;}
        record Reservation(int quantity) {}
        @GetMapping("/state") Map<String,Integer> state(){return Map.of("available",available.get());}
        @GetMapping("/web") ResponseEntity<String> web(){
            String label=validate?"<label for=\"quantity\">Quantity</label>":"";
            String html="<!doctype html><html"+(validate?" lang=\"en\"":"")+"><head><meta charset=\"utf-8\"><title>Booking</title></head><body><main><h1>Booking</h1>"
                +label+"<input id=\"quantity\" type=\"number\" value=\"1\"><button type=\"button\">"+(validate?"Reserve":"")+"</button><p><a href=\""+(validate?"/booking":"/bookng")+"\">View booking</a></p></main></body></html>";
            return ResponseEntity.ok().contentType(org.springframework.http.MediaType.TEXT_HTML).body(html);
        }
        @GetMapping("/booking") ResponseEntity<String> booking(){return ResponseEntity.ok().contentType(org.springframework.http.MediaType.TEXT_HTML).body("<!doctype html><html lang=\"en\"><head><title>Booking detail</title></head><body><main><h1>Booking detail</h1></main></body></html>");}
        @GetMapping("/schema-data") Map<String,Object> schema(){return Map.of("available",validate?(Object)10:"ten");}
        @GetMapping("/redirect") ResponseEntity<Void> redirect(){return ResponseEntity.status(302).location(java.net.URI.create("http://outside.invalid/")).build();}
        @PostMapping("/reservations") ResponseEntity<Map<String,Integer>> reserve(@RequestBody Reservation request) {
            if(validate && request.quantity()<=0)return ResponseEntity.badRequest().body(state());
            while(true){
                int current=available.get();if(request.quantity()>current)return ResponseEntity.status(409).body(state());
                if(available.compareAndSet(current,current-request.quantity()))return ResponseEntity.ok(state());
            }
        }
    }
}
