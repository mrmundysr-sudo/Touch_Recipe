"""collect.py <CI run> <walk run> <iOS run> <code commit>: reads the gathered logs of the last runs and writes values.json; what it can't find stays None and is printed"""
import glob,json,os,re,subprocess,sys
S='__SCRATCH__/'; ci,walk,ios,code=sys.argv[1:5]; V=dict(ci=ci,walk=walk,ios=ios,code=code[:7])
text=lambda d:{os.path.basename(f)[:-4]:open(f,encoding='utf8').read() for f in glob.glob(S+d+'/*.txt')}
W,C,I=text('fw'),text('fc'),text('fi'); allw='\n'.join(W.values()); allc='\n'.join(C.values()); alli='\n'.join(I.values())
def one(p,t,g=1,f=0):
    m=re.search(p,t,f); return m.group(g) if m else None
V['totals']=one(r'TEST-TOTALS.*',allc,0); V['bench']=one(r'REAL-PAGE BENCHMARK[^\n]*',allc,0); V['bench_js']=one(r'REAL-PAGE BENCHMARK \(JS\)[^\n]*',alli,0)
V['node']=[one(r'(?:# |ℹ )'+k+r' (\d+)',alli) for k in ('tests','pass','fail','skipped')]
V['engines']=sorted(set(re.findall(r'^OK \((\d+) tests\)',allw,re.M)))
m={}
for l in re.findall(r'^MEASURED .*$',allw,re.M):
    x=re.match(r'MEASURED (as installed|compiled) com\.mundymorning\.touchrecipe(\.preview)? (.*?): median (\d+) (ms|MB) \(from (\d+) to (\d+), (\d+) rounds\)',l)
    if x: m[f"{x[1]}|{'new' if x[2] else 'old'}|{x[3]}"]=(int(x[4]),x[8])
V['measured']={k:v for k,v in m.items() if any(w in k for w in ('drawn hub','first picture','drawn splash','memory'))}
V['sizes']=re.findall(r'(\d+) \w+ +\d+ +[\d:]+ built/(app-preview|old-release)\.apk',allw)
V['bell']=re.findall(r'^BELL .*$',allw,re.M); V['large']=re.findall(r'^ok +(?:before|after): \w+ at Android.*$',allw,re.M)
V['fails']=re.findall(r'^FAIL .*$',allw,re.M); V['results']=[l for l in re.findall(r'^RESULT .*$',allw,re.M)]
V['upgrade']=re.findall(r'UPGRADE *: (.*)',allw); V['move']=re.findall(r'^ok +Everything 1\.5\.1 had.*$',allw,re.M); V['contents']=re.findall(r'^CONTENTS .*$',allw,re.M)
V['delivery']=re.findall(r'^(?:package:|native-code:|Signer #1.*|Verified using.*|aligned for.*|[0-9a-f]{64}  Touch.*|Touch-Recipe\S+ \d+ bytes|application-label:.*)[^\n]*',allw,re.M)
V['tour']=re.findall(r'^(?:TOUR|ok |not ok |FAIL ).*$',alli,re.M)[:40]
json.dump(V,open(S+'next/found.json','w'),indent=1,ensure_ascii=False); print(json.dumps(V,indent=1,ensure_ascii=False)[:9000])
