"""Simple punctuation and whitespace checks, fixed before the pilot. No model as a judge."""
from pathlib import Path
import csv,json,re,sys,collections
def unique(fields):
    if len(fields)!=len(dict(fields)):raise ValueError("duplicate key")
    return dict(fields)
def score(a):
    c=a['call']
    available=c['status']=='COMPLETE' and a['on_time'] and bool(c.get('reply'))
    text=c.get('reply') or ''
    fields_ok=False
    pieces=[]
    if available:
        if a['method']=='plain':
            text=text.strip()
            pieces=re.split(r'(?<=[.!?])\s+',text)
            fields_ok=True
        else:
            try:
                parsed=json.loads(text,object_pairs_hook=unique)
                if isinstance(parsed,dict) and set(parsed)=={'first','second'} and all(
                    isinstance(v,str) and v.strip() for v in parsed.values()):
                    pieces=[parsed[k].strip() for k in ('first','second')]
                    text=' '.join(pieces)
                    fields_ok=True
            except (ValueError,TypeError):pass
    valid=bool(fields_ok and len(pieces)==2 and all(
        re.fullmatch(r'[^.!?]+[.!?]',s) and re.search('[A-Za-z]',s) for s in pieces))
    words=len(text.split()) if fields_ok else None
    distinct=valid and pieces[0].casefold()!=pieces[1].casefold()
    return dict(sequence=a['sequence'],case_id=a['case_id'],method=a['method'],status=c['status'],
        timely_complete=available,two_sentences=valid,words=words,strict_pass=bool(distinct and words<35),
        duration_ms=a['elapsed_ms'],output_tokens=c.get('outputTokens'),text=text if fields_ok else '')
def analyze(folder,cases):
    folder=Path(folder)
    raw=[json.loads(l) for l in (folder/'attempts.jsonl').read_text(encoding='utf8').splitlines()]
    plan=[(case['case_id'],m) for i,case in enumerate(cases) for m in
          (('two_fields','plain') if i%2 else ('plain','two_fields'))]
    if len(cases)!=7 or len(raw)!=14 or len(set(plan))!=14:raise ValueError('Missing or duplicate pair')
    if [(r['sequence'],r['case_id'],r['method']) for r in raw]!=[(i,*k) for i,k in enumerate(plan,1)]:
        raise ValueError('Wrong order or case ID')
    rows=[score(a) for a in raw]
    with (folder/'scores.csv').open('w',encoding='utf8',newline='') as f:
        w=csv.DictWriter(f,fieldnames=list(rows[0]),lineterminator='\n')
        w.writeheader()
        w.writerows(rows)
    recap={}
    for m in ('plain','two_fields'):
        g=[r for r in rows if r['method']==m]
        recap[m]=dict(n=len(g),**{k:sum(r[k] for r in g) for k in ('timely_complete','two_sentences','strict_pass')})
        print(m,recap[m])
    (folder/'summary.json').write_text(json.dumps(recap,indent=2)+'\n',encoding='utf8')
    return rows
if __name__=='__main__':
    analyze(sys.argv[1],json.loads(Path(sys.argv[2]).read_text(encoding='utf8')))
