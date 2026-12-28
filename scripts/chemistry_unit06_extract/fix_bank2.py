import json, collections
bank=json.load(open('/tmp/chem_bankA2.json',encoding='utf-8'))
raw=json.load(open('/tmp/glyphmap_final.json',encoding='utf-8'))
gmap={}
for k,v in raw.items():
    gmap[chr(int(k[2:],16)) if k.startswith('U+') else k]=v
targets=['\u03be','\u038f','\u03c9','\u02f0','\u03b2','\u03bf','\u03c5','\u0389','\u03f5','\u02f5','\u02ec','\u02f7','\u03f8','\x0e']
def dec(gw):
    return ''.join(gmap.get(c,'·') for c in gw)
shown=collections.Counter()
for mk,model in bank.items():
    for q in model['questions']:
        words=[]
        if q['type']=='tf': words=[dec(w) for w in q['glyph_words']]
        else:
            words=[dec(w) for w in q['glyph_qwords']]
            for o in q['glyph_optwords']: words+= [dec(w) for w in o]
        for w in words:
            if '·' in w:
                # find unknown glyph positions
                pass
# per-glyph context from glyph words directly
ctx=collections.defaultdict(list)
for mk,model in bank.items():
    for q in model['questions']:
        gl=[]
        if q['type']=='tf': gl=q['glyph_words']
        else:
            gl=q['glyph_qwords']
            for o in q['glyph_optwords']: gl+=o
        for gw in gl:
            for t in targets:
                if t in gw and len(ctx[t])<6:
                    ctx[t].append(dec(gw))
for t in targets:
    print(t.encode('unicode_escape').decode(), ctx[t])
