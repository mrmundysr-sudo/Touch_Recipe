import sys,os,glob
from PIL import Image,ImageChops
a,b=sys.argv[1:3]; n=0; out=[]
for f in sorted(glob.glob(a+'/*.jpg')):
    m=os.path.basename(f)
    if m.startswith(('large_','shop_large_')): continue
    g=os.path.join(b,m)
    if not os.path.exists(g): out.append((9999,m,'missing')); continue
    x,y=Image.open(f).convert('RGB'),Image.open(g).convert('RGB'); n+=1
    if x.size!=y.size: out.append((9998,m,f'{x.size} {y.size}')); continue
    d=ImageChops.difference(x,y).convert('L').point(lambda v:255 if v>40 else 0); box=d.getbbox()
    if box: out.append((sum(1 for v in d.getdata() if v),m,box))
print(n,'compared'); [print(*o) for o in sorted(out,reverse=True)[:60]]
