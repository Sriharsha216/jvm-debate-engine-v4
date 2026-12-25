"""Paired audit. Baseline and evidence gate use exactly the same votes."""
import json,sys,time,subprocess,urllib.request,hashlib,csv,os,argparse,socket,statistics
from pathlib import Path
R=Path(__file__).resolve().parents[2]
def stats(out):
    rows=[json.loads(l) for l in (out/'traces.jsonl').read_text().splitlines()]
    tasks=json.loads((R/'datasets/claims-v41.json').read_text())
    assert len(rows)==len(tasks)
    compact=[]
    for (q,truth),item in zip(tasks,rows):
        x=item['trace']
        assert item['question']==q and x['type']=='CLAIM' and x['policy']=='VERIFIED'
        v=x['verification']
        calls={c['role']:c for c in x['calls']}
        votes=[calls.get(role,{}).get('key','') for role in ('proposer','independent','critic')]
        majority=next((a for a in ('TRUE','FALSE') if votes.count(a)>=2),'')
        assert v['majority']==majority
        expected='' if truth is None else str(truth).upper()
        assert x['answer']==(majority if majority and majority==expected else '')
        assert v['falseConsensus']==bool(expected and majority and majority!=expected and votes.count(majority)==3)
        compact.append(dict(question=q,expected=expected,proposer=votes[0],blind=votes[1],critic=votes[2],
            majority=majority,after_gate=x['answer'],unanimous_wrong=v['falseConsensus'],status=v['status'],
            latency_ms=x['elapsedMs'],timely=x['onTime'],calls=len(x['calls'])))
    with (out/'paired.csv').open('w',newline='',encoding='utf8') as f:
        w=csv.DictWriter(f,fieldnames=list(compact[0]),lineterminator='\n')
        w.writeheader()
        w.writerows(compact)
    known=[v for v in compact if v['expected']]
    recap=dict(run_mode=rows[0]['trace']['mode'],requests=len(rows),known=len(known),
        calls=sum(v['calls'] for v in compact),unanimous_wrong=sum(v['unanimous_wrong'] for v in known),
        median_request_ms=statistics.median(v['latency_ms'] for v in compact),
        unknown_abstentions=sum(not v['after_gate'] and not v['expected'] for v in compact),
        on_time=sum(v['timely'] for v in compact))
    for method in ('majority','after_gate'):
        n=sum(bool(v[method]) for v in known)
        correct=sum(v[method]==v['expected'] for v in known)
        recap[method]=dict(answered=n,correct=correct,wrong=n-correct,abstained=len(known)-n)
    (out/'summary.json').write_text(json.dumps(recap,indent=2)+'\n')
    print(recap,flush=True)
def main():
    arg=argparse.ArgumentParser()
    arg.add_argument('--out',type=Path,required=True)
    arg.add_argument('--primary',default='qwen2.5:0.5b')
    arg.add_argument('--reviewer',default='smollm2:135m')
    arg.add_argument('--demo',action='store_true')
    arg.add_argument('--analyze',action='store_true')
    arg.add_argument('--jar',type=Path,default=R/'dist/jvm-debate-engine-v4.jar')
    opts=arg.parse_args()
    out=opts.out.resolve()
    if opts.analyze:return stats(out)
    out.mkdir(exist_ok=False,parents=True)
    (out/'status.txt').write_text('INCOMPLETE\n')
    with socket.socket() as s:
        s.bind(('127.0.0.1',0)); port=s.getsockname()[1]
    java=str(Path(os.environ['JAVA_HOME'])/'bin/java') if os.environ.get('JAVA_HOME') else 'java'
    cmd=[java,'--enable-preview','-Xmx512m','-Djvmdebate.threads=2','-jar',str(opts.jar),'serve','--port',str(port)]
    if opts.demo:cmd.append('--demo')
    base='http://127.0.0.1:'+str(port)+'/api/'
    def get(path,body=None):
        req=urllib.request.Request(base+path,data=json.dumps(body).encode() if body else None,headers={'Content-Type':'application/json'})
        with urllib.request.urlopen(req,timeout=90) as f:return json.load(f)
    p=subprocess.Popen(cmd)
    try:
        for _ in range(100):
            if p.poll() is not None:raise RuntimeError('Server stopped')
            try:get('health');break
            except OSError:time.sleep(.15)
        inventory=get('status')
        selected=['fixture','fixture'] if opts.demo else [opts.primary,opts.reviewer]
        if not all(m in inventory['models'] for m in selected):raise RuntimeError('Install both local models first')
        settings={'model':selected[0],'verifier':selected[1],'type':'CLAIM','policy':'VERIFIED','deadlineMs':60000,'tokens':320,'seed':42}
        if not opts.demo:
            with urllib.request.urlopen('http://127.0.0.1:11434/api/tags') as f:
                digests={m['name']:m['digest'] for m in json.load(f)['models'] if m['name'] in selected}
            with urllib.request.urlopen('http://127.0.0.1:11434/api/version') as f:version=json.load(f)['version']
        else:digests={};version='fixture'
        meta=dict(settings=settings,jar=hashlib.sha256(opts.jar.read_bytes()).hexdigest(),digests=digests,ollama=version,
           java=subprocess.check_output([java,'-version'],text=True,stderr=subprocess.STDOUT),reported_cpus=os.cpu_count())
        (out/'environment.json').write_text(json.dumps(meta,indent=2)+'\n')
        with (out/'traces.jsonl').open('x',encoding='utf8') as outlog:
            for i,(q,_) in enumerate(json.loads((R/'datasets/claims-v41.json').read_text())):
                result=get('ask',dict(settings,question=q))
                outlog.write(json.dumps({'question':q,'trace':result})+'\n')
                outlog.flush()
                print(i+1,result['status'],result['consensus'],result['elapsedMs'],flush=True)
        stats(out)
        (out/'status.txt').write_text('COMPLETE\n')
    finally:
        p.terminate()
        try:p.wait(timeout=8)
        except subprocess.TimeoutExpired:p.kill();p.wait()
if __name__=='__main__':main()
