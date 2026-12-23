"""Bytes of code per package in an APK: python3 -I dexsize.py <apk> [depth]"""
import sys,zipfile,struct,collections
def uleb(d,p):
    r=s=0
    while True:
        b=d[p]; p+=1; r|=(b&127)<<s; s+=7
        if b<128: return r,p
z=zipfile.ZipFile(sys.argv[1]); depth=int(sys.argv[2]) if len(sys.argv)>2 else 3
size=collections.Counter(); num=collections.Counter(); names=set(); total=0
for n in z.namelist():
    if not n.endswith('.dex') or '/' in n: continue
    d=z.read(n); total+=len(d)
    I=lambda o: struct.unpack_from('<I',d,o)[0]
    so,to=I(0x3c),I(0x44); cn,co=I(0x60),I(0x64)
    def ty(i):
        o=I(so+4*I(to+4*i)); _,o=uleb(d,o); return d[o:d.index(0,o)].decode('utf8','replace')
    for c in range(cn):
        b=co+32*c; t=ty(I(b))[1:-1]; k='/'.join(t.split('/')[:depth]) if '/' in t else t
        names.add(t); s=32; p=I(b+24)
        if p:
            q=p; a=[]
            for _ in range(4): v,p=uleb(d,p); a.append(v)
            for _ in range(a[0]+a[1]): _,p=uleb(d,p); _,p=uleb(d,p)
            for _ in range(a[2]+a[3]):
                _,p=uleb(d,p); _,p=uleb(d,p); o,p=uleb(d,p)
                if o: s+=16+2*I(o+12)
            s+=p-q
        size[k]+=s; num[k]+=1
print(sys.argv[1].split('/')[-1],'dex',round(total/1e6,1),'MB, classes',len(names))
for k,v in size.most_common(45): print(f'{v/1e6:7.2f} MB {num[k]:6d} {k}')
