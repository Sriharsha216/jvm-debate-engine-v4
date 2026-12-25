"""Summarize recorded runs without external dependencies. Resample whole question IDs."""
import hashlib, collections, json, math, random, statistics, sys
from pathlib import Path


def load(folder):
    root = Path(folder)
    plan = json.loads((root / 'plan.json').read_text(encoding='utf-8'))
    rows = [json.loads(p.read_text(encoding='utf-8')) for p in sorted((root/'rows').glob('*.json'))]
    fingerprint = hashlib.sha256((root/'plan.json').read_bytes()).hexdigest()
    if any(r.get("planHash", fingerprint) != fingerprint for r in rows):
        raise ValueError("Checkpoint from a different plan")
    keys = {(r['questionId'], r['rep'], r['strategy']) for r in rows}
    if len(keys) != len(rows) or not rows:
        raise ValueError("Duplicate rows or empty run")
    if any(r['uid'] != f'{i:06d}' for i, r in enumerate(rows, 1)):
        raise ValueError("Missing or reordered checkpoint")
    return root, plan, rows


def percentile(seq, fraction):
    seq = sorted(seq)
    idx = fraction * (len(seq) - 1)
    i = int(idx)
    return seq[i] + (seq[math.ceil(idx)]-seq[i]) * (idx-i)


def paired(rows, control, treatment, samples):
    by_block = collections.defaultdict(dict)
    for row in rows:
        by_block[row['questionId'],row['rep']][row['strategy']] = row
    groups = collections.defaultdict(list)
    for (q, _), block in by_block.items():
        if control in block and treatment in block:
            a, b = block[control], block[treatment]
            groups[q].append((b['ms']-a['ms'], 100*(b['correct']-a['correct']),
                              100*(b['timelyCorrect']-a['timelyCorrect'])))
    if not groups:
        return None
    totals = [[len(pts)] + [sum(x) for x in zip(*pts)] for pts in groups.values()]
    def estimate(data):
        n, *sums = map(sum, zip(*data))
        return [round(x/n, 4) for x in sums]
    stats = {'blocks': sum(t[0] for t in totals), 'questions':len(groups),
             'fields':['mean_ms','accuracy_pp','timely_pp'], 'delta':estimate(totals)}
    if len(groups) >= 10:
        rng = random.Random(42)
        dist = [estimate(rng.choices(totals,k=len(totals))) for _ in range(samples)]
        stats['exploratory95'] = [[round(percentile(d,p),4) for p in (.025,.975)] for d in zip(*dist)]
    return stats


def analyze(path, samples=5000):
    root, plan, rows = load(path)
    stats = {'mode':plan['mode'], 'planRows':plan['limit']*plan['repetitions']*len(plan['policies']),
             'rows':len(rows),'policies':{},'paired':{},'bootstrapDraws':samples}
    for policy in plan['policies']:
        rs = [r for r in rows if r['strategy']==policy]
        if not rs:
            continue
        latency = [r['ms'] for r in rs]
        flags = [r['trace'].get('consensus','INCOMPLETE') for r in rs]
        first = [r['trace'].get('firstUsableMs',-1) for r in rs]
        by_tolerance = {str(t): sum(1 for r in rs if r['correct'] and r['ms']<=plan['deadlineMs']+t)
                        for t in (0,1,5,10,20)}
        stats['policies'][policy] = {
            'n':len(rs), 'meanMs':round(statistics.mean(latency),2),
            'p95Ms':round(percentile(latency,.95),2),
            'correct':sum(r['correct'] for r in rs), 'valid':sum(r['valid'] for r in rs),
            'timely':sum(r['timelyCorrect'] for r in rs),
            'falseConsensusPairs':sum(r['falseConsensus'] for r in rs),
            'pairedCandidates':sum(f!='INCOMPLETE' for f in flags),
            'firstCandidateCount':sum(ms>=0 for ms in first),
            'elapsedMsRescoredByExtraMs':by_tolerance,
            'stops':dict(collections.Counter(r['trace'].get('stopReason') or r['trace'].get('status','UNKNOWN') for r in rs))}
    ref = plan['policies'][0]
    for name in plan['policies'][1:]:
        stats['paired'][name+' minus '+ref] = paired(rows, ref, name, samples)
    stats['complete'] = len(rows)==stats['planRows']
    stats['note'] = ('Only matched blocks enter contrasts. Intervals require at least ten distinct questions. '
                     'Rescoring uses integer milliseconds. Live V4 deadlines use monotonic nanoseconds. '
                     'A synthetic or smoke run cannot establish effectiveness.')
    (root/'analysis.json').write_text(json.dumps(stats,indent=2),encoding='utf-8')
    return stats

if __name__ == '__main__':
    print(json.dumps(analyze(sys.argv[1]),indent=2))
