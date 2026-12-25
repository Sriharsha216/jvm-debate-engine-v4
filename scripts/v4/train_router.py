"""Ridge estimate of per-question incremental value, with overlap metadata. No pip installs."""
from analyze import load
from pathlib import Path
import json, sys


def fit(features, targets, ridge=1.0):
    dim = 6
    matrix = [[sum(x[i]*x[j] for x in features)+(ridge if i==j and i else 0)
               for j in range(dim)] + [sum(x[i]*t for x,t in zip(features,targets))]
              for i in range(dim)]
    for i in range(dim):
        pivot = matrix[i][i]
        matrix[i] = [v/pivot for v in matrix[i]]
        for j in range(dim):
            if i!=j:
                matrix[j] = [a-matrix[j][i]*b for a,b in zip(matrix[j],matrix[i])]
    return [row[-1] for row in matrix]


def train(path, dest):
    _, plan, rows=load(path)
    if plan['mode']!='LIVE':
        raise ValueError('Synthetic data cannot train a release router')
    grouped={}
    for r in rows:
        grouped.setdefault((r['questionId'],r['rep']),{})[r['strategy']]=r
    xs,ys,ids,prompts=[],[],set(),set()
    for (qid,_),g in grouped.items():
        if not {'SINGLE','VERIFIED'} <= g.keys():
            continue
        a,b=g['SINGLE'],g['VERIFIED']
        if not a['trace']['calls'] or a['trace']['calls'][0]['status']!='COMPLETE':
            continue
        x=a['trace']['features']
        if len(x)!=6:
            raise ValueError('Unknown features')
        xs.append(x)
        ys.append(int(b['timelyCorrect'])-int(a['timelyCorrect']))
        ids.add(qid)
        prompts.add(a['promptHash'])
    if len(ids)<12:
        raise ValueError('Need at least 12 distinct paired calibration items with completed proposals')
    weights=fit(xs,ys)
    result={'version':1,'trainIds':sorted(ids),'trainPrompts':sorted(prompts),'weights':weights,
            'model':plan['model'],'verifier':plan['verifier'],'pairs':len(ys),
            'note':'Predicted gain in timely correctness, not a probability. Evaluate on disjoint questions.'}
    with Path(dest).open('x',encoding='utf-8') as f:
        json.dump(result,f,indent=2,allow_nan=False)
    print('Fitted',len(ids),'questions.',len(xs),'pairs. Weights:',weights)

if __name__=='__main__':
    train(*sys.argv[1:])
