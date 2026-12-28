import json, re, collections
bank=json.load(open('/tmp/chem_bankA7.json',encoding='utf-8'))
cand=json.load(open('/tmp/chemA_unit6_candidates.json',encoding='utf-8'))
EXCLUDE={(3,26),(4,27),(5,26),(6,26),(8,26),(17,25),(18,25),(20,26)}
def get_q(mnum,n):
    mk=f'model{mnum:02d}'
    for q in bank[mk]['questions']:
        if q['n']==n: return q
    return None
def ans_of(mnum,n):
    return bank[f'model{mnum:02d}']['answer_key'].get(str(n))
# manual bucket overrides by (model,n)
OVERRIDE_B={}
def setb(m,n,b): OVERRIDE_B[(m,n)]=b
for (m,n) in [(1,29),(2,29),(3,29),(4,30),(5,29),(6,29),(7,30),(8,29),(10,27),(15,28),(18,28),(24,28)]:
    setb(m,n,'lipids')
setb(5,17,'lipids'); setb(13,18,'lipids'); setb(16,28,'lipids')
for m,n in [(1,18),(3,19),(4,18),(6,17),(6,19),(7,20),(8,16),(8,18),(10,18),(11,17),(13,17),(15,18),(17,18),(18,18),(19,19),(20,18),(20,19),(21,17),(22,16),(23,17),(24,15),(24,17)]:
    setb(m,n,'proteins')
# fix texts
VITMAP={'$':'A','%':'B','&':'C',"'":'D','(':'E'}
def fix_texts(text,options):
    t=text
    t=t.replace('الأمنين','الألانين').replace('الامنين','الألانين').replace('أمنين','الألانين')
    t=t.replace('الاسبارتيك','الأسبارتيك')
    # sugar plus fixes
    t=t.replace(' ه ',' + ').replace('فركتوزه ','فركتوز + ').replace('ه فركتوز','+ فركتوز')
    t=re.sub(r'\)\s*جلوكوز', '(جلوكوز', t) if False else t
    opts=[]
    for o in (options or []):
        oo=o.strip()
        if oo in VITMAP: oo=VITMAP[oo]
        oo=oo.replace('الأمنين','الألانين').replace('الامنين','الألانين')
        if oo=='أمنين': oo='الألانين'
        oo=oo.replace('الاسبارتيك','الأسبارتيك')
        oo=oo.replace(' ه ',' + ').replace('فركتوزه ','فركتوز + ')
        opts.append(oo)
    return t,opts
def bucket_for(mnum,n,text,options,found):
    if (mnum,n) in OVERRIDE_B: return OVERRIDE_B[(mnum,n)]
    lessons=[l for l,_ in found]
    t=text
    if 'فيتامين' in t and ('فيتامين' in t): return 'vitamins'
    if 'فيتامين' in t: return 'vitamins'
    # stem-first rules
    for kw,b in [('سكر','carbohydrates'),('نشا','carbohydrates'),('كربوهيدرات','carbohydrates'),('جلوكوز','carbohydrates'),('فركتوز','carbohydrates'),('جلوكونيك','carbohydrates')]:
        if kw in t: return b
    if 'ليبيد' in t or 'الدهون' in t or 'الزيوت' in t or 'زيت' in t or 'حمض دهني' in t or 'جليسرول' in t:
        return 'lipids'
    if 'حمض أميني' in t or 'حموض أمينية' in t or 'بروتين' in t or 'ببتيد' in t or 'أمينو' in t or 'كربوكسيل' in t:
        return 'proteins'
    # fallback first found (excluding category-options lessons when stem is category question handled above)
    if lessons: return lessons[0]
    return 'carbohydrates'
items=[]
for c in cand:
    mnum=int(c['model'][5:]); n=c['n']
    if (mnum,n) in EXCLUDE: continue
    q=get_q(mnum,n)
    text,opts=fix_texts(c['text'], c['options'])
    b=bucket_for(mnum,n,text,opts,c['found'])
    typ='true_false' if c['type']=='tf' else 'multiple_choice'
    if typ=='true_false': opts=['صح','خطأ']
    items.append({'source_model':mnum,'source_q':n,'type':typ,'text':text,'options':opts,'correct':c['ans'],'bucket':b,'source':'A','image_needed':False,'image_reason':''})
# formula TF replaces
FORM={"تتكون الكربوهيدرات من (C ، H ، O).":(5,16)}
for it in items:
    if it['source_model']==5 and it['source_q']==16:
        it['text']='تتكون الكربوهيدرات من (C ، H ، O).'; it['image_needed']=True; it['image_reason']='معادلة/صيغة كيميائية'
    if it['source_model']==14 and it['source_q']==17:
        it['text']='تتكون الكربوهيدرات من (C ، H ، O ، N).'; it['image_needed']=True; it['image_reason']='معادلة/صيغة كيميائية'
    if it['source_model']==15 and it['source_q']==17:
        it['text']='تتكون الكربوهيدرات من (C ، H ، O ، N).'; it['image_needed']=True; it['image_reason']='معادلة/صيغة كيميائية'
    if it['source_model']==19 and it['source_q']==18:
        it['text']='تتكون الكربوهيدرات من (C ، H ، O).'; it['image_needed']=True; it['image_reason']='معادلة/صيغة كيميائية'
# gap TFs
gapTF=[
 (2,20,'المجموعة الحمضية في الحموض الأمينية -NH₂.'),
 (13,20,'المجموعة الوظيفية المسؤولة عن الخواص الحمضية في الحموض الأمينية -NH₂.'),
 (18,20,'المجموعة الحمضية في الحموض الأمينية -NH₂.'),
 (22,20,'المجموعة الوظيفية القاعدية في الحموض الأمينية -NH₂.'),
 (23,20,'المجموعة المسؤولة عن الخواص الحمضية في الحمض الأميني -NH₂.'),
]
for mnum,n,txt in gapTF:
    items.append({'source_model':mnum,'source_q':n,'type':'true_false','text':txt,'options':['صح','خطأ'],'correct':ans_of(mnum,n),'bucket':'proteins','source':'A-gap-image','image_needed':True,'image_reason':'سؤال من شريط صورة في المصدر (معادلة/صيغة -NH₂) غير مقروء نصيًا'})
# B page unit6 (transcribed visually)
Bitems=[
 (1,49,'فيتامين يساعد في إنتاج خلايا الدم الحمراء ......',['A','E','B₁₂','C']),
 (4,49,'فيتامين مهم للأنسجة الرابطة ......',['A','C','B₁₂','D']),
 (6,49,'فيتامين يساعد في إنتاج خلايا الدم الحمراء .......',['A','C','D','B₁₂']),
 (7,31,'فيتامين يذوب في الماء .....',['A','E','C','D']),
 (8,49,'فيتامين يساعد في إنتاج خلايا الدم الحمراء ....',['A','C','E','B₁₂']),
 (10,49,'فيتامين يساعد على امتصاص الحديد ....',['A','C','B₁₂','D']),
 (14,49,'فيتامين مهم لصحة العيون ......',['A','C','B₁₂','D']),
 (15,49,'فيتامين يساعد في إنتاج خلايا الدم الحمراء ....',['B₁₂','C','A','D']),
 (16,49,'فيتامين يساعد في إنتاج خلايا الدم الحمراء ....',['A','D','C','B₁₂']),
 (17,49,'الحمض الدهني عبارة عن سلسلة هيدروكربونية تنتهي بـ ....',['-OH','-CN','-CONH₂','-COOH']),
 (18,49,'فيتامين مانع للتسمم ....',['B₁₂','C','A','D']),
 (19,49,'فيتامين يساعد في إنتاج خلايا الدم الحمراء ....',['D','C','B₁₂','A']),
 (20,49,'فيتامين يساعد في إنتاج خلايا الدم الحمراء ....',['A','C','D','B₁₂']),
 (23,49,'فيتامين يساعد في إنتاج خلايا الدم الحمراء ....',['C','A','E','B₁₂']),
 (24,49,'فيتامين مهم لصحة العيون ....',['C','B₁₂','D','A']),
]
for mnum,n,txt,opts in Bitems:
    b='lipids' if mnum==17 else 'vitamins'
    need=(mnum==17)
    items.append({'source_model':mnum,'source_q':n,'type':'multiple_choice','text':txt,'options':opts,'correct':ans_of(mnum,n),'bucket':b,'source':'B-image','image_needed':need,'image_reason':'خيارات بصيغ كيميائية (-COOH وغيرها) من المصدر' if need else ''})
print('occurrences:',len(items))
# mark vitamin-letter A questions as image_needed? They are clear after mapping; but user said unclear -> image. Letter options were garbled in extraction; verified via crops for m02/m03. Mark those with any original $%&( options as image_needed (crop from source).
for it in items:
    if it['source']=='A' and it['type']=='multiple_choice':
        orig=get_q(it['source_model'],it['source_q'])
        if orig and any(o.strip() in VITMAP for o in orig.get('options',[])):
            it['image_needed']=True; it['image_reason']='خيارات بحروف لاتينية (فيتامينات) غير واضحة نصيًا في الاستخراج — صورة من المصدر'
    if it['source']=='A' and it['type']=='multiple_choice' and ('الألانين' in str(it['options']) and it['source_model'] in (9,10,12,19)):
        it['image_needed']=True; it['image_reason']='خيار الحمض الأميني كان غير واضح في الاستخراج النصي — صورة من المصدر'
# dedup by normalized text
def norm(t):
    t=re.sub(r'\s+',' ',t.strip())
    t=t.strip(' .،؛:()؟!')
    return t
seen={}
uniq=[]
dups=0
for it in items:
    k=norm(it['text'])
    if it['type']=='true_false': k2=k
    else: k2=k+'|'+','.join(sorted(it['options']))
    # TF dedup by text only; MCQ dedup by text+option set
    key=k2
    if key in seen:
        dups+=1
        # keep image_needed if any occurrence needs it
        prev=seen[key]
        if it['image_needed'] and not prev['image_needed']:
            prev['image_needed']=True; prev['image_reason']=it['image_reason']
        continue
    seen[key]=it; uniq.append(it)
print('unique:',len(uniq),'dups removed:',dups)
cnt=collections.Counter((u['bucket'],u['type']) for u in uniq)
for b in ['carbohydrates','proteins','lipids','vitamins','enzymes']:
    print(b,'TF',cnt[(b,'true_false')],'MCQ',cnt[(b,'multiple_choice')],'total',cnt[(b,'true_false')]+cnt[(b,'multiple_choice')])
print('image_needed unique:',sum(1 for u in uniq if u['image_needed']))
for u in uniq:
    if u['image_needed']: print(' IMG m',u['source_model'],'Q',u['source_q'],u['type'],u['text'][:80],'|',u['image_reason'][:50])
json.dump(items,open('/tmp/chem_unit6_occurrences.json','w',encoding='utf-8'),ensure_ascii=False,indent=1)
json.dump(uniq,open('/tmp/chem_unit6_sourcebank.json','w',encoding='utf-8'),ensure_ascii=False,indent=1)
# print all uniq texts grouped
for b in ['carbohydrates','proteins','lipids','vitamins']:
    print('\n==',b)
    for u in [x for x in uniq if x['bucket']==b]:
        print(u['type'][:2], f"m{u['source_model']}q{u['source_q']}", u['text'][:110], '| ans',u['correct'], u['options'] if u['type']=='multiple_choice' else '')
