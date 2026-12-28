import pymupdf, json, collections
pk=json.load(open('store/packs/chemistry-2025-model-01.json',encoding='utf-8'))
qs=pk['models'][0]['questions']
d=pymupdf.open('google_drive/نماذج_اختبارات_الكيمياء_ثالث_ثانوي_2025م.pdf')
p=d[5]
spans=[]
for b in p.get_text('dict')['blocks']:
    for l in b.get('lines',[]):
        for s in l['spans']:
            spans.append((round(s['bbox'][1]), round(s['bbox'][0]), s['font'], s['size'], s['text']))
spans.sort()
# TF question spans: TimesNewRoman (size ~11) starting \x11, before MCQ header (y<320)
tfspans=[s for s in spans if s[2]=='TimesNewRoman' and s[4].startswith('\x11') and s[0]<330]
print('TF spans found:', len(tfspans))
def words_from_span(t):
    toks=[tok for tok in t.split('\x03')]
    # drop trailing paren tokens and empties
    toks=[tok for tok in toks if tok.strip('\x0b\x0c ')]
    rev=[tok[::-1] for tok in reversed(toks)]
    return rev
votes=collections.defaultdict(collections.Counter)
unequal=[]
for i,(y,x,f,sz,t) in enumerate(tfspans[:20]):
    gw=words_from_span(t)
    known=qs[i]['text'].split()
    if len(gw)!=len(known):
        print(f'Q{i+1} word count mismatch extracted={len(gw)} known={len(known)}')
        print('  extracted:', gw)
        print('  known    :', known)
        continue
    for gword,kword in zip(gw,known):
        if len(gword)==len(kword):
            for gc,lc in zip(gword,kword):
                votes[gc][lc]+=1
        else:
            unequal.append((gword,kword))
gmap={}
conflicts=0
for gc,cnt in votes.items():
    top=cnt.most_common()
    gmap[gc]=top[0][0]
    if len(top)>1 and top[1][1]>=top[0][1]*0.5:
        conflicts+=1
        #print('conflict',repr(gc),top[:3])
print('glyphs mapped (equal pass):', len(gmap), 'conflicts:', conflicts)
print('unequal words:', len(unequal))
for gw,kw in unequal[:15]:
    print('  ',repr(gw),'||',kw, ' glyphs known:', ''.join(gmap.get(c,'?') for c in gw))
json.dump({('U+%04X'%ord(k)):v for k,v in gmap.items()}, open('/tmp/glyphmap1.json','w',encoding='utf-8'), ensure_ascii=False, indent=0)
# coverage on TF spans
tot=0; known_c=0
for y,x,f,sz,t in tfspans[:20]:
    for ch in t:
        if ch in '\x03\x0b\x0c\x1d ': continue
        tot+=1
        if ch in gmap: known_c+=1
print(f'TF glyph coverage: {known_c}/{tot} = {known_c/tot:.3f}')
