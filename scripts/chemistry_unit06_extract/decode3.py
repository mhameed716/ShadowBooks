import pymupdf, json, collections
pk=json.load(open('store/packs/chemistry-2025-model-01.json',encoding='utf-8'))
qs=pk['models'][0]['questions']
d=pymupdf.open('google_drive/نماذج_اختبارات_الكيمياء_ثالث_ثانوي_2025م.pdf')
p=d[5]
# collect chars with span metadata
chars=[]
for b in p.get_text('rawdict')['blocks']:
    if b['type']!=0: continue
    for l in b['lines']:
        for s in l['spans']:
            if 'PTBoldHeading' in s['font']: continue
            for c in s['chars']:
                x0,y0,x1,y1=c['bbox']
                chars.append({'c':c['c'],'x0':x0,'y0':y0,'x1':x1,'y1':y1,'cx':(x0+x1)/2,'cy':(y0+y1)/2,'size':s['size'],'font':s['font']})
def line_tokens(ylo,yhi,gap=7.5,minsize=9.5):
    sel=[c for c in chars if ylo<=c['cy']<yhi and c['size']>=minsize]
    sel.sort(key=lambda c:-c['cx'])
    toks=[]; cur=''; prev=None
    for c in sel:
        if prev is not None and (prev['cx']-c['cx'])>gap:
            if cur: toks.append(cur)
            cur=''
        cur+=c['c']; prev=c
    if cur: toks.append(cur)
    return toks
# TF row bands from number spans: find number char clusters at x>550 size~10
nums=[c for c in chars if c['cx']>548 and c['size']<10.5 and c['c'] in '\x13\x14\x15\x16\x17\x18\x19\x1a\x1b\x1c']
nums.sort(key=lambda c:c['cy'])
print('number glyphs:', [(round(c['cy']), repr(c['c'])) for c in nums[:50]])
# group number glyphs by cy proximity (within 6)
groups=[]
for c in nums:
    if groups and c['cy']-groups[-1][-1]['cy']<7: groups[-1].append(c)
    else: groups.append([c])
anchors=[]
for g in groups:
    g.sort(key=lambda c:-c['cx'])
    txt=''.join(c['c'] for c in g)
    anchors.append((g[0]['cy'],txt))
print('anchors:', anchors)
# TF questions are first 20 anchors; band = [anchor_cy-8, next_anchor_cy-8) but question text cy approx anchor+? use midpoints
tf_anchors=anchors[:20]
for i,(cy,txt) in enumerate(tf_anchors):
    ylo=cy-9
    yhi=(tf_anchors[i+1][0]-9) if i<19 else 460
    toks=line_tokens(ylo,yhi)
    toks=[t for t in toks if t.strip('\x0b\x0c')]
    known=qs[i]['text'].split()
    print(f'Q{i+1} toks={len(toks)} known={len(known)}')
    if i in (0,11):
        print('  extracted:', toks)
        print('  known    :', known)
