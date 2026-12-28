import pymupdf, json, collections
pk=json.load(open('store/packs/chemistry-2025-model-01.json',encoding='utf-8'))
qs=pk['models'][0]['questions']
d=pymupdf.open('google_drive/نماذج_اختبارات_الكيمياء_ثالث_ثانوي_2025م.pdf')
p=d[5]
chars=[]
for b in p.get_text('rawdict')['blocks']:
    if b['type']!=0: continue
    for l in b['lines']:
        for s in l['spans']:
            if 'PTBoldHeading' in s['font']: continue
            for c in s['chars']:
                x0,y0,x1,y1=c['bbox']
                chars.append({'c':c['c'],'cx':(x0+x1)/2,'cy':(y0+y1)/2,'size':s['size'],'font':s['font']})
def band_tokens(ylo,yhi):
    sel=[c for c in chars if ylo<=c['cy']<yhi and c['cx']<=540 and 'Bold' not in c['font']]
    sel.sort(key=lambda c:-c['cx'])
    s=''.join(c['c'] for c in sel)
    toks=[t for t in s.split('\x03')]
    toks=[t.strip('\x0b\x0c ') for t in toks]
    toks=[t for t in toks if t]
    return toks
nums=[c for c in chars if c['cx']>548 and c['size']<10.5 and c['c'] in '\x13\x14\x15\x16\x17\x18\x19\x1a\x1b\x1c']
nums.sort(key=lambda c:c['cy'])
groups=[]
for c in nums:
    if groups and c['cy']-groups[-1][-1]['cy']<7: groups[-1].append(c)
    else: groups.append([c])
anchors=[set()==None or g[0]['cy'] for g in groups]
anchors=[g[0]['cy'] for g in groups]
pairs=[]  # (glyphword, knownword)
wordmismatch=0
for i in range(20):
    ylo=anchors[i]-9; yhi=anchors[i+1]-9 if i+1<len(anchors) else anchors[i]+40
    toks=band_tokens(ylo,yhi)
    known=qs[i]['text'].split()
    if len(toks)!=len(known):
        wordmismatch+=1
        print(f'Q{i+1} toks={len(toks)} known={len(known)}')
        print('  E:',toks); print('  K:',known)
        continue
    pairs.extend(zip(toks,known))
print('aligned word pairs:',len(pairs),'mismatched questions:',wordmismatch)
votes=collections.defaultdict(collections.Counter)
for gw,kw in pairs:
    if len(gw)==len(kw):
        for gc,lc in zip(gw,kw): votes[gc][lc]+=1
gmap={gc:cnt.most_common(1)[0][0] for gc,cnt in votes.items()}
print('equal-pass glyphs:',len(gmap))
def align(gw,kw,gmap):
    # DP: glyph->letter (1:1), glyph->2letters, glyph->0, 2glyphs->1letter
    n,m=len(gw),len(kw)
    INF=10**9
    dp=[[INF]*(m+1) for _ in range(n+1)]; back=[[None]*(m+1) for _ in range(n+1)]
    dp[0][0]=0
    for i in range(n+1):
        for j in range(m+1):
            if dp[i][j]==INF: continue
            if i<n and j<m:
                cost=0 if gmap.get(gw[i])==kw[j] else (1.2 if gw[i] not in gmap else 3.0)
                if dp[i][j]+cost<dp[i+1][j+1]: dp[i+1][j+1]=dp[i][j]+cost; back[i+1][j+1]=('1:1',i,j)
            if i<n and j+1<m:
                cost=1.6
                if dp[i][j]+cost<dp[i+1][j+2]: dp[i+1][j+2]=dp[i][j]+cost; back[i+1][j+2]=('1:2',i,j)
            if i<n:
                cost=1.6
                if dp[i][j]+cost<dp[i+1][j]: dp[i+1][j]=dp[i][j]+cost; back[i+1][j]=('1:0',i,j)
            if i+1<n and j<m:
                cost=1.6
                if dp[i][j]+cost<dp[i+2][j+1]: dp[i+2][j+1]=dp[i][j]+cost; back[i+2][j+1]=('2:1',i,j)
    if dp[n][m]==INF: return []
    ops=[]; i,j=n,m
    while (i,j)!=(0,0):
        op,pi,pj=back[i][j]
        ops.append((op,pi,pj,i,j)); i,j=pi,pj
    ops.reverse(); return ops
for it in range(4):
    newvotes=collections.defaultdict(collections.Counter)
    for gw,kw in pairs:
        if len(gw)==len(kw): continue
        for op,gi,gj,gi2,gj2 in align(gw,kw,gmap):
            if op=='1:1': newvotes[gw[gi]][kw[gj]]+=1
            elif op=='1:2': newvotes[gw[gi]][kw[gj:gj2]]+=1
            elif op=='2:1': newvotes[''.join(gw[gi:gi2])][kw[gj]]+=1
    added=0
    for gc,cnt in newvotes.items():
        top,topn=cnt.most_common(1)[0]
        if gc not in gmap and topn>=2: gmap[gc]=top; added+=1
    print(f'iter {it}: added {added}, total glyphs {len(gmap)}')
# evaluate decode TF
exact=0; totw=0
for gw,kw in pairs:
    dec=''.join(gmap.get(c,'\u00b7') for c in gw)
    totw+=1
    if dec==kw: exact+=1
    elif totw<=0: pass
print(f'word exact: {exact}/{totw}')
shown=0
for gw,kw in pairs:
    dec=''.join(gmap.get(c,'\u00b7') for c in gw)
    if dec!=kw and shown<25:
        print('DIFF',repr(gw),'dec=',dec,'known=',kw); shown+=1
json.dump({('U+%04X'%ord(k)) if len(k)==1 else k:v for k,v in gmap.items()}, open('/tmp/glyphmap_tf.json','w',encoding='utf-8'), ensure_ascii=False, indent=0)
print('map size:',len(gmap))
