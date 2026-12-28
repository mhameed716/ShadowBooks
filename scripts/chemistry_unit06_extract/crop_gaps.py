import pymupdf, json, io
from PIL import Image, ImageDraw
d=pymupdf.open('google_drive/نماذج_اختبارات_الكيمياء_ثالث_ثانوي_2025م.pdf')
bank=json.load(open('/tmp/chem_bankA7.json',encoding='utf-8'))
DIG={'\x13':'0','\x14':'1','\x15':'2','\x16':'3','\x17':'4','\x18':'5','\x19':'6','\x1a':'7','\x1b':'8','\x1c':'9'}
def page_chars(p):
    chars=[]
    for b in p.get_text('rawdict')['blocks']:
        if b['type']!=0: continue
        for l in b['lines']:
            for s in l['spans']:
                if 'PTBoldHeading' in s['font']: continue
                for c in s['chars']:
                    x0,y0,x1,y1=c['bbox']
                    chars.append({'c':c['c'],'cx':(x0+x1)/2,'cy':(y0+y1)/2,'size':round(s['size'],1),'font':s['font']})
    return chars
def find_anchors(chars):
    nums=[c for c in chars if c['cx']>548 and c['size']<10.5 and c['c'] in DIG]
    nums.sort(key=lambda c:c['cy'])
    groups=[]
    for c in nums:
        if groups and c['cy']-groups[-1][-1]['cy']<7: groups[-1].append(c)
        else: groups.append([c])
    anchors=[]
    for g in groups:
        g.sort(key=lambda c:c['cx'])
        anchors.append((g[0]['cy'],''.join(DIG.get(c['c'],'?') for c in g)))
    return anchors
def header_y(chars):
    bold=[c for c in chars if 'Bold' in c['font'] and c['size']>=11]
    bold.sort(key=lambda c:c['cy'])
    blines=[]
    for c in bold:
        if blines and c['cy']-blines[-1][0]['cy']<6: blines[-1].append(c)
        else: blines.append([c])
    found=[]
    for bl in blines:
        # crude: check any digit glyphs? instruction lines are first bold lines after TF block; use last bold line before MCQ anchors handled by caller
        found.append(bl[0]['cy'])
    return found
import os
os.makedirs('/tmp/chemGaps',exist_ok=True)
# determine gap questions per model
targets={}  # (model,n) -> reason
for mk,m in bank.items():
    byn={q['n']:q for q in m['questions']}
    for n in range(14,21):
        q=byn.get(n)
        if q is None or not q['text'].strip(): targets[(mk,n)]='gapTF'
    for n in range(26,31):
        q=byn.get(n)
        if q is None or not q['text'].strip(): targets[(mk,n)]='gapMCQ'
# extra unclear samples
for mk,n in [('model05',16),('model14',17),('model15',17),('model19',18),('model09',26),('model02',30),('model03',30),('model02',28),('model20',21)]:
    targets[(mk,n)]='unclear/formula'
print('targets:',len(targets))
from collections import defaultdict
bymodel=defaultdict(list)
for (mk,n),r in targets.items(): bymodel[mk].append((n,r))
for mk in sorted(bymodel):
    mnum=int(mk[5:])
    pno=6+4*(mnum-1)
    p=d[pno-1]
    chars=page_chars(p)
    anchors=find_anchors(chars)
    # map number -> cy (for TF 1-20 and MCQ 21-30 anchors at right margin)
    amap={}
    for cy,txt in anchors:
        if txt.isdigit(): amap[int(txt)]=cy
    # sorted anchor cys for band ends
    sorted_anchors=sorted(amap.items(), key=lambda kv: kv[1])
    hy=header_y(chars)
    crops=[]
    for n,r in sorted(bymodel[mk]):
        if n not in amap:
            print('NO ANCHOR',mk,n); continue
        cy=amap[n]
        # next anchor below
        below=[c for _,c in sorted_anchors if c>cy+5]
        yhi=(below[0]-9) if below else cy+70
        ylo=cy-10
        # for MCQ, band should start a bit above stem; anchor cy is stem line
        rect=pymupdf.Rect(8,ylo,p.rect.width-8,yhi)
        pix=p.get_pixmap(dpi=240, clip=rect)
        im=Image.open(io.BytesIO(pix.tobytes('png'))).convert('RGB')
        # label strip
        lab=Image.new('RGB',(im.width,28),(220,220,220))
        dr=ImageDraw.Draw(lab)
        dr.text((8,6),f'm{mnum:02d} Q{n} [{r}] band y{int(ylo)}-{int(yhi)}',fill=(0,0,0))
        crops.append(lab); crops.append(im)
    if crops:
        w=max(c.width for c in crops); h=sum(c.height+6 for c in crops)
        sheet=Image.new('RGB',(w,h),(255,255,255))
        y=0
        for c in crops:
            sheet.paste(c,(0,y)); y+=c.height+6
        out=f'/tmp/chemGaps/gaps_m{mnum:02d}.jpg'
        sheet.save(out,quality=88)
        print(out, sheet.size, [n for n,_ in sorted(bymodel[mk])])
json.dump({f'{k[0]}-Q{k[1]}':v for k,v in targets.items()},open('/tmp/chemGaps/targets.json','w',encoding='utf-8'),indent=0)
