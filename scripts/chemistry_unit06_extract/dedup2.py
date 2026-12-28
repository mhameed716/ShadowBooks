import json, re, collections, os
uniq=json.load(open('/tmp/chem_unit6_sourcebank.json',encoding='utf-8'))
# manual merges: glycine/alanine stem group -> keep m09q26 representative
def is_aa_group(u):
    t=u['text']
    return u['bucket']=='proteins' and 'حمض أميني' in t and 'كربوكسيل' in t and ('أمينو' in t or 'الأمينو' in t)
group=[u for u in uniq if is_aa_group(u)]
print('AA group count:',len(group), [(u['source_model'],u['source_q'],u['correct']) for u in group])
rep=[u for u in group if u['source_model']==9 and u['source_q']==26][0]
out=[]
for u in uniq:
    if is_aa_group(u) and u is not rep: continue
    out.append(u)
uniq=out
# fix m09q18 garbled ratio text then aggressive dedup
for u in uniq:
    if u['source_model']==9 and u['source_q']==18:
        u['text']='نسبة الهيدروجين إلى الأكسجين في الكربوهيدرات 1:1.'
        u['image_needed']=True; u['image_reason']='نص نسبة H:O كان مشوّشًا في الاستخراج النصي — صورة من المصدر'
def norm(t):
    t=re.sub(r'\s+','',t)
    t=t.replace(':','').replace('(','').replace(')','').replace('.','').replace('،','').replace('...','').replace('……','')
    t=re.sub(r'\.+','',t)
    return t
seen={}; final=[]
for u in uniq:
    k=norm(u['text'])
    if k in seen:
        prev=seen[k]
        if u['image_needed'] and not prev['image_needed']:
            prev['image_needed']=True; prev['image_reason']=u['image_reason']
        continue
    seen[k]=u; final.append(u)
print('final unique:',len(final))
cnt=collections.Counter((u['bucket'],u['type']) for u in final)
for b in ['carbohydrates','proteins','lipids','vitamins','enzymes']:
    print(b,'TF',cnt[(b,'true_false')],'MCQ',cnt[(b,'multiple_choice')])
print('image needed:',sum(1 for u in final if u['image_needed']))
os.makedirs('store/reviews/chemistry-unit06',exist_ok=True)
with open('store/reviews/chemistry-unit06/source-bank.jsonl','w',encoding='utf-8') as f:
    for u in final:
        f.write(json.dumps(u,ensure_ascii=False)+'\n')
json.dump(final,open('/tmp/chem_unit6_finalbank.json','w',encoding='utf-8'),ensure_ascii=False,indent=1)
for u in final:
    print(f"{u['bucket'][:4]} {u['type'][:2]} m{u['source_model']:02d}q{u['source_q']:02d} {'IMG' if u['image_needed'] else '   '} {u['text'][:95]}")
