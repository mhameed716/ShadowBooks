import pymupdf, json, collections, re
d=pymupdf.open('google_drive/نماذج_اختبارات_الكيمياء_ثالث_ثانوي_2025م.pdf')
bank=json.load(open('/tmp/chem_bankA.json',encoding='utf-8'))
raw=json.load(open('/tmp/glyphmap_v4.json',encoding='utf-8'))
gmap={}
for k,v in raw.items():
    gmap[chr(int(k[2:],16)) if k.startswith('U+') else k]=v
pk=json.load(open('store/packs/chemistry-2025-model-01.json',encoding='utf-8'))
pqs=pk['models'][0]['questions']
# --- learn missing glyphs from model1 equal-length word pairs ---
votes=collections.defaultdict(collections.Counter)
def learn(gw,kw):
    if len(gw)==len(kw):
        for gc,lc in zip(gw,kw): votes[gc][lc]+=1
m1=bank['model01']
for i in range(20):
    gw=m1['questions'][i]['glyph_words']; kw=pqs[i]['text'].split()
    if len(gw)==len(kw):
        for a,b in zip(gw,kw): learn(a,b)
for i in range(20,29):
    q=m1['questions'][i]
    gw=q['glyph_qwords']; kw=[w for w in pqs[i]['text'].split() if set(w)!={'.'}]
    gw2=[w for w in gw if set(w)!={'.'}]
    if len(gw2)==len(kw):
        for a,b in zip(gw2,kw): learn(a,b)
    for ogw,okw in zip(q['glyph_optwords'],[o['text'].split() for o in pqs[i]['options']]):
        if len(ogw)==len(okw):
            for a,b in zip(ogw,okw): learn(a,b)
added=0
for gc,cnt in votes.items():
    top,topn=cnt.most_common(1)[0]
    if gc not in gmap and topn>=1 and len(cnt)==1:
        gmap[gc]=top; added+=1
print('learned new glyphs:',added, {repr(k):v for k,v in gmap.items() if votes.get(k) and len(votes[k])==1 and cnt.most_common(1)[0][1]>=1 and k in votes and sum(votes[k].values())>=1 and len(k)==1 and k not in raw and not k.startswith('U')} if False else '')
SUP={'0':'⁰','1':'¹','2':'²','3':'³','4':'⁴','5':'⁵','6':'⁶','7':'⁷','8':'⁸','9':'⁹'}
SUB={'0':'₀','1':'₁','2':'₂','3':'₃','4':'₄','5':'₅','6':'₆','7':'₇','8':'₈','9':'₉'}
def dec(gw):
    return ''.join(gmap.get(c,'·') for c in gw)
CORR={'الرئيسة':'الرئيسية','الماجنيتايت':'الماجنيتيت','الكهربية':'الكهربائية','الكهربي':'الكهربائي'}
def fix_text(t):
    return ' '.join(CORR.get(w,w) for w in t.split(' '))
for mk,model in bank.items():
    for q in model['questions']:
        q['text']=fix_text(' '.join(dec(w) for w in q['glyph_words'])) if q['type']=='tf' else q['text']
        if q['type']=='mcq':
            q['text']=fix_text(' '.join(dec(w) for w in q['glyph_qwords']).lstrip('.').strip())
            q['options']=[fix_text(' '.join(dec(w) for w in ogw)) for ogw in q['glyph_optwords']]
# --- answer keys via histogram columns ---
def parse_key(p):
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
    if not chars: return {}
    # histogram bins 5pt
    bins=collections.Counter(int(c['cx']//5)*5 for c in chars)
    peaks=[]
    xs=sorted(bins)
    for x in xs:
        if bins[x]>=6 and bins[x]>=bins.get(x-5,0) and bins[x]>=bins.get(x+5,0):
            peaks.append((bins[x],x))
    peaks.sort(reverse=True)
    centers=[]
    for cnt,x in peaks:
        if all(abs(x-c)>28 for c in centers): centers.append(x+2.5)
        if len(centers)==6: break
    if len(centers)<6: return {}
    centers.sort(reverse=True)
    def col_idx(cx):
        dists=[abs(cx-c) for c in centers]
        i=min(range(6),key=lambda i:dists[i])
        return i if dists[i]<=16 else None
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
for mk,model in bank.items():
    pno=model['answer_pdf']-1
    model['answer_key']=parse_key(d[pno])
json.dump(bank,open('/tmp/chem_bankA2.json','w',encoding='utf-8'),ensure_ascii=False,indent=1)
json.dump({(f'U+{ord(k):04X}' if len(k)==1 else k):v for k,v in gmap.items()},open('/tmp/glyphmap_final.json','w',encoding='utf-8'),ensure_ascii=False,indent=0)
m1=bank['model01']
print('m1 key complete:',len(m1['answer_key']),'match pack:',[m1['answer_key'].get(i) for i in range(1,51)]==[q['correct_option_number'] for q in pqs])
print('key lens all models:',{k:len(v['answer_key']) for k,v in bank.items()})
nd=0
for i in range(20):
    if m1['questions'][i]['text']!=pqs[i]['text']: print('TF DIFF',i+1,m1['questions'][i]['text'],'||',pqs[i]['text']); nd+=1
print('TF diffs:',nd)
for i in range(20,29):
    q=m1['questions'][i]
    if q['text']!=pqs[i]['text'] or q['options']!=[o['text'] for o in pqs[i]['options']]:
        print('MCQ DIFF',i+1,q['text'],q['options'],'||',pqs[i]['text'],[o['text'] for o in pqs[i]['options']])
unk=sum(1 for v in bank.values() for q in v['questions'] if '·' in q['text'] or any('·' in o for o in q.get('options',[])))
print('questions with unknown glyphs:',unk,'of',sum(len(v['questions']) for v in bank.values()))
