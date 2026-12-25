package io.jvmdebate.v4;

import java.util.*;
import java.util.function.*;
import java.util.regex.Pattern;

/** Auditable, closed-domain evidence. No external calls or model-generated citations. */
public final class ClaimVerifier {
  public enum Status { VERIFIED, CONTRADICTED, UNVERIFIED }
  public record Fact(String id, String statement, boolean truth, String source, String reason) {}
  public record Finding(String claim, String id, Status status, String source, String reason) {}
  public record Review(Status status, String majority, boolean falseConsensus, int votes,
                       List<Finding> findings) {}
  private static final String API = "https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/";
  private static final String JVMS = "https://docs.oracle.com/javase/specs/jvms/se25/html/jvms-2.html#jvms-2.5.";
  private static final String HEAP = "https://docs.python.org/3/library/heapq.html";
  private static final Map<String,Fact> INDEX = new LinkedHashMap<>();
  private static final List<Fact> CATALOG = new ArrayList<>();
  private ClaimVerifier() {}

  static String normalize(String s) {
    return s.strip().replaceAll("(?U)\\s+"," ").toLowerCase(Locale.ROOT)
        .replaceFirst("^(?:true or false|claim):\\s*", "").replaceFirst("[.?]$","").strip();
  }
  private static void add(String id, boolean truth, String url, String reason, String... phrases) {
    var fact = new Fact(id,phrases[0],truth,url,reason);
    CATALOG.add(fact);
    for (String p : phrases)
      if (INDEX.putIfAbsent(normalize(p),fact)!=null) throw new IllegalStateException("Duplicate claim "+p);
  }
  private static boolean acceptsNull(Collection<String> c) {
    try { return c.add(null) && c.size()==1; } catch (NullPointerException e) { return false; }
  }
  private static void collection(String name, Collection<String> c) {
    boolean accepts = acceptsNull(c);
    String url = API+"util/"+name+".html";
    String result = "Java "+Runtime.version().feature()+" probe: "+name+".add(null) "+
                    (accepts ? "stored a null element." : "threw NullPointerException.");
    for(boolean positive : List.of(true,false)) {
      add(name + (positive ? ".null" : ".noNull"), accepts==positive, url,result,
          name+(positive ? " allows null elements" : " rejects null elements"),
          "Java "+name+(positive ? " permits null elements" : " does not permit null elements"),
          name+(positive ? " accepts null" : " does not allow null elements"));
    }
  }
  static {
    int[] h={1,3,2,3};
    if (Arrays.stream(h).distinct().count()>=h.length) throw new AssertionError("No duplicate");
    for(int i=1;i<h.length;i++) if(h[(i-1)/2]>h[i]) throw new AssertionError("Invalid witness");
    String witness = "Min-heap [1, 3, 2, 3] has two 3s and each parent is at most its children.";
    add("heap_allows_duplicates",true,HEAP,witness,"A binary min-heap can contain duplicate keys",
        "A min-heap can contain duplicates","Heaps allow duplicate keys","A heap can contain duplicate keys");
    add("heap_requires_unique_keys",false,HEAP,witness,"A binary min-heap requires unique keys",
        "A heap requires unique keys","A heap cannot contain duplicate keys","A min-heap cannot contain duplicates",
        "Heaps require unique keys","A heap has no duplicate keys");
    collection("HashSet",new HashSet<>());
    collection("PriorityQueue",new PriorityQueue<>());
    collection("ArrayList",new ArrayList<>());
    collection("ArrayDeque",new ArrayDeque<>());
    var map=new HashMap<String,String>();
    map.put(null,"value");
    String mapSource=API+"util/HashMap.html";
    String mr="A new HashMap stores and retrieves a mapping for a null key.";
    add("HashMap.null",map.containsKey(null),mapSource,mr,"HashMap permits a null key","Java HashMap allows a null key");
    add("HashMap.noNull",!map.containsKey(null),mapSource,mr,"HashMap rejects null keys","HashMap does not permit a null key");
    String thread=API+"lang/Thread.html";
    var virtual=Thread.ofVirtual().unstarted(()->{});
    String vr="Thread.ofVirtual().unstarted(...).isDaemon() returns "+virtual.isDaemon()+".";
    add("virtual.daemon",virtual.isDaemon(),thread,vr,"Java virtual threads are daemon threads","Virtual threads in Java are daemon threads");
    add("virtual.nonDaemon",!virtual.isDaemon(),thread,vr,"Java virtual threads are non-daemon threads","Java virtual threads are not daemon threads");
    String stack="JVMS 2.5.2 specifies a private JVM stack for each JVM thread.";
    String heap="JVMS 2.5.3 specifies a heap shared by JVM threads for instances and arrays.";
    add("stack.private",true,JVMS+"2",stack,"Each JVM thread has a private JVM stack","Every JVM thread has its own JVM stack");
    add("stack.shared",false,JVMS+"2",stack,"All JVM threads share one JVM stack","All Java threads share the same JVM stack");
    add("heap.shared",true,JVMS+"3",heap,"The JVM heap is shared by all JVM threads","All JVM threads share the JVM heap");
    add("heap.private",false,JVMS+"3",heap,"Each JVM thread has a private JVM heap","Every JVM thread has its own JVM heap");
  }
  public static List<Fact> catalog(){return List.copyOf(CATALOG);}
  static Finding check(String statement,String vote){
    Fact f=INDEX.get(normalize(statement));
    if(f==null)return new Finding(statement,"",Status.UNVERIFIED,"","Outside the documented claim list.");
    Status state = !Set.of("TRUE","FALSE").contains(vote) ? Status.UNVERIFIED
        : (vote.equals("TRUE")==f.truth() ? Status.VERIFIED : Status.CONTRADICTED);
    return new Finding(statement,f.id(),state,f.source(),f.reason());
  }
  static Review votes(String statement,List<String> answers,boolean single){
    long yes=answers.stream().filter("TRUE"::equals).count();
    long no=answers.stream().filter("FALSE"::equals).count();
    int threshold=single?1:2;
    String majority = yes>=threshold && yes>no ? "TRUE" : no>=threshold && no>yes ? "FALSE":"";
    var fact=check(statement,majority);
    boolean unanimous=answers.size()>=2 && (yes==answers.size() || no==answers.size());
    return new Review(fact.status(),majority,unanimous && fact.status()==Status.CONTRADICTED,
                      (int)(yes+no),List.of(fact));
  }
  // Exact sentence matching. The additional pattern covers one observed false heap assertion.
  private static final Pattern FALSE_HEAP=Pattern.compile(
      "^a (?:binary min-|min-)?heap is a tree-like data structure where elements are organized from smallest to largest, with no duplicate keys$");
  public static Review inspect(String text) {
    List<Finding> facts=new ArrayList<>();
    if(text!=null && !text.isBlank() && text.length()<=8192){
      for(String s:text.strip().split("(?<=[.!?])\\s+|[\\r\\n]+")){
        if(s.isBlank())continue;
        if(s.strip().endsWith("?"))facts.add(new Finding(s,"",Status.UNVERIFIED,"","Question, not an assertion."));
        else if(FALSE_HEAP.matcher(normalize(s)).matches()){
          var f=check("A heap requires unique keys","TRUE");
          facts.add(new Finding(s,f.id(),f.status(),f.source(),f.reason()));
        } else {
          // A question prefix is accepted only in the explicit CLAIM path.
          if(s.matches("(?i)^\\s*true or false:.*"))facts.add(new Finding(s,"",Status.UNVERIFIED,"","Ambiguous prompt."));
          else facts.add(check(s,"TRUE"));
        }
      }
    }
    var status=facts.stream().anyMatch(f->f.status()==Status.CONTRADICTED)?Status.CONTRADICTED:
      !facts.isEmpty() && facts.stream().allMatch(f->f.status()==Status.VERIFIED)?Status.VERIFIED:Status.UNVERIFIED;
    return new Review(status,"",false,0,List.copyOf(facts));
  }
}
