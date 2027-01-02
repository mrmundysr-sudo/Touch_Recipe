import re,os,subprocess,sys
root='/home/user/touch_recipe'
files=[f for f in subprocess.check_output(['git','-C',root,'ls-files'],text=True).splitlines()]
have=set(files)
missing={}
for f in files:
    if not f.endswith(('.md','.html','.yml','.kts','.py','.sh','.kt','.js','.mjs','.cjs')): continue
    try: t=open(os.path.join(root,f),encoding='utf8').read()
    except Exception: continue
    if f.endswith('.md'):
        for m in re.finditer(r'\]\((?!https?:|mailto:|#)([^)#\s]+)',t):
            p=os.path.normpath(os.path.join(os.path.dirname(f),m.group(1)))
            if p not in have and not os.path.exists(os.path.join(root,p)): missing.setdefault(p,set()).add(f)
    for m in re.finditer(r'docs/[A-Za-z0-9_./-]+\.(?:md|html|json|png|jpg)',t):
        p=m.group(0)
        if p not in have: missing.setdefault(p,set()).add(f)
for p in sorted(missing): print(p,'<-',', '.join(sorted(missing[p])[:6]))
