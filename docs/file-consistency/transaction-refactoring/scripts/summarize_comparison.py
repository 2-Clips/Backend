#!/usr/bin/env python3
"""동결 A/B와 최종 C 원본을 명시적으로 선택한다. 중간 C 결과는 최종 집계에서 제외한다."""
from pathlib import Path
import argparse,csv,json,math,statistics,hashlib
from collections import defaultdict

def percentile(values,q):
    return sorted(values)[max(0,math.ceil(len(values)*q)-1)] if values else 0

def main():
    parser=argparse.ArgumentParser();parser.add_argument('baseline_run',type=Path);parser.add_argument('final_split_run',type=Path);args=parser.parse_args()
    output=args.final_split_run.parent
    summary=[];requests=[];events=defaultdict(list)
    for root,modes in [(args.baseline_run,{'A_LOCKED','B_GATE4'}),(args.final_split_run,{'C_SPLIT'})]:
        original=list(csv.DictReader((root/'comparison-summary.csv').open()))
        chosen=[dict(row,source_run=root.name) for row in original if row['mode'] in modes];summary+=chosen
        wanted={row['run'] for row in chosen}
        requests += [dict(row,source_run=root.name) for row in csv.DictReader((root/'requests.csv').open()) if row['run'] in wanted]
        for row in csv.DictReader((root/'connections.csv').open()):
            if row['run'] in wanted:events[(root.name,row['run'])].append(row)
    def write_csv(name,rows):
        with (output/name).open('w') as f:
            writer=csv.DictWriter(f,fieldnames=list(rows[0]));writer.writeheader();writer.writerows(rows)
    write_csv('selected-summary.csv',summary);write_csv('selected-requests.csv',requests)
    keys=['family','mode','pool','concurrency','put_ms','files','delete_ms','workers','kind']
    groups=defaultdict(list);latency=defaultdict(list)
    for row in summary:groups[tuple(row[key] for key in keys)].append(row)
    for row in requests:latency[(row['source_run'],row['run'],row['kind'])].append(float(row['duration_ms']))
    aggregate=[]
    for values,rows in sorted(groups.items()):
        times=[x for row in rows for x in latency[(row['source_run'],row['run'],row['kind'])]]
        samples=[event for row in rows for event in events[(row['source_run'],row['run'])]]
        holds=[float(event['hold_ms']) for event in samples if event['event']=='RETURN']
        waits=[float(event['wait_ms']) for event in samples if event['event']=='BORROW']
        result=dict(zip(keys,values));result.update(repeats=len(rows),n=sum(int(r['n']) for r in rows),ok=sum(int(r['ok']) for r in rows),failed=sum(int(r['failed']) for r in rows),
            p50_ms=percentile(times,.50),p95_ms=percentile(times,.95),p99_ms=percentile(times,.99),
            p95_repeat_min_ms=min(float(r['p95_ms']) for r in rows),p95_repeat_max_ms=max(float(r['p95_ms']) for r in rows),
            success_per_sec_median=statistics.median(float(r['success_per_sec']) for r in rows),
            sampled_max_active=max(int(r['max_active_sampled']) for r in rows),sampled_max_waiting=max(int(r['max_awaiting_sampled']) for r in rows),
            acquire_timeouts=sum(int(r['acquire_timeouts']) for r in rows),acquire_success_wait_p95_ms=percentile(waits,.95),
            hold_mean_ms=statistics.mean(holds) if holds else 0,hold_p95_ms=percentile(holds,.95),hold_max_ms=max(holds,default=0),
            checkouts=len(waits),returns=len(holds),tx_commits=sum(int(r['tx_commits']) for r in rows),sql_calls=sum(int(r['sql_calls']) for r in rows),
            io_events=sum(int(r['io_events']) for r in rows),io_bound=sum(int(r['io_with_bound_connection']) for r in rows),
            pending_before_max=max(int(r['pending_before_recovery']) for r in rows),orphan_before_max=max(int(r['orphan_before_recovery']) for r in rows),
            pending_final_max=max(int(r['pending_final']) for r in rows),orphan_final_max=max(int(r['orphan_final']) for r in rows),missing_final_max=max(int(r['missing_final']) for r in rows))
        aggregate.append(result)
    write_csv('aggregate-comparison.csv',aggregate)
    unique={(row['source_run'],row['run']):row for row in summary}
    fingerprint=json.loads((args.final_split_run/'source-state.json').read_text())
    source_matches=all(hashlib.sha256(Path(path).read_bytes()).hexdigest()==value for path,value in fingerprint.items())
    report={'baseline_run':args.baseline_run.name,'final_split_run':args.final_split_run.name,'intermediate_c_excluded':True,'final_source_matches':source_matches,
        'experiments':len(unique),'service_and_worker_calls':len(requests),'groups_all_repeated_3':all(r['repeats']==3 for r in aggregate),
        'final_pending_max':max(int(r['pending_final']) for r in summary),'final_orphan_max':max(int(r['orphan_final']) for r in summary),'final_missing_max':max(int(r['missing_final']) for r in summary),
        'conditions':aggregate}
    assert source_matches,'최종 C 제품 소스가 측정한 버전과 다릅니다'
    assert report['groups_all_repeated_3'],'불완전한 반복 측정'
    (output/'aggregate-comparison.json').write_text(json.dumps(report,ensure_ascii=False,indent=2))
    print(json.dumps({k:v for k,v in report.items() if k!='conditions'},ensure_ascii=False,indent=2))
if __name__=='__main__':main()
