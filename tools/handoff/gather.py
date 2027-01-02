"""gather.py <run id> <folder>: all logs of a run (finished jobs), cleaned, with one line for each job and the figures the documents need"""
import json,os,re,subprocess,sys
from concurrent.futures import ThreadPoolExecutor
R='repos/mrmundysr-sudo/touch_recipe'; run,out=sys.argv[1:3]; os.makedirs(out,exist_ok=True)
def curl(p,raw=False):
    r=subprocess.run(['curl','-sSL','--max-time','90',f'https://api.github.com/{R}/{p}'],capture_output=True); return r.stdout if raw else json.loads(r.stdout)
jobs=[]; page=1
while True:
    d=curl(f'actions/runs/{run}/jobs?per_page=100&page={page}')['jobs']; jobs+=d; page+=1
    if len(d)<100: break
def one(j):
    if j['status']!='completed': return j,None
    f=f"{out}/{j['id']}"
    if not os.path.exists(f+'.log') or os.path.getsize(f+'.log')<500: open(f+'.log','wb').write(curl(f"actions/jobs/{j['id']}/logs",True))
    t=open(f+'.log',encoding='utf8',errors='replace').read().replace('\r','')
    lines=[re.sub(r'^\ufeff?\S+Z ','',l) for l in t.split('\n')]; lines=[l for l in lines if not re.fullmatch(r'[A-Za-z0-9+/=]{60,}',l)]
    open(f+'.txt','w',encoding='utf8').write('\n'.join(lines)); return j,lines
with ThreadPoolExecutor(6) as ex: done=list(ex.map(one,jobs))
for j,lines in sorted(done,key=lambda x:x[0]['name']):
    a,b=j['started_at'],j['completed_at']; print(j['id'],j['conclusion'] or j['status'],j['name'][:100],a and a[11:16],b and b[11:16])
    if lines is None: continue
    for l in dict.fromkeys(lines):
        if re.match(r'^(RESULT|FAIL|BELL|MEMORY|GONE|CONTENTS|TEST-TOTALS|FAILED-TEST|REAL-PAGE BENCHMARK|OK \(|The first crash)',l) and not l.startswith('RESULT walk') or 'primaryCpuAbi' in l and '=' in l: print('      ',l[:230])
