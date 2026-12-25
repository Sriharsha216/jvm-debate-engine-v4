"""Recompute archived outcomes offline. Run from a release with Python 3.10+ and JDK 25."""
import csv,io,json,zipfile,hashlib,tempfile,subprocess,os,shutil,collections
from pathlib import Path
import score_replay,claims
R=Path(__file__).resolve().parents[2]
A=R/'studies/archive'
J=R/'dist/jvm-debate-engine-v4.jar'
def sha(b):return hashlib.sha256(b).hexdigest()
def check(ok,label):
    if not ok:raise ValueError(label)
def read(z,name):
    paths=[p for p in z.namelist() if p==name or p.endswith('/'+name)]
    check(len(paths)==1,name)
    return z.read(paths[0])
def table(z,name):return list(csv.DictReader(io.StringIO(read(z,name).decode('utf-8-sig'))))
def java(*args):
    bin=str(Path(os.environ['JAVA_HOME'])/'bin/java') if 'JAVA_HOME' in os.environ else 'java'
    data=subprocess.check_output([bin,'-Xlog:disable','--enable-preview','-jar',str(J),*args],encoding='utf8')
    return json.loads(data)
def main():
    if not __debug__:raise RuntimeError('Run without -O to enable regression assertions')
    facts=java('catalog')
    check(len(facts)==18 and facts==json.loads((R/'docs/research/catalog.json').read_text()),'Catalog mismatch')
    for item in A.glob('*.zip'):
        with zipfile.ZipFile(item) as z:check(z.testzip() is None,item.name)
    for site,fn,expected in [('Linux','JVM_V4_Thread_Evidence.zip',[122,116]),('Colab','study-2cc03eeaa5-complete.zip',[96,95])]:
        with zipfile.ZipFile(A/fn) as z:
            data=table(z,'results/concurrency.csv')
            check(len(data)==340 and not any(t['stop']=='SYNTHESIZED' for t in data),site+' load')
            roles=table(z,'results/role-check.csv')
            check({t['role'] for t in roles if t['jfr_virtual']==t['virtual_flag']=='true'}=={'independent','critic'},'Virtual role evidence')
            values=[sum(t['has_answer']==t['deadline_met']=='true' for t in data if t['mode']==m) for m in ('VIRTUAL','PLATFORM')]
            check(values==expected,site+' totals')
            print(site,'170 per mode, timely responses',values,'virtual and platform')
    with zipfile.ZipFile(A/'JVM_V4_Replication_Evidence.zip') as z,zipfile.ZipFile(A/'format-97d878397c-complete.zip') as c:
        data=table(z,'results/requests-128.csv')
        check(len(data)==128 and len({(r['site'],r['burst'],r['index']) for r in data})==128,'Request IDs')
        for site in ['Linux','Colab']:
            group=[r for r in data if r['site']==site]
            check(len(group)==64,site)
            for profile,counts in [('original',[0,0,0]),('compact',[4,8,5 if site=='Linux' else 3])]:
                totals=[sum(r['stop']=='SYNTHESIZED' for r in group if r['load']==str(k) and r['profile']==profile) for k in [1,2,5]]
                check(totals==counts,site+' outcomes')
                print(site,profile,'syntheses',totals,'out of 4, 8, 20')
        rawcases=read(z,'inputs/cases.json')
        cases=json.loads(rawcases)
        outputs=[]
        for site,arc,prefix in [('Linux',z,'results/linux-replay/'),('Colab',c,'results/')]:
            info=json.loads(read(arc,prefix+'environment.json'))
            check(info['sha256']['cases.json']==sha(rawcases) and info['sha256']['score.py']==sha(Path(score_replay.__file__).read_bytes()),'Replay inputs')
            check(read(arc,prefix+'run-status.txt').strip()==b'COMPLETE','Partial replay')
            with tempfile.TemporaryDirectory() as tmp:
                d=Path(tmp)
                (d/'attempts.jsonl').write_bytes(read(arc,prefix+'attempts.jsonl'))
                rows=score_replay.analyze(d,cases)
                for f in ('scores.csv','summary.json'):
                    check((d/f).read_bytes()==read(arc,prefix+f),site+' replay '+f)
                outputs.append([r['text'] for r in rows])
        print('Equal replay texts across environments',sum(a==b for a,b in zip(*outputs)),'/ 14')
        reviews={t:java('inspect','--question',t)['status'] for group in outputs for t in group}
        print('Targeted replay check',dict(collections.Counter(reviews[t] for group in outputs for t in group)))
        check(all(reviews[group[i]]=='CONTRADICTED' for group in outputs for i in [6,7]),'C04 regression')
    for name in ['claims-live','claims-repeat','claims-swapped']:
        d=R/'studies'/name
        runner=J if name=='claims-swapped' else d/'runner.jar'
        meta=json.loads((d/'environment.json').read_text())
        check(sha(runner.read_bytes())==meta['jar'],'Recorded JAR mismatch')
        check((d/'status.txt').read_text().strip()=='COMPLETE','Incomplete study')
        with tempfile.TemporaryDirectory() as tmp:
            dest=Path(tmp)
            shutil.copy(d/'traces.jsonl',dest)
            claims.stats(dest)
            for f in ('summary.json','paired.csv'):
                check((d/f).read_bytes()==(dest/f).read_bytes(),name+' '+f)
        with (d/'paired.csv').open() as csvfile:known=[r for r in csv.DictReader(csvfile) if r['expected']]
        votes=collections.Counter(r['majority'] or 'NONE' for r in known)
        print(name,'majority labels on known claims',dict(votes))
        if name!='claims-swapped':check(votes=={'TRUE':17,'NONE':1},'Unexpected majority labels')
        for key in ['proposer','blind','critic','majority','after_gate']:
            answered=sum(bool(r[key]) for r in known)
            right=sum(r[key]==r['expected'] for r in known)
            print(key, 'correct', right, 'wrong', answered-right, 'abstained', len(known)-answered)
    print('All archived checks passed')
if __name__=='__main__':main()
