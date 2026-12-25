package io.jvmdebate.v4;

import static io.jvmdebate.v4.Engine.*;
import static io.jvmdebate.v4.ClaimVerifier.Status.*;
import static org.junit.jupiter.api.Assertions.*;
import com.google.gson.JsonParser;
import io.jvmdebate.client.StreamingOllamaClient.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;

class ClaimVerifierTest {
  private static final String HEAP = "A heap requires unique keys";

  private Engine engine(Generate g) {
    return new Engine(g, new History(), () -> new Resources.Snapshot(4096,-1,.3,-1,.2,"NORMAL"),
        null, "TEST", 2);
  }
  private Query query(String text, String type, Policy policy) {
    return new Query(text,type,policy,"alpha","beta",60000,512,42,"","");
  }
  private Generation reply(String text) {
    return new Generation(Status.COMPLETE,text,1,1,1,2,"stop");
  }

  @Test void checkCatalogAgainstFixture() throws Exception {
    var ids = new HashSet<String>();
    var items = JsonParser.parseString(Files.readString(Path.of("datasets/claims-v41.json"))).getAsJsonArray();
    assertEquals(20,items.size());
    for(var entry:items) {
      var pair=entry.getAsJsonArray();
      String text=pair.get(0).getAsString();
      if(pair.get(1).isJsonNull()) {
        assertEquals(UNVERIFIED,ClaimVerifier.check(text,"TRUE").status());
        continue;
      }
      boolean yes=pair.get(1).getAsBoolean();
      var result=ClaimVerifier.check(text,yes?"TRUE":"FALSE");
      assertEquals(VERIFIED,result.status(),text);
      assertEquals(CONTRADICTED,ClaimVerifier.check(text,yes?"FALSE":"TRUE").status());
      assertTrue(result.source().startsWith("https://docs."));
      assertTrue(ids.add(result.id()));
    }
    assertEquals(18,ids.size());
    assertEquals(18,ClaimVerifier.catalog().size());
    assertTrue(ClaimVerifier.catalog().stream().allMatch(f->ids.contains(f.id())));
  }
  @Test void uncertainTextIsNotEndorsed() {
    for(String s:List.of("", "A heap requires unique keys?", "I doubt a heap requires unique keys.",
        "Heaps allow duplicate keys. The provider is always fast.", "Heaps allow duplicate keys and are sorted.",
        "True or false: Heaps allow duplicate keys.", "a".repeat(8200)))
      assertEquals(UNVERIFIED,ClaimVerifier.inspect(s).status(),s);
    assertEquals(VERIFIED,ClaimVerifier.inspect("Heaps allow duplicate keys. ArrayList accepts null.").status());
    assertEquals(CONTRADICTED,ClaimVerifier.inspect("Heaps allow duplicate keys. "+HEAP+".").status());
  }
  @Test void catchesArchivedExample() {
    String c04="A heap is a tree-like data structure where elements are organized from smallest to largest, with no duplicate keys.";
    assertEquals(CONTRADICTED,ClaimVerifier.inspect(c04).status());
    assertEquals(UNVERIFIED,ClaimVerifier.inspect("Some students wrongly say "+c04).status());
  }
  @Test void unanimousErrorAbstainsAndKeepsVotes() throws Exception {
    var n=new AtomicInteger();
    var e=engine((q,role,req,d)->{
      if(Thread.currentThread().isVirtual() && !role.equals("proposer"))n.incrementAndGet();
      return reply("TRUE");
    });
    var r=e.run(query(HEAP,"CLAIM",Policy.VERIFIED));
    assertEquals(2,n.get());
    assertEquals("FALSE_CONSENSUS",r.consensus());
    assertEquals("ABSTAIN_CONTRADICTED",r.status());
    assertEquals("",r.answer());
    assertEquals("TRUE",r.verification().majority());
    assertEquals(3,r.verification().votes());
    assertTrue(r.verification().falseConsensus());
  }
  @Test void singleRemainsBaseline() throws Exception {
    var r=engine((q,n,req,d)->reply("TRUE")).run(query(HEAP,"CLAIM",Policy.SINGLE));
    assertEquals("TRUE",r.answer());
    assertEquals("CONTRADICTED",r.evidenceStatus());
    assertFalse(r.verification().falseConsensus());
  }
  @Test void allowsMajorityAndDoesNotInventQuorum() throws Exception {
    var r=engine((q,n,req,d)->reply(n.equals("critic")?"TRUE":"FALSE")).run(query(HEAP,"CLAIM",Policy.VERIFIED));
    assertEquals("FALSE",r.answer());
    assertEquals("MAJORITY",r.consensus());
    var x=engine((q,n,req,d)->reply(n.equals("critic")?"UNKNOWN":n.equals("proposer")?"TRUE":"FALSE"))
        .run(query(HEAP,"CLAIM",Policy.VERIFIED));
    assertEquals("ABSTAIN_NO_QUORUM",x.status());
    assertTrue(x.answer().isEmpty());
  }
  @Test void unknownConsensusIsNeverVerified() throws Exception {
    var r=engine((q,n,req,d)->reply("TRUE")).run(query("Models are always correct","CLAIM",Policy.VERIFIED));
    assertEquals("ABSTAIN_UNVERIFIED",r.status());
    assertTrue(r.answer().isEmpty());
  }
  @Test void terminalFailureRemainsFailure() throws Exception {
    var timeout=new Generation(Status.DEADLINE,"TRUE",1,1,1,1,"partial");
    assertSame(timeout,OutputRules.decode(timeout,true));
    var r=engine((q,n,req,d)->timeout).run(query(HEAP,"CLAIM",Policy.VERIFIED));
    assertTrue(r.answer().isEmpty());
    assertEquals("DEADLINE",r.status());
  }
  @Test void voteProtocolIsStrict() {
    assertEquals("FALSE",OutputRules.parse("{\"vote\":\"FALSE\"}",true).orElseThrow());
    for(String s:List.of("null","{}","TRUE","{\"vote\":false}","{\"vote\":\"YES\"}",
        "{\"vote\":\"TRUE\",\"vote\":\"TRUE\"}","{\"vote\":\"TRUE\",\"x\":\"a\"}",
        "{\"vote\":\"FALSE\"} trailing"))
      assertTrue(OutputRules.parse(s,true).isEmpty(),s);
  }
  @Test void strictPairFormat() {
    String good="{\"first\":\"A short sentence.\",\"second\":\"Another one.\"}";
    assertEquals("A short sentence. Another one.",OutputRules.parse(good,false).orElseThrow());
    for(String s:List.of("Another one","A SHORT SENTENCE.","A. B.","Word ".repeat(31)+"end.","3."))
      assertTrue(OutputRules.parse(good.replace("Another one.",s),false).isEmpty());
    assertTrue(OutputRules.parse(good.replace("second","first"),false).isEmpty());
  }
  @Test void guidedFailureDoesNotSilentlyReturnProposer() throws Exception {
    var r=engine((q,n,req,d)->n.equals("synthesizer")?OutputRules.decode(reply("bad format"),false):reply("Draft."))
        .run(query("Explain heaps","TEXT",Policy.GUIDED));
    assertEquals("ABSTAIN_FORMAT",r.status());
    assertEquals("",r.answer());
  }
  @Test void freeTextWithContradictionIsWithheld() throws Exception {
    var r=engine((q,n,req,d)->reply(HEAP+".")).run(query("Explain heaps","TEXT",Policy.VERIFIED));
    assertEquals("ABSTAIN_CONTRADICTED",r.status());
    assertEquals("",r.answer());
  }
}
