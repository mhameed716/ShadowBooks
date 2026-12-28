import pymupdf, json, collections, re
d=pymupdf.open('google_drive/نماذج_اختبارات_الكيمياء_ثالث_ثانوي_2025م.pdf')
bank=json.load(open('/tmp/chem_bankA6.json',encoding='utf-8'))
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
                        if cy<112: continue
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
    return sorted(centers,reverse=True)
def parse_key(p):
    chars=digit_chars(p); centers=find_centers(chars)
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
    ans={}; orphans=[]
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
                if 1<=a<=4: orphans.append((pair,a))
    if orphans:
        left_last=max([q for q in ans if q>=41], default=47)
        seq=[a for pair,a in orphans if pair==2]
        for i,a in enumerate(seq,1):
            q=left_last+i
            if q<=50 and q not in ans: ans[q]=a
    return ans
pk=json.load(open('store/packs/chemistry-2025-model-01.json',encoding='utf-8'))
known={i+1:q['correct_option_number'] for i,q in enumerate(pk['models'][0]['questions'])}
for mk,model in bank.items():
    model['answer_key']=parse_key(d[model['answer_pdf']-1])
lens={k:len(v['answer_key']) for k,v in bank.items()}
print('key lens:',lens)
m1=bank['model01']['answer_key']
print('m1 50/50 pack match:',[m1.get(i) for i in range(1,51)]==[known[i] for i in range(1,51)])
# glyph fixes
raw=json.load(open('/tmp/glyphmap_final2.json',encoding='utf-8'))
gmap={}
for k,v in raw.items():
    gmap[chr(int(k[2:],16)) if k.startswith('U+') else k]=v
gmap.update({'\u0385':'ؤ','\u039d':'ج','\u03a1':'ح','\xb1':'±','\x08':'ْ','\x0f':'ّ','\u03be':'ض','\u038f':'ب','\u03c9':'ع','\u03b2':'س','\u03c5':'ظ','\u0389':'د','\u03f5':'م','\u03f8':'أ','\x0e':'ه','+':'H','\u02f0':'','\u03bf':'ض','\u039a':'ث','\u03a2':'ح','\u038c':'ئ','\u03c6':'ظ','\u03d9':'ك','\u0381':'أ','\u0388':'إ','\u03e9':'ه','\u02f5':'','\u02f7':''})
for ch in range(32,127): gmap.setdefault(chr(ch),chr(ch))
gmap['+']='H'
def dec(gw):
    return ''.join(gmap.get(c,'·') for c in gw).replace(' ','')
CORR={'الرئيسة':'الرئيسية','الماجنيتايت':'الماجنيتيت','الكهربية':'الكهربائية','الكهربي':'الكهربائي'}
def fix_text(t):
    t=re.sub(r'\)(\d{2,})\(', lambda m:'('+m.group(1)[::-1]+')', t)
    out=[]
    for w in t.split(' '):
        core=w.strip('.,:؛؟!')
        if core in CORR:
            pre=w[:len(w)-len(w.lstrip('.,:؛؟!'))]
            suf=w[w.rfind(core)+len(core):] if core in w else ''
            out.append(pre+CORR[core]+suf)
        else: out.append(w)
    return ' '.join(out)
for model in bank.values():
    for q in model['questions']:
        if q['type']=='tf':
            q['text']=fix_text(' '.join(dec(w) for w in q['glyph_words']))
        else:
            q['text']=fix_text(' '.join(dec(w) for w in q['glyph_qwords']).lstrip('.').strip())
            q['options']=[fix_text(' '.join(dec(w) for w in ogw)) for ogw in q['glyph_optwords']]
json.dump(bank,open('/tmp/chem_bankA7.json','w',encoding='utf-8'),ensure_ascii=False,indent=1)
json.dump({(f'U+{ord(k):04X}' if len(k)==1 else k):v for k,v in gmap.items()},open('/tmp/glyphmap_final3.json','w',encoding='utf-8'),ensure_ascii=False,indent=0)
unk=[(mk,q['n'],q['text'][:120]) for mk,m in bank.items() for q in m['questions'] if '·' in q['text'] or any('·' in o for o in q.get('options',[]))]
print('questions with residual ·:',len(unk))
for u in unk: print(u)
