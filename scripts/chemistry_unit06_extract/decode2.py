import pymupdf, json, collections
pk=json.load(open('store/packs/chemistry-2025-model-01.json',encoding='utf-8'))
qs=pk['models'][0]['questions']
d=pymupdf.open('google_drive/نماذج_اختبارات_الكيمياء_ثالث_ثانوي_2025م.pdf')
p=d[5]
spans=[]
for b in p.get_text('dict')['blocks']:
    for l in b.get('lines',[]):
        for s in l['spans']:
            if 'PTBoldHeading' in s['font']: continue
            spans.append((round(s['bbox'][1],1), round(s['bbox'][0],1), round(s['bbox'][2],1), s['font'], round(s['size'],1), s['text']))
spans.sort(key=lambda s:(s[0],-s[1]))
# cluster lines by y0 tolerance 5
lines=[]
for s in spans:
    if lines and abs(s[0]-lines[-1][0][0])<=5:
        lines[-1].append(s)
    else:
        lines.append([s])
print('lines:',len(lines))
for li,ln in enumerate(lines):
    ln_sorted=sorted(ln,key=lambda s:-s[1])
    desc=' || '.join(f"x{s[1]} s{s[4]} {s[3].split('+')[-1][:12]} {s[5][:38]!r}" for s in ln_sorted)
    print(li, round(ln[0][0]), desc[:230])
