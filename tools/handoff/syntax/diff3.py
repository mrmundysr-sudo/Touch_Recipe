import re,collections
def read(f):
    c=collections.Counter(); at={}
    for l in open(f,encoding='utf8'):
        m=re.match(r'e: file://(\S+?):(\d+):(\d+) (.*)',l)
        if m:
            k=(m[1].split('/')[-1],m[4][:260]); c[k]+=1; at.setdefault(k,[]).append(m[2])
    return c,at
o,_=read('old2.log'); n,at=read('new3.log'); print(sum(o.values()),sum(n.values()))
new=[(k,v-o[k]) for k,v in n.items() if v>o[k]]
quiet=collections.Counter()
for (f,w),c in sorted(new):
    if re.match(r"Unresolved reference '|Cannot infer type",w): quiet[(f,w)]+=c; continue
    print(f,at[(f,w)][:6],c,w[:230])
print('---- names'); 
by=collections.defaultdict(list)
for (f,w),c in quiet.items(): by[f].append((re.findall(r"'([^']*)'",w) or [w[:30]])[0])
for f,l in by.items(): print(f,' '.join(sorted(l)))
