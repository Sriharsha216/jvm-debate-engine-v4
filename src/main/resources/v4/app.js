"use strict";
const $=id=>document.getElementById(id);
const examples=[["18 + 24","NUMERIC"],["Which is the largest number?\nA) 3\nB) 7\nC) 5","CHOICE"],["When can adding Java virtual threads fail to improve throughput?","TEXT"],["A heap requires unique keys","CLAIM"]];
const info={
  SINGLE:"One proposal, no reviewer. A conflicting answer remains visible for baseline comparison.",
  ADAPTIVE:"Uses the time left, predicted latency, memory and budget to decide whether to request more work.",
  GUIDED:"Uses a JSON schema. Text requires two distinct sentences with fewer than 35 words in total.",
  VERIFIED:"Requests a blind second solution and a critique. Agreement alone does not verify correctness.",
  SEQUENTIAL:"The two reviews run one after the other under the same shared budget.",
  LEARNED:"Uses a fitted gain estimate from a separate calibration run, then applies resource checks."
};
let state, busy=false, current, historyList=[], ready=false;
const el=(tag,value,cls)=>{const node=document.createElement(tag);if(value!==null)node.textContent=value;if(cls)node.className=cls;return node};
const sec=ms=>ms==null||ms<0?"—":(ms/1000).toFixed(2)+" s";
const pretty=x=>x.replaceAll("_"," ").toLowerCase();
const replace=(id,v)=>$(id).replaceChildren(...v);
const bar=(start,width)=>{
  const track=el("div",null,"bar"), strip=el("div",null);
  strip.style.marginLeft=start+"%";strip.style.width=width+"%";track.append(strip);return track;
};
async function request(endpoint,query){
  const resp=await fetch("/api/"+endpoint,query?{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify(query)}:{});
  const body=await resp.json();if(!resp.ok)throw Error(body.error||"Request failed");return body;
}
function sync(){
  $("ask").disabled=$("compare").disabled=busy||!ready;
  $("refresh").disabled=busy;$("download").disabled=!current||busy;
  for(const e of $("setup").elements) if(!["ask","compare"].includes(e.id))e.disabled=busy;
  const type=$("type").value;
  $("catalogLabel").hidden=type!=="CLAIM";
  if(["CLAIM","TEXT"].includes(type)){
    $("reference").value=$("source").value="";
    $("reference").disabled=$("source").disabled=true;
  }
  $("explain").textContent=info[$("policy").value]+(type==="CLAIM"?" Evidence covers the listed claims and selected variations. Other claims stay unverified.":"");
}
async function refresh(reset=false){
  ready=false;sync();
  try{
    state=await request("status");
    if(reset){
      const facts=await request("catalog");
      replace("catalog",[new Option("Choose a statement…",""),...facts.map(f=>new Option(f.statement,f.statement))]);
    }
    let demo=state.mode==="DEMO";
    $("mode").textContent=demo?"DEMO":state.connected?"OLLAMA":"OFFLINE";
    $("mode").className=state.connected&&!demo?"live":"";
    const installed=state.models.filter(n=>!n.endsWith("-cloud")&&!n.endsWith(":cloud"));
    for(const id of ["model","verifier"]){
      const old=reset?null:$(id).value;
      replace(id,installed.map(n=>new Option(demo?"Fixture":n,n)));
      $(id).value=installed.includes(old)?old:installed.includes(state.defaults[id])?state.defaults[id]:installed[0]||"";
    }
    if(reset){
      $("seconds").value=state.defaults.deadlineMs/1000;
      $("tokens").value=state.defaults.tokens;$("seed").value=state.defaults.seed;
      $("question").value=state.defaults.question;$("type").value=state.defaults.type;
      $("reference").value=$("source").value="";
      $("policy").value=demo?"VERIFIED":state.defaults.policy;
    }
    $("policy").querySelector('[value="LEARNED"]').disabled=!state.router;
    $("slots").textContent=state.slots;
    resources(state.resources);
    ready=state.connected&&installed.length>0;
    $("banner").hidden=!demo&&ready;
    $("banner").textContent=demo?"Demo mode · Synthetic replies only. Try Heap claim to see a unanimous error caught by a counterexample.":!state.connected?
    "Ollama is offline. Start Ollama, then press ↻ to reconnect. You can also launch the engine with --demo.":
    "No local models found. Run ollama pull qwen2.5:0.5b and press ↻ to update the list.";
  }catch(e){$("banner").hidden=false;$("banner").textContent=e.message;}
  sync();
}
function resources(r){$("ram").textContent=(r.availableMiB/1024).toFixed(1)+" GiB";$("heap").textContent=(r.heapRatio*100).toFixed(1)+"%";}
function roles(data){
  const desc={proposer:"Draft an initial answer",independent:"Solve without seeing the proposal",critic:"Inspect the original proposal",synthesizer:"Resolve conflicting answers"};
  const rows=Object.entries(desc).map(([name,description],i)=>{
    const call=data?.calls.find(x=>x.role===name);
    const row=el(call?"details":"div",null,"role");
    const head=el(call?"summary":"div",null,"rolehead"),meta=el("div",null);
    meta.append(el("b",name),el("small",call?call.model+" · "+pretty(call.status)+(call.status==="COMPLETE"&&!call.key?(data.type==="CLAIM"&&call.text==="UNKNOWN"?" · abstained":" · invalid format"):""):description));
    head.append(el("i","0"+(i+1)),meta,el("span",call?sec(call.durationMs)+"  ⌄":data?"Skipped":"—","time"));
    if(call){
      const scale=100/Math.max(data.elapsedMs,1);
      const wrap=el("summary",null);wrap.style.listStyle="none";
      const line=el("span",null,"rolehead");line.append(...head.childNodes);
      wrap.append(line,bar(call.startMs*scale,call.durationMs*scale));
      const text=call.text||call.detail||"No complete response";
      row.append(wrap,el("div",text+"\n\nStart "+sec(call.startMs)+" · "+(call.outputTokens<0?"Unknown output tokens":call.outputTokens+" output tokens"),"body"));
    }else row.append(head);
    return row;
  });
  replace("roles",rows);$("count").textContent=data?data.calls.length+" calls":"Planned roles";
}
function panel(style,header,content,answer){
  $("result").className="answer "+style;
  const nodes=[el("small",header)];if(answer)nodes.push(el("strong",answer));nodes.push(el("p",content));replace("result",nodes);
}
function present(item,index=0){
  if(busy)return;
  current=item;
  const r=item.results[index];
  $("elapsed").textContent=sec(r.elapsedMs);$("first").textContent=sec(r.firstUsableMs);
  $("usage").textContent=r.allCountsKnown?r.knownTokens:r.knownTokens?r.knownTokens+"+":"—";
  $("usage").title="Known generated tokens. + means some token counts are unavailable.";
  $("comparison").hidden=item.results.length<2;
  const max=Math.max(...item.results.map(x=>x.elapsedMs),1);
  replace("comparison",item.results.map((a,i)=>{
    const btn=el("button",null,i===index?"chosen":"");
    btn.append(el("span",pretty(a.policy)),bar(0,a.elapsedMs*100/max),el("span",sec(a.elapsedMs)));
    btn.onclick=()=>present(item,i);return btn;
  }));
  const warning=!r.onTime||!r.answer||["CONFLICT","CONTRADICTED","UNVERIFIED"].includes(r.evidenceStatus)||r.consensus==="FALSE_CONSENSUS";
  const v=r.verification;
  const checks=[];
  if(v){
    const unique=new Set();
    for(const f of v.findings){
      if(!f.id||unique.has(f.id))continue;
      unique.add(f.id);
      const box=el("div",null,"finding");
      box.append(el("b",pretty(f.status)),el("p",f.reason));
      if(/^https:\/\/docs\.(oracle\.com|python\.org)\//.test(f.source)){
        const a=el("a",f.source.includes("oracle.com")?"Java SE 25 documentation ↗":"Python heap invariant ↗");
        a.href=f.source;a.target="_blank";a.rel="noopener noreferrer";box.append(a);
      }
      checks.push(box);
    }
    const unknown=v.findings.filter(f=>!f.id).length;
    if(unknown)checks.push(el("p",unknown+" statement(s) outside the supported list. Check these manually.","hint"));
  }
  replace("evidenceChecks",checks);
  const note=v?"\nEvidence · "+pretty(v.status)+(v.majority?" · Raw vote "+v.majority:""):r.evidence?"\n"+r.evidenceSource+" → "+r.evidence+" · "+pretty(r.evidenceStatus):"\nNo external check performed.";
  panel(warning?"warn":"",r.mode+" · "+pretty(r.status)+(r.onTime?"":" · late"),
        item.query.question+"\n"+pretty(r.consensus)+(r.sameModel?" · same model":"")+note,r.answer||(r.status.startsWith("ABSTAIN")?"Answer withheld":"No usable answer"));
  roles(r);resources(r.endResources);
  const list=el("details",null);
  list.append(el("summary","Scheduling decisions · "+r.reservedTokens+" tokens reserved"));
  for(const a of r.decisions)list.append(el("p",a.role+" · "+pretty(a.reason)+" · "+sec(a.remainingMs)+" left · "+sec(a.forecastMs)+" predicted"));
  replace("policylog",[list]);sync();
}
function history(){
  const items=historyList.map(item=>{
    let r=item.results[0],btn=el("button",null,"past");
    btn.append(el("b",item.query.question),el("span",item.results.length>1?"Comparison":"Strategy · "+pretty(r.policy)),el("small",item.time));
    btn.onclick=()=>present(item);return btn;
  });
  replace("history",items.length?items:[el("p","Runs stay in this tab until you refresh or clear them.","muted")]);
}
async function run(compare){
  if(busy||!ready||!$("setup").reportValidity())return;
  const q={};for(const id of ["question","type","policy","model","verifier","reference","source"])q[id]=$(id).value;
  if(["TEXT","CLAIM"].includes(q.type))q.reference=q.source="";
  q.tokens=+$("tokens").value;q.seed=+$("seed").value;q.deadlineMs=Math.round(1000*+$("seconds").value);
  current=null;busy=true;sync();roles(null);replace("evidenceChecks",[]);$("comparison").hidden=true;
  $("usage").textContent=$("first").textContent="—";replace("policylog",[]);
  let t=performance.now();const timer=setInterval(()=>$("elapsed").textContent=sec(performance.now()-t),100);
  panel("wait",compare?"Comparing strategies":"Running debate",compare?"Single, full verification and adaptive run in that order. Each has its own deadline.":"Waiting for the local model. The timeline will appear when the run ends.");
  try{
    const r=await request(compare?"benchmark":"ask",q);
    const item={query:q,results:compare?r:[r],time:new Date().toLocaleTimeString([], {hour:"2-digit",minute:"2-digit"})};
    historyList.unshift(item);historyList=historyList.slice(0,20);history();busy=false;present(item);
  }catch(e){panel("warn","Run failed",e.message);}
  finally{clearInterval(timer);busy=false;sync();}
}
$("setup").onsubmit=e=>{e.preventDefault();run(false);};
$("compare").onclick=()=>run(true);$("refresh").onclick=()=>refresh();$("reset").onclick=()=>refresh(true);
$("clear").onclick=()=>{historyList=[];history();};
$("policy").onchange=sync;$("type").onchange=sync;
$("download").onclick=()=>{
  const blob=new Blob([JSON.stringify(current,null,2)],{type:"application/json"});
  const a=el("a",null);a.download="debate-"+current.results[0].id+".json";a.href=URL.createObjectURL(blob);
  a.click();setTimeout(()=>URL.revokeObjectURL(a.href),1000);
};
$("catalog").onchange=()=>{if($("catalog").value)$("question").value=$("catalog").value;};
$("question").oninput=()=>{$("catalog").value="";};
document.querySelectorAll("[data-example]").forEach(btn=>btn.onclick=()=>{
  const [q,t]=examples[+btn.dataset.example];$("question").value=q;$("type").value=t;$("catalog").value="";
  if(t==="CLAIM")$("policy").value="VERIFIED";
  $("reference").value=$("source").value="";sync();
});
roles(null);refresh(true);
