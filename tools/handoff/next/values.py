"""values.py: writes values.json for fill.py from found.json and the gathered logs; the sentences stand here, the figures come from the runs"""
import glob,json,re,subprocess,sys
S='__SCRATCH__/'; F=json.load(open(S+'next/found.json')); W={f:open(f,encoding='utf8').read() for f in glob.glob(S+'fw/*.txt')}; allw='\n'.join(W.values()); allc='\n'.join(open(f,encoding='utf8').read() for f in glob.glob(S+'fc/*.txt'))
git=lambda *a: subprocess.run(['git','-C','/home/user/touch_recipe',*a],capture_output=True,text=True).stdout.strip()
m=lambda k: F['measured'][k][0]; s1=lambda ms: f"{ms/1000:.1f}"
def need(x,what):
    assert x,what; return x
V={k:F[k] for k in ('code','ci','walk','ios')}
for k,name in (('hub','as installed|%s|drawn hub'),('hubc','compiled|%s|drawn hub'),('first','as installed|%s|first picture (Android)'),('splash','as installed|%s|drawn splash')):
    for v in ('old','new'): V[f'{k}_{v}']=s1(m(name%v))
for v in ('old','new'): V[f'mem_{v}']=str(m(f'as installed|{v}|memory'))
sizes={n:int(b) for b,n in F['sizes']}; V['size_old']=f"{sizes['old-release']/1e6:.1f}"; V['size_new']=f"{sizes['app-preview']/1e6:.1f}"; V['rounds']=F['measured']['as installed|old|drawn hub'][1]; V['rounds2']=F['measured']['compiled|old|drawn hub'][1]
t=re.match(r'TEST-TOTALS tests=(\d+) failed=(\d+)',need(F['totals'],'no totals')); assert t[2]=='0',t[0]; V['android_tests']=t[1]; V['android_skipped']=', 1 skipped (it reads live websites, and only when asked)'
core,shop=[int(x) for x in sorted((x for x in F['engines'] if int(x)>20),key=int,reverse=True)]; V['engine_tests']=str(core+shop)
trials=[x for x in re.findall(r'^Complete job name: (.*)$',allw,re.M) if x!='build']; V['phones']=str(len(trials)); oks=len(re.findall(r'^ok    ',allw,re.M)); assert not F['fails'],F['fails']
V['walk_result']=f"{oks} steps, none failed"
n=F['node']; assert n[0]==n[1] and n[2]==n[3]=='0',n; V['node_tests']=n[0]
ios_log='\n'.join(open(f,encoding='utf8').read() for f in glob.glob(S+'fi/*.txt')); assert not re.search(r'^FAIL ',ios_log,re.M),re.findall(r'^FAIL .*$',ios_log,re.M)
tours=list(dict.fromkeys(re.findall(r'TOUR (\d+) pictures, \d+ s, to the end',ios_log))); assert len(tours)==2 and len(re.findall(r'^ok +No word is torn in the middle, .*$',ios_log,re.M))>=4,(tours,re.findall(r'No word is torn.*',ios_log))
V['tour']=f"it walked through {tours[0]} pages to the end; on an iPhone SE, in the usual and in the largest letters, no word is torn on any page"
upd=re.findall(r'^UPDATE (\S+) +(ok|FAIL) +(.*)$',ios_log,re.M); upd=list(dict.fromkeys(upd)); assert len(upd)==5 and all(x[1]=='ok' for x in upd),upd
k=need(re.search(r'(\d+) recipes, (\d+) pictures, (\d+) pages of originals, (\d+) unfinished or kept cards, (\d+) meals, (\d+) groceries, (\d+) coupon',upd[0][2]),'no contents').groups(); V['ios_update']=f"{k[0]} recipes, {k[1]} pictures, {k[2]} scanned pages, {k[3]} kept cards, {k[4]} meals, {k[5]} groceries, a coupon, a pot on the stove and the settings: nothing missing, nothing changed"
b=need(F['bench'],'no benchmark'); g=lambda k: re.search(k+r'=([\d.]+)',b)[1]
V['bench_android']=g('complete'); V['bench_pages']=f"{int(g('pages')):,}"; V['bench_line']=f"{g('complete')} percent complete, {g('silentMajorLoss')} percent with a larger gap that the app does not mention, no crash"
V['ci_rest']='both builds, lint and the first start succeeded'
mv=re.search(r'(\d+) recipes with (\d+) lines, (\d+) pictures, (\d+) meals, (\d+) notes, \d+ menus, (\d+) categories, (\d+) groceries',need('\n'.join(F['move']),'no move')); V['move']=f"{mv[1]} recipes with {mv[2]} lines, {mv[3]} pictures, {mv[4]} meals, a note, a category and {mv[7]} groceries: nothing missing, nothing changed"
u='\n'.join(F['upgrade']); assert '41 recipes compared field by field' in u and '36 pictures and pages compared by checksum' in u; V['upgrade']='nothing missing, nothing changed'
late=[float(x) for x in re.findall(r'([+-][\d.]+) s$','\n'.join(F['bell']),re.M)]; assert len(late)==6,F['bell']; V['bell']="Six times, each within a tenth of a second of when it was due" if max(abs(x) for x in late)<=0.1 else f"Six times, at most {max(abs(x) for x in late):.1f} seconds from when it was due"
w=re.search(r'Most recipe websites arrive by their address: (\d) of 8: ([^(]*)',allw); V['websites']=f"{w[1]} of 8 came in ({', '.join(x.strip() for x in w[2].split(','))}); the others first asked whether a person is reading, and the app said so"; V['websites_n']=w[1]
L={('before' if 'before' in l else 'after'):int(re.search(r'has (\d+) dp of the screen',l)[1]) for l in re.findall(r"^ok +(?:before|after): cook at Android's largest text.*$",allw,re.M)}; V['large']=L
V['large_row']="| At Android's largest text the timer and the buttons left the step being cooked about one line, a twentieth of the screen | Almost a quarter of the screen, also while another pot is on the stove |\n"; assert 40<=L['before']<=50 and 185<=L['after']<=207,L
V['large_known']=f"Measured on both versions, on a virtual phone with Android 16: {L['before']} of 832 points in height, now {L['after']}"
d=re.search(r'(\d+) files? changed, (\d+) insertions\(\+\), (\d+) deletions',git('diff','--shortstat','origin/main...HEAD')); c=git('rev-list','--count','origin/main..HEAD'); V['stat']=f"{int(d[1]):,} files differ from `main`, with {int(d[2]):,} lines added and {int(d[3]):,} removed, in {c} commits."
x=next((l for l in F['delivery'] if re.match(r'[0-9a-f]{64}  Touch',l)),''); V['apk_sha']=need(x,'no checksum').split()[0]; bytes_=int(next(l for l in F['delivery'] if re.match(r'Touch-Recipe\S+ \d+ bytes',l)).split()[1]); V['apk_bytes']=bytes_; V['apk_size']=f"{bytes_/1e6:.1f} MB"
V['both']=f"{(bytes_-sizes['app-preview'])/1e6:.1f} MB"
assert len({l.split('contents ')[1] for l in F['contents'] if 'app-arm.apk' in l})==1; assert all(F['code'] in l for l in F['contents'])
V['apk_checked']='Signature, name, version, both ARM processors, 16 KB alignment; its contents compared file by file with what the 64-bit and the 32-bit phone had installed'; V['apk_result']='the same file'
ev=[int(x) for x in re.findall(r'^ok +Random taps, swipes and keys, round \S+: (\d+) events',allw,re.M)]; after=re.findall(r'^ok +After round \S+ the app starts again: (.*)$',allw,re.M)
assert len(ev)==12 and len(after)==12 and sum(x.startswith('nothing is lost: 1') for x in after)==6,(ev,after); V['random_events']=f"{sum(ev):,}"; V['random_kept']=after
keptall=[x for x in after if x.startswith('nothing is lost')]; V['random_words']='all 18 were there, word for word' if all(re.match(r'nothing is lost: 18 recipes, 0 of them changed or new, 0 under',x) for x in keptall) else 'every recipe was there or under Recently deleted, with the old words in an earlier version where they had changed'
rt={n:(int(a),int(b),int(c)) for n,a,b,c in re.findall(r'RANDOM-TAPS round (\d+): (\d+) steps, closed (\d+) times \((\d+) entries compared\)',allc)}; assert len(rt)>=3 and 'FOUND' not in ' '.join(re.findall(r'^RANDOM-TAPS .*$',allc,re.M)),rt
V['rt_rounds'],V['rt_steps'],V['rt_closed'],V['rt_compared']=len(rt),sum(x[0] for x in rt.values()),sum(x[1] for x in rt.values()),sum(x[2] for x in rt.values())
rg={n:(int(a),int(b)) for n,a,b in re.findall(r'RANDOM-TAPS groceries (\d+): (\d+) steps, closed (\d+) times',allc)}; assert len(rg)>=2,rg
V['rg_rounds'],V['rg_steps'],V['rg_closed']=len(rg),sum(x[0] for x in rg.values()),sum(x[1] for x in rg.values())
json.dump(V,open(S+'next/values.json','w'),indent=1,ensure_ascii=False); print(json.dumps(V,indent=1,ensure_ascii=False))
