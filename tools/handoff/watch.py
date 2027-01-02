"""prints one line for every job that finishes in the given runs, and ends when all runs are complete"""
import json,subprocess,sys,time
R='repos/mrmundysr-sudo/touch_recipe'; runs=sys.argv[1:]; seen=set(); done=set()
def get(p):
    for _ in range(4):
        r=subprocess.run(['curl','-sS','--max-time','40',f'https://api.github.com/{R}/{p}'],capture_output=True,text=True)
        try: return json.loads(r.stdout)
        except Exception: time.sleep(5)
    return {}
while len(done)<len(runs):
    for run in runs:
        if run in done: continue
        d=get(f'actions/runs/{run}/jobs?per_page=100')
        for j in d.get('jobs',[]):
            if j['status']=='completed' and j['id'] not in seen:
                seen.add(j['id']); print(run[-6:],j['conclusion'],j['id'],j['name'],flush=True)
        r=get(f'actions/runs/{run}')
        if r.get('status')=='completed': done.add(run); print('RUN',run,r['name'],r['conclusion'],flush=True)
    time.sleep(45)
