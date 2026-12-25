package io.jvmdebate.v4;

import com.google.gson.*;
import com.google.gson.stream.*;
import io.jvmdebate.client.StreamingOllamaClient.*;
import java.io.*;
import java.util.*;
import java.util.regex.Pattern;

final class OutputRules {
  static final JsonObject VOTE=JsonParser.parseString("""
    {"type":"object","properties":{"vote":{"type":"string","enum":["TRUE","FALSE","UNKNOWN"]}},
     "required":["vote"],"additionalProperties":false}
    """).getAsJsonObject();
  static final JsonObject PAIR=JsonParser.parseString("""
    {"type":"object","properties":{"first":{"type":"string"},"second":{"type":"string"}},
     "required":["first","second"],"additionalProperties":false}
    """).getAsJsonObject();
  static boolean paired(Engine.Query q,String role) {
    return q.policy()==Engine.Policy.GUIDED && q.type().equals("TEXT") && role.equals("synthesizer");
  }
  private static final Pattern SENTENCE=Pattern.compile("(?s)(?=.*[a-zA-Z])[^.?!\\r\\n]+[.?!]");
  static Optional<String> parse(String raw,boolean vote) {
    if(raw==null || raw.length()>4096)return Optional.empty();
    try(var j=new JsonReader(new StringReader(raw))) {
      j.setStrictness(Strictness.STRICT);
      j.beginObject();
      var fields=new HashMap<String,String>();
      while(j.hasNext()){
        String name=j.nextName();
        if(j.peek()!=JsonToken.STRING || fields.putIfAbsent(name,j.nextString().strip())!=null)
          return Optional.empty();
      }
      j.endObject();
      if(j.peek()!=JsonToken.END_DOCUMENT)return Optional.empty();
      if(vote) {
        String key=fields.getOrDefault("vote","");
        return fields.size()==1 && Set.of("TRUE","FALSE","UNKNOWN").contains(key)
            ?Optional.of(key):Optional.empty();
      }
      if(!fields.keySet().equals(Set.of("first","second")))return Optional.empty();
      String a=fields.get("first"),b=fields.get("second"),answer=a+" "+b;
      if(!SENTENCE.matcher(a).matches() || !SENTENCE.matcher(b).matches()
          || a.equalsIgnoreCase(b) || answer.split("(?U)\\s+").length>=35)return Optional.empty();
      return Optional.of(answer);
    }catch(IOException|IllegalStateException|IllegalArgumentException e){return Optional.empty();}
  }
  static Generation decode(Generation wire,boolean vote){
    if(wire.status()!=Status.COMPLETE)return wire;
    var value=parse(wire.answer(),vote);
    return new Generation(value.isPresent()?Status.COMPLETE:Status.PROTOCOL_ERROR,
        value.orElse(""),wire.inputTokens(),wire.outputTokens(),wire.nonEmptyFrames(),wire.latencyMs(),
        value.isPresent()?"Schema checked":"Invalid "+(vote?"vote":"two-sentence format"));
  }
}
