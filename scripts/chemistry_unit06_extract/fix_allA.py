import pymupdf, json, collections, re
d=pymupdf.open('google_drive/نماذج_اختبارات_الكيمياء_ثالث_ثانوي_2025م.pdf')
bank=json.load(open('/tmp/chem_bankA5.json',encoding='utf-8'))
# --- fix answer keys 48-50 sequential fill ---
DIG={'\x13':'0','\x14':'1','\x15':'2','\x16':'3','\x17':'4','\x18':'5','\x19':'6','\x1a':'7','\x1b':'8','\x1c':'9'}
def digit_chars(p):
    chars=[]
    for b in p.get_text('rawdict')['blocks']:
        if b['type']!=0: continue
        for l in b['lines']:
            for s in l['spans']:
                for c in s['chars']:
                    ch=c['c']
                    if ch.isdigit() or ch in DIG:
                        x0,y0,x1,y1=c['bbox']; cy=(y0+y1)/2
                        if cy<150: continue
                        chars.append({'cx':(x0+x1)/2,'cy':cy,'c':DIG.get(ch,ch)})
    return chars
def find_centers(chars):
    bins=collections.Counter(int(c['cx']//5)*5 for c in chars)
    peaks=[]
    for x in sorted(bins):
        if bins[x]>=6 and bins[x]>=bins.get(x-5,0) and bins[x]>=bins.get(x+5,0):
            peaks.append((bins[x],x))
    peaks.sort(reverse=True)
    centers=[]
    for cnt,x in peaks:
        if all(abs(x-c)>28 for c in centers): centers.append(x+2.5)
        if len(centers)==6: break
    return sorted(centers,reverse=True), chars
def parse_key(p):
    centers,chars=find_centers(digit_chars(p))
    if len(centers)<6: return {}
    def col_idx(cx):
        dists=[abs(cx-c) for c in centers]
        i=min(range(6),key=lambda i:dists[i])
        return i if dists[i]<=24 else None
    chars.sort(key=lambda c:c['cy'])
    rows=[]
    for c in chars:
        if rows and c['cy']-rows[-1][-1]['cy']<9: rows[-1].append(c)
        else: rows.append([c])
    ans={}
    orphan_answers=[]  # (pair_index, value) in y order
    for row in rows:
        cells=collections.defaultdict(list)
        for c in row:
            i=col_idx(c['cx'])
            if i is not None: cells[i].append(c)
        for pair in range(3):
            qc=cells.get(2*pair,[]); ac=cells.get(2*pair+1,[])
            if qc and ac:
                q=int(''.join(c['c'] for c in sorted(qc,key=lambda c:c['cx'])))
                a=int(''.join(c['c'] for c in sorted(ac,key=lambda c:c['cx'])))
                if 1<=q<=50 and 1<=a<=4 and q not in ans: ans[q]=a
            elif ac and not qc:
                a=int(''.join(c['c'] for c in sorted(ac,key=lambda c:c['cx'])))
                if 1<=a<=4: orphan_answers.append((pair,a))
    # fill missing sequentially: orphans belong to left block (pair 2) after its last numbered q
    if orphan_answers:
        # left block last numbered
        left_last=max([q for q in ans if q>=41], default=47)
        seq=[a for pair,a in orphan_answers if pair==2]
        for i,a in enumerate(seq,1):
            q=left_last+i
            if q<=50 and q not in ans: ans[q]=a
    return ans
pk=json.load(open('store/packs/chemistry-2025-model-01.json',encoding='utf-8'))
known={i+1:q['correct_option_number'] for i,q in enumerate(pk['models'][0]['questions'])}
lens={}
for mk,model in bank.items():
    ans=parse_key(d[model['answer_pdf']-1])
    model['answer_key']=ans; lens[mk]=len(ans)
print('key lens:',lens)
m1=bank['model01']['answer_key']
print('m1 match pack 50/50:',[m1.get(i) for i in range(1,51)]==[known[i] for i in range(1,51)],'missing:',[q for q in range(1,51) if q not in m1],'wrong:',[q for q in known if q in m1 and m1[q]!=known[q]])
json.dump(bank,open('/tmp/chem_bankA6.json','w',encoding='utf-8'),ensure_ascii=False,indent=1)
# --- residual glyph contexts ---
raw=json.load(open('/tmp/glyphmap_final2.json',encoding='utf-8'))
gmap={}
for k,v in raw.items():
    gmap[chr(int(k[2:],16)) if k.startswith('U+') else k]=v
gmap.update({'\u0385':'ؤ','\u039d':'ج','\u03a1':'ح','\xb1':'±','\x08':'ْ','\x0f':'ّ','\u03be':'ض','\u038f':'ب','\u03c9':'ع','\u03b2':'س','\u03c5':'ظ','\u0389':'د','\u03f5':'م','\u03f8':'أ','\x0e':'ه','+':'H','\u02f0':''})
for ch in range(32,127): gmap.setdefault(chr(ch),chr(ch))
gmap['+']='H'
def dec(gw): return ''.join(gmap.get(c,'·') for c in gw)
cnt=collections.Counter(); examples=collections.defaultdict(list)
for mk,model in bank.items():
    for q in model['questions']:
        gl=[]
        if q['type']=='tf': gl=q['glyph_words']
        else:
            gl=q['glyph_qwords']
            for o in q['glyph_optwords']: gl+=o
        for gw in gl:
            for c in gw:
                if c not in gmap:
                    cnt[c]+=1
                    w=dec(gw)
                    if w not in examples[c] and len(examples[c])<10: examples[c].append(w)
print('RESIDUAL:')
for c,n in cnt.most_common():
    print(c.encode('unicode_escape').decode(), n, examples[c])
