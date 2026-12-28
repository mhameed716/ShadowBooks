import pymupdf, json, collections, re
d=pymupdf.open('google_drive/نماذج_اختبارات_الكيمياء_ثالث_ثانوي_2025م.pdf')
raw=json.load(open('/tmp/glyphmap_tf.json',encoding='utf-8'))
gmap={}
for k,v in raw.items():
    gmap[chr(int(k[2:],16)) if k.startswith('U+') else k]=v
for code,val in {'\x13':'0','\x14':'1','\x15':'2','\x16':'3','\x17':'4','\x18':'5','\x19':'6','\x1a':'7','\x1b':'8','\x1c':'9','\x11':'.','\x03':' ','G':'d','\x0b':'(','\x0c':')','\x1d':':'}.items():
    gmap.setdefault(code,val)
DIG={'\x13':'0','\x14':'1','\x15':'2','\x16':'3','\x17':'4','\x18':'5','\x19':'6','\x1a':'7','\x1b':'8','\x1c':'9'}
SUP={'0':'⁰','1':'¹','2':'²','3':'³','4':'⁴','5':'⁵','6':'⁶','7':'⁷','8':'⁸','9':'⁹','+':'⁺','-':'⁻'}
SUB={'0':'₀','1':'₁','2':'₂','3':'₃','4':'₄','5':'₅','6':'₆','7':'₇','8':'₈','9':'₉','+':'₊','-':'₋'}
def page_chars(p):
    chars=[]
    for b in p.get_text('rawdict')['blocks']:
        if b['type']!=0: continue
        for l in b['lines']:
            for s in l['spans']:
                if 'PTBoldHeading' in s['font']: continue
                for c in s['chars']:
                    x0,y0,x1,y1=c['bbox']
                    chars.append({'c':c['c'],'cx':(x0+x1)/2,'cy':(y0+y1)/2,'x0':x0,'x1':x1,'size':round(s['size'],1),'font':s['font']})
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
def words_from_chars(sel,base_cy=None):
    sel=sorted(sel,key=lambda c:-c['cx'])
    if base_cy is None and sel: base_cy=sorted(c['cy'] for c in sel if c['size']>=10)[len([c for c in sel if c['size']>=10])//2] if any(c['size']>=10 for c in sel) else sel[0]['cy']
    out=[]; cur=[]
    for c in sel:
        if c['c']=='\x03':
            if cur: out.append(cur); cur=[]
        else: cur.append(c)
    if cur: out.append(cur)
    words=[]
    for wchars in out:
        # reverse maximal small-char runs (LTR formulas)
        res=[]; run=[]
        def flush():
            if run:
                res.extend(reversed(run)); run.clear()
        for c in wchars:
            if c['size']<10.0: run.append(c)
            else: flush(); res.append(c)
        flush()
        s=''
        for c in res:
            v=gmap.get(c['c'],'·')
            if c['size']<10.0:
                if c['cy']<base_cy-2.2: v=SUP.get(v,v)
                elif c['cy']>base_cy+1.2: v=SUB.get(v,v)
            s+=v
        s=s.strip('\x0b\x0c ')
        if s: words.append((s,''.join(c['c'] for c in wchars)))
    return words
def find_header_y(chars):
    bold=[c for c in chars if 'Bold' in c['font'] and c['size']>=11]
    bold.sort(key=lambda c:c['cy'])
    blines=[]
    for c in bold:
        if blines and c['cy']-blines[-1][0]['cy']<6: blines[-1].append(c)
        else: blines.append([c])
    found=[]
    for bl in blines:
        txt=' '.join(s for s,_ in words_from_chars(bl))
        if 'الإجابة' in txt and 'الصحيحة' in txt: found.append(bl[0]['cy'])
    return found[-1] if found else None
def parse_pageA(pno):
    p=d[pno]; chars=page_chars(p); anchors=find_anchors(chars)
    header_y=find_header_y(chars)
    questions=[]
    tf_anchors=[a for a in anchors if a[1].isdigit() and 1<=int(a[1])<=20]
    tf_anchors.sort(key=lambda a:int(a[1]))
    for idx,(cy,txt) in enumerate(tf_anchors):
        n=int(txt); ylo=cy-9
        if idx+1<len(tf_anchors): yhi=tf_anchors[idx+1][0]-9
        else: yhi=(header_y-3) if header_y else cy+30
        sel=[c for c in chars if ylo<=c['cy']<yhi and c['cx']<=540 and c['size']>=6.5 and 'Bold' not in c['font']]
        w=words_from_chars(sel)
        if not w:
            sel=[c for c in chars if ylo<=c['cy']<yhi and c['cx']<=540 and c['size']>=6.5]
            w=words_from_chars(sel)
        # strip simple parens tokens "()" remnants
        w=[(s,g) for s,g in w if s not in ('(',')','()')]
        questions.append({'n':n,'type':'tf','text':' '.join(s for s,_ in w),'glyph_words':[g for _,g in w]})
    numg=[c for c in chars if c['size']>=11.1 and c['c'] in '\x14\x15\x16\x17' and 100<c['cx']<545]
    numg.sort(key=lambda c:c['cy'])
    olines=[]
    for c in numg:
        if olines and c['cy']-olines[-1][0]['cy']<6: olines[-1].append(c)
        else: olines.append([c])
    olines=[l for l in olines if len(l)>=4]
    NUMSET={'\x14','\x15','\x16','\x17'}
    for oi,oline in enumerate(olines):
        ocy=oline[0]['cy']
        prev_limit=(olines[oi-1][0]['cy']+7) if oi>0 else ((header_y+14) if header_y else ocy-60)
        qsel=[c for c in chars if prev_limit<c['cy']<ocy-4 and c['size']>=6.5 and c['cx']<=545]
        qw=words_from_chars(qsel)
        qtext=' '.join(s for s,_ in qw).lstrip('.').strip()
        osel=[c for c in chars if ocy-9<c['cy']<ocy+9 and c['size']>=6.5 and c['cx']<545]
        osel.sort(key=lambda c:-c['cx'])
        bound_cxs=[c['cx'] for c in oline]
        opts_cr=[]; cur=[]
        for c in osel:
            if c['c'] in NUMSET and c['size']>=11.1 and any(abs(c['cx']-b)<4 for b in bound_cxs):
                opts_cr.append(cur); cur=[]
            else: cur.append(c)
        opts_cr.append(cur)
        opts_cr=[o for o in opts_cr if o]
        opts=[]; opts_gw=[]
        for o in opts_cr:
            w=words_from_chars(o)
            opts.append(' '.join(s for s,_ in w)); opts_gw.append([g for _,g in w])
        questions.append({'n':21+oi,'type':'mcq','text':qtext,'glyph_qwords':[g for _,g in qw],'options':opts,'glyph_optwords':opts_gw})
    questions.sort(key=lambda q:q['n'])
    return questions
def parse_answer_key(p):
    chars=[]
    for b in p.get_text('rawdict')['blocks']:
        if b['type']!=0: continue
        for l in b['lines']:
            for s in l['spans']:
                if not (14<=s['size']<=18): continue
                for c in s['chars']:
                    if c['c'].isdigit():
                        x0,y0,x1,y1=c['bbox']; chars.append({'cx':(x0+x1)/2,'cy':(y0+y1)/2,'c':c['c']})
    if not chars: return {}
    # column clusters by cx
    chars_x=sorted(chars,key=lambda c:c['cx'])
    cols=[]
    for c in chars_x:
        if cols and c['cx']-cols[-1][-1]['cx']<18: cols[-1].append(c)
        else: cols.append([c])
    col_centers=[sorted(c['cx'] for c in col)[len(col)//2] for col in cols]
    # keep 6 rightmost clusters with enough members? table has 6 columns; side texts may add clusters. Choose clusters count>=8
    big=[(cc,col) for cc,col in zip(col_centers,cols) if len(col)>=8]
    big.sort(key=lambda t:-t[0])
    if len(big)<6: return {}
    big=big[:6]
    centers=[cc for cc,_ in big]
    def col_idx(cx):
        return min(range(6),key=lambda i:abs(centers[i]-cx))
    # rows by cy
    chars.sort(key=lambda c:c['cy'])
    rows=[]
    for c in chars:
        if rows and c['cy']-rows[-1][-1]['cy']<8: rows[-1].append(c)
        else: rows.append([c])
    ans={}
    for row in rows:
        cells=collections.defaultdict(list)
        for c in row: cells[col_idx(c['cx'])].append(c)
        for pair in range(3):
            qc=cells.get(2*pair,[]); ac=cells.get(2*pair+1,[])
            if qc and ac:
                q=int(''.join(c['c'] for c in sorted(qc,key=lambda c:c['cx'])))
                a=int(''.join(c['c'] for c in sorted(ac,key=lambda c:c['cx'])))
                if 1<=q<=50 and 1<=a<=4 and q not in ans: ans[q]=a
    return ans
bank={}
for m in range(24):
    pno=5+m*4
    qs=parse_pageA(pno)
    key=parse_answer_key(d[pno+3])
    bank[f'model{m+1:02d}']={'pageA_pdf':pno+1,'answer_pdf':pno+4,'answer_key':key,'questions':qs}
json.dump(bank,open('/tmp/chem_bankA.json','w',encoding='utf-8'),ensure_ascii=False,indent=1)
json.dump({(f'U+{ord(k):04X}' if len(k)==1 else k):v for k,v in gmap.items()},open('/tmp/glyphmap_v4.json','w',encoding='utf-8'),ensure_ascii=False,indent=0)
pk=json.load(open('store/packs/chemistry-2025-model-01.json',encoding='utf-8'))
pqs=pk['models'][0]['questions']
m1=bank['model01']
print('m1 counts tf/mcq:',sum(1 for q in m1['questions'] if q['type']=='tf'),sum(1 for q in m1['questions'] if q['type']=='mcq'))
ndiff=0
for i in range(20):
    dec=m1['questions'][i]['text']
    if dec!=pqs[i]['text']: print('TF',i+1,'dec=',dec,'|| known=',pqs[i]['text']); ndiff+=1
print('TF diffs:',ndiff)
for i in range(20,29):
    q=m1['questions'][i]
    ok = q['text']==pqs[i]['text'] and q['options']==[o['text'] for o in pqs[i]['options']]
    print('MCQ',i+1,'OK' if ok else f"DIFF dec={q['text']!r} opts={q['options']} || known={pqs[i]['text']!r} {[o['text'] for o in pqs[i]['options']]}")
print('key lens:', sorted(set(len(v['answer_key']) for v in bank.values())))
print('m1 key match:', [m1['answer_key'].get(i) for i in range(1,51)]==[q['correct_option_number'] for q in pqs])
print('m1 missing:',[i for i in range(1,51) if i not in m1['answer_key']])
