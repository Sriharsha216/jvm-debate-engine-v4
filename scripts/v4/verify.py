"""Offline release checks using the Python standard library. Run from any directory."""
import csv
import hashlib
import json
import sys
import zipfile
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

def require(ok, message):
    if not ok:
        raise ValueError(message)

def sha(data):
    return hashlib.sha256(data).hexdigest()

def verify():
    with (ROOT/'research-results/final-1300-runs.csv').open(encoding='utf-8-sig',newline='') as stream:
        rows = list(csv.DictReader(stream))
    counts = Counter(r['strategy'] for r in rows)
    require(len(rows)==1300 and sorted(counts.values())==[325]*4,'V3 row count changed')
    require(len({r['question_id'] for r in rows})==150,'Expected 150 V3 test questions')
    print('Historical V3 CSV',len(rows),'rows',dict(counts))
    data=ROOT/'datasets'
    sets=[]
    for spec in json.loads((data/'research-manifest.json').read_text(encoding='utf-8'))['files']:
        raw=(data/spec['file']).read_bytes()
        items=json.loads(raw)
        ids={q['id'] for q in items}
        require(len(ids)==len(items)==spec['count'],spec['file']+' item count or ID error')
        require(all(not ids.intersection(s) for s in sets),'V3 split ID overlap')
        sets.append(ids)
        windows=raw.replace(b'\r\n',b'\n').replace(b'\n',b'\r\n')
        require(spec['sha256'] in (sha(raw),sha(windows)),spec['file']+' checksum mismatch')
        print(spec['file'],len(items),'exact hash' if sha(raw)==spec['sha256'] else 'hash matches after CRLF conversion')
    jar=ROOT/'dist/jvm-debate-engine-v4.jar'
    with zipfile.ZipFile(jar) as z:
        require(z.testzip() is None,'Invalid executable JAR')
        for name in ('io/jvmdebate/v4/App.class','io/jvmdebate/v4/Guided.class','io/jvmdebate/v4/ClaimVerifier.class','io/jvmdebate/v4/OutputRules.class','v4/index.html','com/google/gson/Gson.class'):
            require(name in z.namelist(),name+' missing from JAR')
    print('Executable JAR',sha(jar.read_bytes()))
    indexed=0
    checksums=ROOT/'SHA256SUMS.txt'
    if checksums.exists():
        for line in checksums.read_text(encoding='utf-8').splitlines():
            digest,relative=line.split('  ',1)
            path=ROOT/relative
            require(path.resolve().is_relative_to(ROOT), 'Unexpected path in checksum list')
            require(sha(path.read_bytes())==digest,relative+' changed')
            indexed+=1
        print('Release checksums verified',indexed)
    for manifest in sorted((ROOT/'examples').rglob('plan.json')):
        plan=json.loads(manifest.read_text())
        files=sorted((manifest.parent/'rows').glob('*.json'))
        n=plan['limit']*plan['repetitions']*len(plan['policies'])
        require(len(files)==n,str(manifest)+' incomplete')
        unique=set()
        for i,path in enumerate(files,1):
            r=json.loads(path.read_text(encoding='utf-8'))
            require(r['uid']==f'{i:06d}'==path.stem,'Broken checkpoint order')
            if 'planHash' in r:
                require(sha(manifest.read_bytes())==r['planHash'],'Mixed experiment')
            require(r['timelyCorrect']==(r['correct'] and r['onTime']),'Bad timely score')
            unique.add((r['questionId'],r['rep'],r['strategy']))
        require(len(unique)==n,'Duplicate trial')
        print(manifest.parent.relative_to(ROOT),n,'recorded trials')
    print('Verification complete')

if __name__=='__main__':
    verify()
