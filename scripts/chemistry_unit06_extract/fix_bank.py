import json, collections
bank=json.load(open('/tmp/chem_bankA2.json',encoding='utf-8'))
pk=json.load(open('store/packs/chemistry-2025-model-01.json',encoding='utf-8'))
pqs=pk['models'][0]['questions']
known={i+1:q['correct_option_number'] for i,q in enumerate(pqs)}
ak=bank['model01']['answer_key']
ak={int(k):v for k,v in ak.items()}
print('m1 missing:',[q for q in range(1,51) if q not in ak])
print('m1 wrong:',[q for q in known if q in ak and ak[q]!=known[q]])
# unknown glyph codepoints in m1 diffs
gmapraw=json.load(open('/tmp/glyphmap_final.json',encoding='utf-8'))
gset=set()
for k in gmapraw:
    gset.add(chr(int(k[2:],16)) if k.startswith('U+') else k)
m1=bank['model01']
def show(i):
    q=m1['questions'][i]
    print('Q',i+1,'glyphs:',[w.encode('unicode_escape').decode() for w in q['glyph_words']] if q['type']=='tf' else '', 'known:',pqs[i]['text'])
for i in [9,10,11]:
    show(i)
q=m1['questions'][21]
print('Q22 glyph_qwords:',[w.encode('unicode_escape').decode() for w in q['glyph_qwords']])
q=m1['questions'][22]
print('Q23 glyph_qwords:',[w.encode('unicode_escape').decode() for w in q['glyph_qwords']])
q=m1['questions'][25]
print('Q26 glyph_qwords:',[w.encode('unicode_escape').decode() for w in q['glyph_qwords']])
q=m1['questions'][26]
print('Q27 glyph_qwords:',[w.encode('unicode_escape').decode() for w in q['glyph_qwords']])
q=m1['questions'][28]
print('Q29 glyph_qwords:',[w.encode('unicode_escape').decode() for w in q['glyph_qwords']])
# all unknown glyphs frequency across bank
cnt=collections.Counter()
def scan(gw):
    for w in gw:
        for c in w:
            if c not in gset and c not in '\x03': cnt[c]+=1
for model in bank.values():
    for q in model['questions']:
        if q['type']=='tf': scan(q['glyph_words'])
        else:
            scan(q['glyph_qwords'])
            for o in q['glyph_optwords']: scan(o)
print('unknown glyphs:', [(c.encode('unicode_escape').decode(),n) for c,n in cnt.most_common(30)])
