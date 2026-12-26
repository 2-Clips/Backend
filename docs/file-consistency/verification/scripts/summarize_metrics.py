#!/usr/bin/env python3
"""원본 CSV에서만 파생 집계를 만든다. 측정하지 않은 값은 생성하지 않는다."""
import argparse,csv,json,statistics
from pathlib import Path
from collections import defaultdict

def main():
    parser=argparse.ArgumentParser();parser.add_argument('run_dir',type=Path);args=parser.parse_args();root=args.run_dir
    rows=list(csv.DictReader((root/'summary.csv').open()));requests=list(csv.DictReader((root/'requests.csv').open()))
    groups=defaultdict(list)
    keys=['family','pool','concurrency','put_ms','files','delete_ms','gate','kind']
    for row in rows:groups[tuple(row[k] for k in keys)].append(row)
    by_run_kind=defaultdict(list)
    for row in requests:by_run_kind[(row['run'],row['kind'])].append(float(row['duration_ms']))
    def quantile(values,q):return sorted(values)[max(0,__import__('math').ceil(q*len(values))-1)] if values else 0
    result=[]
    for values,entries in sorted(groups.items()):
        observed=[x for row in entries for x in by_run_kind[(row['run'],row['kind'])]]
        aggregate=dict(zip(keys,values));aggregate.update(repeats=len(entries),n=sum(int(r['n']) for r in entries),ok=sum(int(r['ok']) for r in entries),failed=sum(int(r['failed']) for r in entries),
            p50_all_ms=quantile(observed,.50),p95_all_ms=quantile(observed,.95),p99_all_ms=quantile(observed,.99),
            per_run_p95_min_ms=min(float(r['p95_ms']) for r in entries),per_run_p95_max_ms=max(float(r['p95_ms']) for r in entries),
            throughput_median=statistics.median(float(r['throughput_per_sec']) for r in entries),
            sampled_max_active=max(int(r['max_active']) for r in entries),sampled_max_waiting=max(int(r['max_waiting']) for r in entries),
            scenario_acquire_timeouts=sum(int(r.get('acquire_timeouts',r.get('acquire_errors',0))) for r in entries),
            acquire_success_p95_median_ms=statistics.median(float(r['wait_p95_ms']) for r in entries),
            hold_p95_median_ms=statistics.median(float(r['hold_p95_ms']) for r in entries),hold_max_ms=max(float(r['hold_max_ms']) for r in entries),
            max_idle_in_transaction=max(int(r['max_idle_in_transaction']) for r in entries),
            pending_before_max=max(int(r['pending_before_recovery']) for r in entries),orphan_before_max=max(int(r['orphan_before_recovery']) for r in entries),
            pending_final_max=max(int(r['pending_final']) for r in entries),orphan_final_max=max(int(r['orphan_final']) for r in entries),missing_final_max=max(int(r['missing_final']) for r in entries))
        result.append(aggregate)
    out=root/'aggregate.csv'
    with out.open('w') as stream:
        writer=csv.DictWriter(stream,fieldnames=list(result[0]));writer.writeheader();writer.writerows(result)
    unique={r['run']:r for r in rows}
    report={'run_directory':root.name,'experiments':len(unique),'summary_rows':len(rows),'service_invocations':len(requests),'all_conditions_repeated_3_times':all(r['repeats']==3 for r in result),
        'scenario_acquire_timeouts':sum(int(r.get('acquire_timeouts',r.get('acquire_errors',0))) for r in unique.values()),
        'max_final_pending':max(int(r['pending_final']) for r in rows),'max_final_orphans':max(int(r['orphan_final']) for r in rows),'max_final_missing':max(int(r['missing_final']) for r in rows),'conditions':result}
    (root/'aggregate.json').write_text(json.dumps(report,ensure_ascii=False,indent=2))
    print(json.dumps({k:v for k,v in report.items() if k!='conditions'},ensure_ascii=False,indent=2))
if __name__=='__main__':main()
