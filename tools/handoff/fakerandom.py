"""a pretend phone for random_taps.py: a database with a write-ahead file, a monkey that says what the real one says, and three kinds of trouble"""
import json, os, sqlite3, sys, tempfile, shutil
sys.path.insert(0,'/home/user/touch_recipe/tools/device'); import phone
kind=sys.argv[1]; d=tempfile.mkdtemp(); db=sqlite3.connect(d+'/live.db'); db.execute('PRAGMA journal_mode=WAL')
db.execute('CREATE TABLE recipes(id TEXT PRIMARY KEY,title TEXT,ingredientsJson TEXT,directionsJson TEXT)'); db.execute('CREATE TABLE recipe_history(id TEXT PRIMARY KEY,recipeId TEXT,kind TEXT,body TEXT)')
L=lambda *w: json.dumps([{'id':str(i),'text':x,'checked':False} for i,x in enumerate(w)])
R={'a':('Pie',L('2 cups flour'),L('Bake.')),'b':('Soup',L('1 onion'),L('Boil.')),'c':('Bread',L('1 lb flour'),L('Knead.'))}
for i,(t,a,b) in R.items(): db.execute('INSERT INTO recipes VALUES(?,?,?,?)',(i,t,a,b))
db.commit(); body=lambda i:json.dumps(dict(title=R[i][0],ingredients=json.loads(R[i][1]),directions=json.loads(R[i][2])))
def monkey():
    if kind!='lost': db.execute("INSERT INTO recipe_history VALUES('h1','b','DELETED',?)",(body('b'),))
    db.execute("DELETE FROM recipes WHERE id='b'")
    db.execute("UPDATE recipes SET ingredientsJson=? WHERE id='c'",(L('2 lb flour'),))
    if kind!='changed': db.execute("INSERT INTO recipe_history VALUES('h2','c','EDITED',?)",(body('c'),))
    db.execute("UPDATE recipes SET ingredientsJson=? WHERE id='a'",(json.dumps([{'id':'0','text':'2 cups flour','checked':True}]),)); db.commit()
    crash='// CRASH: com.x.debug (pid 77)\n// Short Msg: java.lang.NullPointerException\n// Long Msg: boom\n// java.lang.NullPointerException: boom\n//  at a.b.C.d(C.kt:7)\n' if kind=='crash' else '// CRASH: com.android.systemui (pid 5)\n'
    return f':Monkey: seed=1 count=100\n{crash}:Sending Touch (ACTION_DOWN): 0:(1,2)\nEvents injected: {40 if kind=="early" else 100}\n## Network stats: x\n// Monkey finished\n'
def fake(*a,timeout=60,binary=False,check=False):
    s=' '.join(a)
    if 'wm size' in s: return 'Physical size: 1080x2340'
    if 'wm density' in s: return 'Physical density: 450'
    if ' ls ' in s:
        if kind=='closed': return ''
        f=s.split(' ls ')[1].split()[0]; end=f.replace('databases/touch_recipe.db',''); return f+'\n' if os.path.exists(d+'/live.db'+end) else ''
    if a[0]=='exec-out' and 'cat' in a: return open(d+'/live.db'+a[-1].replace('databases/touch_recipe.db',''),'rb').read()
    if a[0]=='exec-out': return b''
    if 'monkey' in s: return monkey()
    if 'get-state' in s: return 'device'
    return b'' if binary else ''
class E:
    def __init__(s): pass
    def start(s): pass
    def ask(s,l): return '<node resource-id="art:rolodex" text="" content-desc="Rolodex" bounds="[10,10][400,400]" package="com.x.debug"/>'
phone.adb=fake; phone.sh=lambda c,**k: fake('shell',c,**k); phone.Eyes=E
import runpy; sys.argv=['random_taps.py','com.x.debug',d+'/shots','100','1']
try: runpy.run_path('/home/user/touch_recipe/tools/device/random_taps.py',run_name='__main__')
except SystemExit as e: print(kind,'-> exit',e.code); shutil.rmtree(d)
