import pymupdf, json, collections, re
d=pymupdf.open('google_drive/نماذج_اختبارات_الكيمياء_ثالث_ثانوي_2025م.pdf')
bank=json.load(open('/tmp/chem_bankA3.json',encoding='utf-8'))
raw=json.load(open('/tmp/glyphmap_final2.json',encoding='utf-8'))
gmap={}
for k,v in raw.items():
    gmap[chr(int(k[2:],16)) if k.startswith('U+') else k]=v
gmap.update({'\u0385':'ؤ','\u039d':'ج','\u03a1':'ح','\xb1':'±','\x08':'ْ','\x0f':'ّ'})
def dec(gw): return ''.join(gmap.get(c,'·') for c in gw)
CORR={'الرئيسة':'الرئيسية','الماجنيتايت':'الماجنيتيت','الكهربية':'الكهربائية','الكهربي':'الكهربائي'}
def fix_text(t):
    t=re.sub(r'\)(\d{2,})\(', lambda m:'('+m.group(1)[::-1]+')', t)
    out=[]
    for w in t.split(' '):
        core=w.strip('.,:؛؟!')
        if core in CORR:
            pre=w[:len(w)-len(w.lstrip('.,:؛؟!'))]; suf=w[len(w.rstrip('.,:؛؟!')):] if False else w[w.rfind(core)+len(core):] if core in w else ''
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
def digit_chars(p):
    chars=[]
    for b in p.get_text('rawdict')['blocks']:
        if b['type']!=0: continue
        for l in b['lines']:
            for s in l['spans']:
                for c in s['chars']:
                    if c['c'].isdigit():
                        x0,y0,x1,y1=c['bbox']; cy=(y0+y1)/2
                        if cy<150: continue
                        chars.append({'cx':(x0+x1)/2,'cy':cy,'c':c['c']})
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
    ans={}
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
    return ans
pk=json.load(open('store/packs/chemistry-2025-model-01.json',encoding='utf-8'))
known={i+1:q['correct_option_number'] for i,q in enumerate(pk['models'][0]['questions'])}
lens={}
for mk,model in bank.items():
    ans=parse_key(d[model['answer_pdf']-1])
    model['answer_key']=ans; lens[mk]=len(ans)
print('key lens:',lens)
m1=bank['model01']['answer_key']
print('m1 match:',[m1.get(i) for i in range(1,51)]==[known[i] for i in range(1,51)],'missing:',[q for q in range(1,51) if q not in m1],'wrong:',[q for q in known if q in m1 and m1[q]!=known[q]])
json.dump(bank,open('/tmp/chem_bankA4.json','w',encoding='utf-8'),ensure_ascii=False,indent=1)
unkq=[(mk,q['n'],q['text']) for mk,model in bank.items() for q in model['questions'] if '·' in q['text'] or any('·' in o for o in q.get('options',[]))]
print('questions with residual unknowns:',len(unkq))
for u in unkq[:12]: print(u)
