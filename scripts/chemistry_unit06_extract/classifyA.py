import json, re, collections
b=json.load(open('/tmp/chem_bankA7.json',encoding='utf-8'))
KEYS={
 'intro':['كيمياء حيوية','الغذاء المتكامل','مواد أساسية','هضم الطعام','عمليات الأساسية في جسم','كائن حي'],
 'carbohydrates':['كربوهيدرات','سكر','سكريات','جلوكوز','فركتوز','نشا','سليليوز','سيليولوز','سليلوز','لاكتوز','مالتوز','سكروز','جلاكتوز','فهلنج','سوربيتول','جلوكونيك','رامنوز','دكسترين','أحادية','ثنائية السكر','عديدة','أنولين','أنيولين','حلقي','مفتوح','CH2O','C6H12O6','CnH2nOn','2nOn','سكري'],
 'proteins':['بروتين','حمض أميني','حموض أمينية','حمض أمينا','ببتيد','جلايسين','غليسين','ألانين','زلال','أسبارتيك','جلوتاميك','ليوسين','أرجنين','أمينو','كربوكسيل','رابطة ببتيدية'],
 'lipids':['ليبيد','دهون','زيوت','جليسرول','حمض دهني','أحماض دهنية','تصبن','تزنخ','بالمتيك','لينوليك','زيت الزيتون','زيت الذرة','جلسريد','غليسرول'],
 'vitamins':['فيتامين'],
 'enzymes':['إنزيم','أنزيم','تميم','coenzyme','عامل حفاز','عوامل حفازة حيوية'],
}
# note: carbohydrates keywords that may overlap other units: 'سكر' appears also? print all matches for review
hits=[]
for mk,model in b.items():
    for q in model['questions']:
        text=q['text']+' | '+' '.join(q.get('options',[]))
        found=[]
        for lesson,kws in KEYS.items():
            for kw in kws:
                if kw.lower() in text.lower(): found.append((lesson,kw)); break
        if found: hits.append((mk,q['n'],q['type'],found,q['text'],q.get('options'),model['answer_key'].get(str(q['n']))))
print('total candidate hits:',len(hits))
cnt=collections.Counter()
for h in hits:
    for lesson,kw in h[3]: cnt[lesson]+=1
print(cnt)
for h in hits:
    print(h[0], 'Q'+str(h[1]), h[2], h[3], 'ANS=',h[6])
    print('  ',h[4][:170])
    if h[5]: print('   opts:',h[5])
json.dump([{'model':h[0],'n':h[1],'type':h[2],'found':h[3],'text':h[4],'options':h[5],'ans':h[6]} for h in hits], open('/tmp/chemA_unit6_candidates.json','w',encoding='utf-8'),ensure_ascii=False,indent=1)
