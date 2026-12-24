package ai.reverse.fixture;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.restassured.RestAssured;
import io.restassured.config.HttpClientConfig;
import io.restassured.config.RestAssuredConfig;
import java.time.Duration;
import java.util.Map;
import static io.restassured.RestAssured.given;

final class Probe {
    static void run() throws Exception {
        var json=new ObjectMapper();
        var contract=json.readTree(Probe.class.getResourceAsStream("/booking-contract.json"));
        RestAssured.config=RestAssuredConfig.config().httpClient(HttpClientConfig.httpClientConfig().connectTimeout(Duration.ofSeconds(1)).readTimeout(Duration.ofSeconds(2)));
        boolean ready=false;
        for(int attempt=0;attempt<40;attempt++){
            try{if(given().get("http://fixture:8080/state").statusCode()==200){ready=true;break;}}catch(Exception unavailable){}
            Thread.sleep(250);
        }
        if(!ready)throw new IllegalStateException("FIXTURE_NOT_READY");
        int before=given().get("http://fixture:8080/state").jsonPath().getInt("available");
        var response=given().contentType("application/json").body(contract.path("invalidRequest").toString()).post("http://fixture:8080/reservations");
        int after=given().get("http://fixture:8080/state").jsonPath().getInt("available");
        boolean statusMatches=true;
        try{response.then().statusCode(contract.path("expectedStatus").asInt());}catch(AssertionError mismatch){statusMatches=false;}
        boolean validInitial=before==contract.path("initialAvailable").asInt();
        if(!validInitial)throw new IllegalStateException("FIXTURE_INITIAL_STATE_INVALID");
        var result=Map.of("adapter","rest-assured/7.0.1","oracleId",contract.path("id").asText(),"oracleVersion",contract.path("version").asText(),
            "oracleQuality",contract.path("oracleType").asText(),"expectedStatus",contract.path("expectedStatus").asInt(),"actualStatus",response.statusCode(),
            "beforeAvailable",before,"afterAvailable",after,"verdict",statusMatches && before==after?"PASSED":"VIOLATION");
        System.out.println("REVERSE_RESULT:"+json.writeValueAsString(result));
    }
}
