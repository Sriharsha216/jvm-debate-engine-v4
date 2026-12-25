"""Regenerate the phone-friendly notebook from a locally built V4 release."""
import ast, base64, hashlib, io, json, textwrap, zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / 'colab' / 'JVM_Debate_V4_Colab.ipynb'
files = ['dist/jvm-debate-engine-v4.jar','LICENSE','third-party/NOTICE.md','third-party/Apache-2.0.txt',
         'scripts/v4/analyze.py','scripts/v4/claims.py','scripts/v4/colab_runtime.py','datasets/claims-v41.json','scripts/v4/train_router.py','datasets/v4-smoke.json',
         'datasets/routing-practice.json','datasets/calibration.json','datasets/test.json',
         'datasets/pilot.json','datasets/research-manifest.json']
buf = io.BytesIO()
with zipfile.ZipFile(buf,'w',compression=zipfile.ZIP_DEFLATED,compresslevel=9) as z:
    for file in files:
        z.writestr(file,(ROOT/file).read_bytes())
blob = buf.getvalue()
cells = []

def cell(src, code=True):
    src=textwrap.dedent(src).strip()+'\n'
    entry={'cell_type':'code' if code else 'markdown','id':f'jvm-v4-{len(cells):02}',
           'source':src.splitlines(keepends=True),'metadata':{}}
    if code:
        ast.parse(src)
        entry.update(execution_count=None,outputs=[])
    cells.append(entry)

cell("""

# JVM Debate Engine V4.1
**Evidence check** · Try a heap claim, review three votes and inspect the source.

**Sri Harsha Nunna** · Java 25 · Local inference in your Colab runtime

Open this notebook in Colab, connect a Linux x86-64 runtime and run the cells in order. The first run downloads Java and, in live mode, checksum-pinned Ollama and model weights (about 2.5 GB in total). The default runs one claim with two small models. Choose DEMO to skip inference. A CPU runtime is sufficient for the small example. Download size and time depend on the runtime. No paid API key or public server is needed.

The JAR, data and analysis scripts are embedded below. The full source code is in the project ZIP. Toggle DEMO for a synthetic check with no model download. Keep private questions out of saved results. The download cell exports prompts, answers, traces and scores.

**Phone tip** · Colab lo notebook upload chesi Runtime → Run all select cheyyi. First run ki internet kavali. Disconnect ayithe local results povachu. Results ZIP download chesuko.
""",False)
cell('''
#@title 1 · Choose your run
DEMO = False #@param {type:"boolean"}
TWO_MODELS = True #@param {type:"boolean"}
QUESTION = "A heap requires unique keys" #@param {type:"string"}
ANSWER_TYPE = "CLAIM" #@param ["CLAIM","NUMERIC","CHOICE","TEXT"]
STRATEGY = "VERIFIED" #@param ["VERIFIED","GUIDED","ADAPTIVE","SINGLE","SEQUENTIAL"]
SAVE_TO_DRIVE = False #@param {type:"boolean"}
RUN_CLAIM_SUITE = False #@param {type:"boolean"}
RUN_BENCHMARK = False #@param {type:"boolean"}
EXPERIMENT = "evidence-41" #@param {type:"string"}
''')
encoded='\n'.join('    "'+line+'"' for line in textwrap.wrap(base64.b64encode(blob).decode(),512))
cell('''#@title 2 · Unpack and check the embedded project
import base64, hashlib, io, json, os, platform, re, shutil, subprocess, sys, time, urllib.request, uuid, zipfile
from pathlib import Path
ROOT = Path("/content/jvm-debate-v41")
ROOT.mkdir(exist_ok=True,parents=True)
os.chdir(ROOT)
data = base64.b64decode((
'''+encoded+'''
), validate=True)
if hashlib.sha256(data).hexdigest() != "'''+hashlib.sha256(blob).hexdigest()+'''":
    raise ValueError("Embedded archive changed. Open the original notebook.")
with zipfile.ZipFile(io.BytesIO(data)) as z:
    if z.namelist() != '''+repr(files)+''':
        raise ValueError("Unexpected file list")
    for name in z.namelist():
        p = ROOT / name
        p.parent.mkdir(parents=True, exist_ok=True)
        if not p.resolve().is_relative_to(ROOT.resolve()):
            raise ValueError("Unexpected path")
        p.write_bytes(z.read(name))
del data
print("JAR SHA-256", hashlib.sha256(Path("dist/jvm-debate-engine-v4.jar").read_bytes()).hexdigest())
''')
cell('''
#@title 3 · Install Java 25 and start the local model service
if platform.system() != "Linux" or platform.machine() != "x86_64":
    raise RuntimeError("Use a standard Linux x86-64 Colab runtime.")
def run(*args, **kw):
    return subprocess.run(list(map(str,args)),check=True,**kw)
import runpy
runtime=runpy.run_path("scripts/v4/colab_runtime.py")
cache=ROOT/"runtime"
backend=runtime["prepare"](cache,demo=DEMO,two=TWO_MODELS)
JAVA=Path(os.environ["JAVA_HOME"])/"bin/java"
BASE=[str(JAVA),"-Xlog:disable","-Xlog:all=warning:stderr","--enable-preview","-Xmx512m","-Djvmdebate.threads=2","-jar","dist/jvm-debate-engine-v4.jar"]
MODEL="qwen2.5:0.5b"
REVIEWER="smollm2:135m" if TWO_MODELS else MODEL
COMMON=(["--demo"] if DEMO else ["--model",MODEL,"--verifier",REVIEWER])+["--slots","1","--tokens","320","--deadline","60000"]
print("Ready", "DEMO" if DEMO else "LIVE")
''')
cell('''
#@title 4 · Ask the agents
# The V4 CLI emits one compact JSON object per request. Some JVMs also
# print timestamped container warnings on standard output.
def java_json(command, *args):
    required = {
        "ask": {"mode","policy","status","elapsedMs","answer","consensus","evidenceStatus","calls"},
        "metrics": {"totalEvents","inferenceCalls","policyDecisions"},
    }[command]
    proc = subprocess.run([*BASE,command,*map(str,args)],capture_output=True,
                          text=True,encoding="utf-8",errors="replace")
    candidates = []
    if proc.returncode == 0:
        # Only accept complete top-level objects with the requested result fields.
        # A model reply can itself contain braces or JSON. Never parse inside it.
        for line in proc.stdout.split("\\n"):
            line = line.strip().lstrip("\\ufeff").strip()
            if not line.startswith("{"):
                continue
            try:
                obj = json.loads(line)
            except json.JSONDecodeError:
                continue
            if isinstance(obj,dict) and required.issubset(obj):
                candidates.append(obj)
    if len(candidates)==1:
        return candidates[0]
    # Diagnostics stay in this runtime, outside Drive and the shared results ZIP.
    logs = ROOT/"diagnostics"
    logs.mkdir(exist_ok=True)
    path = logs/(command+"-"+uuid.uuid4().hex+".log")
    path.write_text(f"Exit code {proc.returncode}\\nSTDERR\\n{proc.stderr}\\nSTDOUT\\n{proc.stdout}",encoding="utf-8")
    raise RuntimeError(f"Java {command} returned {len(candidates)} usable results (exit {proc.returncode}). "
                       f"See {path} in the runtime. This file may contain private input.")

if not re.fullmatch(r"[a-zA-Z0-9_-]{1,48}",EXPERIMENT):
    raise ValueError("Use letters, digits, underscores or hyphens in EXPERIMENT.")
LABEL=EXPERIMENT+("-demo" if DEMO else "-live")
OUT=ROOT/"outputs"/LABEL
OUT.mkdir(exist_ok=True,parents=True)
BACKUP=None
if SAVE_TO_DRIVE:
    from google.colab import drive
    drive.mount("/content/drive")
    BACKUP=Path("/content/drive/MyDrive/JVM-Debate-V4")/LABEL
    BACKUP.mkdir(parents=True,exist_ok=True)
    for f in BACKUP.rglob("*"):
        if f.is_file() and f.suffix in {".json",".csv",".jsonl",".txt"}:
            dest=OUT/f.relative_to(BACKUP)
            dest.parent.mkdir(exist_ok=True,parents=True)
            if not dest.exists(): shutil.copyfile(f,dest)
            elif (dest.parent.name=="rows" or dest.name=="plan.json") and dest.read_bytes()!=f.read_bytes():
                raise ValueError("Backup mismatch. Pick a new EXPERIMENT label.")
def sync_results():
    if not BACKUP: return
    for f in OUT.rglob("*"):
        if f.is_file() and f.suffix in {".json",".csv",".jsonl",".txt"}:
            dest=BACKUP/f.relative_to(OUT)
            dest.parent.mkdir(exist_ok=True,parents=True)
            if dest.exists() and dest.read_bytes()==f.read_bytes(): continue
            tmp=dest.with_suffix(".tmp")
            shutil.copyfile(f,tmp)
            os.replace(tmp,dest)
name=uuid.uuid4().hex
recording=ROOT/(name+".jfr")
args=["ask",*COMMON,"--question",QUESTION,"--type",ANSWER_TYPE,"--policy",STRATEGY,"--jfr",recording]
trace=java_json(*args)
answer_file=OUT/("ask-"+name+".json")
def save_answer(metrics):
    payload=dict(question=QUESTION,trace=trace,metrics=metrics)
    temp=answer_file.with_suffix(".tmp")
    temp.write_text(json.dumps(payload,indent=2),encoding="utf-8")
    temp.replace(answer_file)
save_answer(None)
try:
    metrics=java_json("metrics","--jfr",recording)
    save_answer(metrics)
finally:
    sync_results()
print(trace["mode"],trace["policy"],trace["status"],trace["elapsedMs"],"ms")
print(trace["answer"] or "No usable answer")
print("Agreement",trace["consensus"],"• Evidence",trace["evidenceStatus"])
for c in trace["calls"]:
    print(c["role"],c["model"],c["status"],c["durationMs"],"ms",c["key"] or ("UNKNOWN" if c.get("text")=="UNKNOWN" else "no valid answer"))
if trace.get("verification"):
    for finding in trace["verification"]["findings"]:
        print(finding["status"], finding["reason"], finding["source"])
print("JFR calls",metrics["inferenceCalls"])
''')
cell('''
## Optional benchmark

Enable RUN_CLAIM_SUITE for the 20-statement regression check with 60 planned calls. RUN_BENCHMARK separately enables a two-question strategy comparison. Both are off by default. Change EXPERIMENT for a different plan, dataset, machine, JDK or model. Each batch appends at most three rows. Repeat cell 5 to resume. Enable Drive in cell 1 before starting if persistent storage is desired. Drive receives copies after each committed row. Only use a trusted backup folder. A changed runtime can require a fresh experiment.

The practice questions, smoke checks and published V3 results have different roles. Never use these small checks as evidence of a general improvement.
''',False)
cell('''
#@title 5 · Compare three strategies and resume from checkpoints
if RUN_CLAIM_SUITE:
    study=OUT/("claims-"+uuid.uuid4().hex[:10])
    try:
        run(sys.executable,"-u","scripts/v4/claims.py","--out",study,
            *(["--demo"] if DEMO else ["--primary",MODEL,"--reviewer",REVIEWER]))
    finally:
        sync_results()
if RUN_BENCHMARK:
    directory=OUT/"benchmark"
    for _ in range(2):
        cmd=[*BASE,"bench",*COMMON,"--data","datasets/v4-smoke.json","--limit","2","--out",str(directory),
             "--policies","SINGLE,ADAPTIVE,VERIFIED","--batch","3"]
        proc=subprocess.Popen(cmd,stdout=subprocess.PIPE,text=True)
        try:
            for line in proc.stdout:
                print(line.strip(),flush=True)
                if re.match(r"^\\d+/\\d+ ",line): sync_results()
            if proc.wait(): raise RuntimeError("Benchmark failed. Inspect the error and plan above.")
        finally:
            if proc.poll() is None:
                proc.terminate()
                proc.wait()
            sync_results()
        run(sys.executable,"scripts/v4/analyze.py",directory,stdout=subprocess.DEVNULL)
        stats=json.loads((directory/"analysis.json").read_text(encoding="utf-8"))
        sync_results()
        if stats["complete"]: break
    print("Committed",stats["rows"],"of",stats["planRows"],"trials")
    for strategy,values in stats["policies"].items():
        print(strategy,values["timely"],"timely correct out of",values["n"])
''')
cell('''
#@title 6 · Download your results
from google.colab import files
archive=ROOT/(LABEL+"-results.zip")
with zipfile.ZipFile(archive,"w",compression=zipfile.ZIP_DEFLATED) as z:
    for f in sorted(OUT.rglob("*")):
        if f.is_file() and f.suffix in {".json",".csv",".jsonl",".txt"}: z.write(f,f.relative_to(OUT))
print(archive)
files.download(str(archive))
''')
book={'nbformat':4,'nbformat_minor':5,'metadata':{'colab':{'name':OUT.name,'provenance':[]},
      'kernelspec':{'name':'python3','display_name':'Python 3','language':'python'},
      'language_info':{'name':'python','version':'3.12'}},'cells':cells}
OUT.parent.mkdir(exist_ok=True,parents=True)
OUT.write_text(json.dumps(book,ensure_ascii=False,indent=1),encoding='utf-8')
print(OUT.name,OUT.stat().st_size)
