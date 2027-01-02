"""pairs.py <folder with before-*.jpg and after-*.jpg> <target folder>: both versions of a page side by side, as they go into docs/premium-polish"""
import sys, os
from PIL import Image, ImageDraw, ImageFont
src, out = sys.argv[1:3]; os.makedirs(out, exist_ok=True)
F='/home/user/touch_recipe/app/src/main/res/font'; fonts=[f for f in os.listdir(F) if 'source' in f and f.endswith('.ttf')]
def font(size): 
    f=ImageFont.truetype(os.path.join(F, sorted(fonts)[0]), size)
    try: f.set_variation_by_axes([600])
    except Exception: pass
    return f
W, GAP, TOP, SIDE = 400, 28, 52, 24
PAIRS = {'kitchen': ['kitchen'], 'recipes': ['rolodex'], 'recipe': ['recipe'], 'cooking': ['cook'], 'groceries': ['groceries'], 'planner': ['planner'], 'evening': ['dark-recipe'], 'large-text': ['large-cook']}
for name, pages in PAIRS.items():
    page = pages[0]
    if not all(os.path.exists(f'{src}/{k}-{page}.jpg') for k in ('before', 'after')): print('missing', page); continue
    ims = []
    for k in ('before', 'after'):
        im = Image.open(f'{src}/{k}-{page}.jpg').convert('RGB'); ims.append(im.resize((W, round(im.height * W / im.width)), Image.LANCZOS))
    h = max(i.height for i in ims); s = Image.new('RGB', (2 * W + GAP + 2 * SIDE, TOP + h + SIDE), (247, 241, 229)); d = ImageDraw.Draw(s)
    for i, (im, words) in enumerate(zip(ims, ('1.5.1', '1.6.0'))):
        x = SIDE + i * (W + GAP); f = font(24); d.text((x + W / 2, TOP / 2 + 2), words, fill=(31, 61, 46), font=f, anchor='mm')
        m = Image.new('L', im.size, 0); ImageDraw.Draw(m).rounded_rectangle((0, 0, im.width - 1, im.height - 1), 22, fill=255); s.paste(im, (x, TOP), m)
    s.save(f'{out}/{name}.jpg', quality=82, optimize=True, progressive=True); print(name, s.size, os.path.getsize(f'{out}/{name}.jpg') // 1024, 'KB')
