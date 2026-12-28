import pymupdf, json, sys
pk=json.load(open('store/packs/chemistry-2025-model-01.json',encoding='utf-8'))
qs=pk['models'][0]['questions']
print('pack Q1:', repr(qs[0]['text']))
print('pack Q1 opts:', qs[0]['options'])
print('pack Q21:', repr(qs[20]['text']), qs[20]['options'])
d=pymupdf.open('google_drive/نماذج_اختبارات_الكيمياء_ثالث_ثانوي_2025م.pdf')
p=d[5]
spans=[]
for b in p.get_text('dict')['blocks']:
    for l in b.get('lines',[]):
        for s in l['spans']:
            spans.append((round(s['bbox'][1]), round(s['bbox'][0]), s['font'], s['text']))
spans.sort()
# question text spans: TimesNewRoman (not Bold) starting with \x11, y in 120..330
qspans=[s for s in spans if s[2]=='TimesNewRoman' and s[3].startswith('\x11') and 120<=s[0]<=335]
print('question spans page6:', len(qspans))
for i,(y,x,f,t) in enumerate(qspans[:13]):
    toks=[tok for tok in t.split('\x03') if tok.strip('\x0b\x0c\x03 ')]
    rev=[tok[::-1] for tok in reversed(toks)]
    known=qs[i]['text'].split()
    print(f'--- Q{i+1} extracted words: {len(rev)} known: {len(known)}')
    for a,b in zip(rev,known):
        print('   ', repr(a), '||', b)
