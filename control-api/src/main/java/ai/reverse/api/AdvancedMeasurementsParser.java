package ai.reverse.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.DeserializationFeature;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.*;
import org.xml.sax.InputSource;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.DefaultHandler;

/** Reads actual tool output; empty, inconsistent or unsupported reports never become passing results. */
final class AdvancedMeasurementsParser {
    private static final int MAX_BYTES=1048576;
    record Counter(long missed,long covered) {
        Counter {if(missed<0 || covered<0 || missed>1000000000L || covered>1000000000L)throw invalid("COUNTER_RANGE");}
        long total(){return missed+covered;}
        OptionalDouble ratio(){return total()==0?OptionalDouble.empty():OptionalDouble.of((double)covered/total());}
    }
    record Coverage(List<String> classes,Map<String,Counter> counters) {}
    record Mutations(int total,int detected,Map<String,Integer> statuses,List<String> classes) {}
    record Load(long requests,double p95Milliseconds,OptionalDouble failureRate,boolean latencyObjectiveMet) {}
    private AdvancedMeasurementsParser() {}

    static Coverage coverage(byte[] bytes) {
        Element report=xml(bytes,"report");var counters=new TreeMap<String,Counter>();
        for(Node child=report.getFirstChild();child!=null;child=child.getNextSibling())if(child instanceof Element element && element.getTagName().equals("counter")){
            String type=element.getAttribute("type");
            if(!Set.of("INSTRUCTION","BRANCH","LINE","COMPLEXITY","METHOD","CLASS").contains(type) || counters.containsKey(type))throw invalid("COVERAGE_COUNTER_SCHEMA");
            counters.put(type,new Counter(number(element.getAttribute("missed")),number(element.getAttribute("covered"))));
        }
        var classes=classNames(report,"class","name");
        if(classes.isEmpty() || !counters.containsKey("LINE") || !counters.containsKey("INSTRUCTION") || counters.get("INSTRUCTION").total()==0)throw invalid("COVERAGE_NO_DATA");
        return new Coverage(classes,Map.copyOf(counters));
    }
    static Mutations mutations(byte[] bytes) {
        Element report=xml(bytes,"mutations");var statuses=new TreeMap<String,Integer>();var classes=new TreeSet<String>();int total=0,detected=0;
        for(Node child=report.getFirstChild();child!=null;child=child.getNextSibling())if(child instanceof Element element && element.getTagName().equals("mutation")){
            if(++total>100000)throw invalid("MUTATION_BUDGET");
            String status=element.getAttribute("status"),flag=element.getAttribute("detected");
            if(!status.matches("[A-Z_]{1,32}") || !Set.of("true","false").contains(flag))throw invalid("MUTATION_SCHEMA");
            var names=element.getElementsByTagName("mutatedClass");
            if(names.getLength()!=1)throw invalid("MUTATION_CLASS_REQUIRED");
            String name=names.item(0).getTextContent();if(!className(name))throw invalid("MUTATION_CLASS_INVALID");classes.add(name);
            statuses.merge(status,1,Integer::sum);if(Boolean.parseBoolean(flag))detected++;
        }
        if(total==0)throw invalid("MUTATION_NO_DATA");
        // Preserve PIT's detected flag and each status, including timeout/nonviable cases. This is not a defect verdict.
        return new Mutations(total,detected,Map.copyOf(statuses),List.copyOf(classes));
    }
    static Load load(byte[] bytes,double latencyObjectiveMilliseconds) {
        budget(bytes);if(!Double.isFinite(latencyObjectiveMilliseconds) || latencyObjectiveMilliseconds<=0)throw invalid("LOAD_OBJECTIVE_REQUIRED");
        try {
            JsonNode report=new ObjectMapper().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(bytes);
            if(report==null || !report.isObject())throw invalid("LOAD_SCHEMA");
            JsonNode metrics=report.path("metrics");
            JsonNode durations=values(metrics.path("http_req_duration")),requests=values(metrics.path("http_reqs"));
            if(!durations.path("p(95)").isNumber() || !requests.path("count").isIntegralNumber() || !requests.path("count").canConvertToLong())throw invalid("LOAD_SCHEMA");
            double p95=durations.path("p(95)").asDouble();long count=requests.path("count").asLong();
            if(!Double.isFinite(p95) || p95<0 || count<=0 || count>1000000)throw invalid("LOAD_NO_VALID_SAMPLES");
            JsonNode failed=values(metrics.path("http_req_failed"));JsonNode rate=failed.has("rate")?failed.path("rate"):failed.path("value");
            OptionalDouble failureRate=OptionalDouble.empty();
            if(!rate.isMissingNode()){
                double number=rate.asDouble(Double.NaN);if(!rate.isNumber() || !Double.isFinite(number) || number<0 || number>1)throw invalid("LOAD_FAILURE_RATE");
                failureRate=OptionalDouble.of(number);
            }
            return new Load(count,p95,failureRate,p95<latencyObjectiveMilliseconds);
        }catch(IOException malformed){throw invalid("LOAD_INVALID_JSON");}
    }
    private static JsonNode values(JsonNode metric){return metric.has("values")?metric.path("values"):metric;}
    private static List<String> classNames(Element report,String tag,String attribute){
        var result=new TreeSet<String>();NodeList nodes=report.getElementsByTagName(tag);
        if(nodes.getLength()>100000)throw invalid("COVERAGE_CLASS_BUDGET");
        for(int index=0;index<nodes.getLength();index++){
            String name=((Element)nodes.item(index)).getAttribute(attribute);if(!className(name))throw invalid("COVERAGE_CLASS_INVALID");result.add(name);
        }
        return List.copyOf(result);
    }
    private static boolean className(String name){return name!=null && name.length()<=512 && name.matches("[A-Za-z0-9_.$/]+") && !name.isBlank();}
    private static long number(String text){if(!text.matches("[0-9]{1,10}"))throw invalid("COUNTER_INVALID");try{return Long.parseLong(text);}catch(NumberFormatException invalid){throw invalid("COUNTER_INVALID");}}
    private static void budget(byte[] bytes){if(bytes==null || bytes.length==0 || bytes.length>MAX_BYTES)throw invalid("REPORT_BYTE_BUDGET");}
    private static Element xml(byte[] bytes,String root){
        budget(bytes);
        if(new String(bytes,StandardCharsets.UTF_8).contains("<!ENTITY"))throw invalid("XML_ENTITY_DECLARATION_DENIED");
        try {
            var factory=DocumentBuilderFactory.newInstance();factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING,true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities",false);factory.setFeature("http://xml.org/sax/features/external-parameter-entities",false);
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd",false);factory.setXIncludeAware(false);factory.setExpandEntityReferences(false);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD,"");factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA,"");
            var builder=factory.newDocumentBuilder();builder.setEntityResolver((publicId,systemId)->new InputSource(new StringReader("")));
            builder.setErrorHandler(new DefaultHandler(){@Override public void error(SAXParseException failure)throws SAXParseException{throw failure;}@Override public void fatalError(SAXParseException failure)throws SAXParseException{throw failure;}});
            var document=builder.parse(new ByteArrayInputStream(bytes));Element element=document.getDocumentElement();
            if(!root.equals(element.getTagName()))throw invalid("REPORT_ROOT_INVALID");return element;
        }catch(IllegalArgumentException denied){throw denied;}catch(Exception malformed){throw invalid("INVALID_XML_REPORT");}
    }
    private static IllegalArgumentException invalid(String code){return new IllegalArgumentException(code);}
}
