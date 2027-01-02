"""elf16.py <apk>: are the native libraries laid out for memory pages of 16 KB, in the file and in memory? And how much each processor takes."""
import struct,sys,zipfile,collections
z=zipfile.ZipFile(sys.argv[1]); f=open(sys.argv[1],'rb'); size=collections.Counter(); bad=0
for i in z.infolist():
    if not (i.filename.startswith('lib/') and i.filename.endswith('.so')): continue
    d=z.read(i); abi=i.filename.split('/')[1]; size[abi]+=i.compress_size
    f.seek(i.header_offset+26); n,e=struct.unpack('<HH',f.read(4)); off=i.header_offset+30+n+e
    is64=d[4]==2
    if is64: phoff,=struct.unpack_from('<Q',d,32); es,num=struct.unpack_from('<HH',d,54)
    else: phoff,=struct.unpack_from('<I',d,28); es,num=struct.unpack_from('<HH',d,42)
    al=[]
    for k in range(num):
        p=phoff+k*es; t,=struct.unpack_from('<I',d,p)
        if t==1: al.append(struct.unpack_from('<Q',d,p+48)[0] if is64 else struct.unpack_from('<I',d,p+28)[0])
    ok=min(al)>=16384 and (i.compress_type!=0 or off%16384==0)
    if is64 and not ok: bad+=1
    print(i.filename, f'{i.file_size/1e6:.1f} MB', 'stored' if i.compress_type==0 else 'packed', 'segments', min(al), 'offset ok' if off%16384==0 else 'offset %16K='+str(off%16384), '' if ok else ('<-- 64-bit, not 16 KB' if is64 else '(32-bit: 4 KB is enough)'))
print('per processor, in the file:', {k: f'{v/1e6:.1f} MB' for k,v in size.items()}, '| 64-bit libraries not ready for 16 KB:', bad)
